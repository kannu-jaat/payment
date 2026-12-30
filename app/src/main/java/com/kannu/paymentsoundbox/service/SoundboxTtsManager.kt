package com.kannu.paymentsoundbox.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.kannu.paymentsoundbox.domain.formatter.AmountFormatter
import com.kannu.paymentsoundbox.domain.model.SoundboxLanguage
import com.kannu.paymentsoundbox.domain.model.SoundboxSettings
import com.kannu.paymentsoundbox.domain.model.TtsVoiceStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.ceil

/**
 * Offline-first Android TextToSpeech manager for payment announcements.
 *
 * - Prefers installed offline voices (isNetworkConnectionRequired == false).
 * - Auto-routes to USAGE_MEDIA / STREAM_MUSIC when Bluetooth/wired audio is connected
 *   so 100% of audio goes straight to the external speaker at full loudness.
 * - Falls back to USAGE_ALARM / STREAM_ALARM on the phone speaker to bypass media mute.
 * - Uses navigation-guidance transient ducking (without pausing music) with a short
 *   pre-speech wait so the background song dips before the voice starts.
 * - Synthesizes announcements to a temporary cache WAV and plays them through MediaPlayer
 *   with LoudnessEnhancer so speech stays clear and punchy over background music.
 */
class SoundboxTtsManager(
    private val context: Context,
) {
    private data class QueuedUtterance(
        val amountPaise: Long,
        val settings: SoundboxSettings,
        val payerName: String? = null,
    )

    private data class SynthRequest(
        val utteranceId: String,
        val file: File,
        val useBtMediaRoute: Boolean,
        val requestedVolume: Float,
        val effectiveVolume: Float,
        val playChimeBeforeSpeech: Boolean,
        val spokenText: String,
        val focusRequestedAtMs: Long,
    )

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingQueue = ArrayDeque<QueuedUtterance>()

    private val audioManager: AudioManager? by lazy {
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    private val wakeLock: PowerManager.WakeLock? by lazy {
        try {
            val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            powerManager?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "KannuPaymentSoundbox::TtsWakeLock",
            )?.apply {
                setReferenceCounted(false)
            }
        } catch (_: Exception) {
            null
        }
    }

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener {
        // Transient announcement continues; focus is released once the queue finishes.
    }

    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus: Boolean = false
    private var savedAlarmVolume: Int? = null

    private var isSpeakingCurrent: Boolean = false
    private var activeSynthRequest: SynthRequest? = null
    private var activeFallbackUtteranceId: String? = null
    private var activeMediaPlayer: MediaPlayer? = null
    private var activeLoudnessEnhancer: LoudnessEnhancer? = null
    private var activeTempFile: File? = null
    private var pendingPlaybackRunnable: Runnable? = null

    private val releaseRunnable = Runnable {
        if (!isSpeakingCurrent && pendingQueue.isEmpty()) {
            releaseAudioSessionNow()
        }
    }

    // Safety net in case a third-party TTS engine or MediaPlayer drops its callback.
    private val safetyReleaseRunnable = Runnable {
        cancelPendingPlayback()
        val staleSynth = activeSynthRequest
        activeSynthRequest = null
        activeFallbackUtteranceId = null
        deleteQuietly(staleSynth?.file)
        releaseActivePlayer()
        isSpeakingCurrent = false
        releaseAudioSessionNow()
    }

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var isInitialized = false

    @Volatile
    private var isInitializing = false

    @Volatile
    private var preferredLanguage: SoundboxLanguage = SoundboxLanguage.HINDI

    private val _voiceStatus = MutableStateFlow<TtsVoiceStatus>(TtsVoiceStatus.Initializing)
    val voiceStatus: StateFlow<TtsVoiceStatus> = _voiceStatus.asStateFlow()

    fun ensureInitialized(preferred: SoundboxLanguage = preferredLanguage) {
        preferredLanguage = preferred
        if (isInitialized) {
            refreshVoiceStatus(preferred)
            return
        }
        if (isInitializing) return

        mainHandler.post {
            if (isInitialized || isInitializing) return@post
            cleanupStaleTempFiles()
            isInitializing = true
            _voiceStatus.value = TtsVoiceStatus.Initializing
            try {
                tts = TextToSpeech(appContext) { status ->
                    isInitializing = false
                    if (status == TextToSpeech.SUCCESS) {
                        isInitialized = true
                        configureAudioAttributes(isExternalAudioOutputConnected())
                        configureUtteranceListener()
                        refreshVoiceStatus(preferredLanguage)
                        mainHandler.post { processNextInQueue() }
                    } else {
                        isInitialized = false
                        _voiceStatus.value = TtsVoiceStatus.Unavailable(
                            "Text-to-Speech engine could not be initialized on this device.",
                        )
                        mainHandler.post {
                            pendingQueue.clear()
                            isSpeakingCurrent = false
                            releaseAudioSessionNow()
                        }
                    }
                }
            } catch (_: Exception) {
                isInitializing = false
                isInitialized = false
                _voiceStatus.value = TtsVoiceStatus.Unavailable(
                    "No Text-to-Speech engine is available on this device.",
                )
                pendingQueue.clear()
                isSpeakingCurrent = false
                releaseAudioSessionNow()
            }
        }
    }

    fun refreshVoiceStatus(language: SoundboxLanguage = preferredLanguage) {
        preferredLanguage = language
        val engine = tts ?: return
        if (!isInitialized) return

        val hindiSelection = selectBestVoice(engine, SoundboxLanguage.HINDI)
        val englishSelection = selectBestVoice(engine, SoundboxLanguage.ENGLISH)

        _voiceStatus.value = when (language) {
            SoundboxLanguage.HINDI -> {
                if (hindiSelection.isSupported) {
                    TtsVoiceStatus.Ready(
                        language = SoundboxLanguage.HINDI,
                        isOfflineVoice = hindiSelection.isOffline,
                        usedFallbackEnglish = false,
                    )
                } else {
                    TtsVoiceStatus.HindiVoiceMissing(
                        englishFallbackAvailable = englishSelection.isSupported,
                    )
                }
            }
            SoundboxLanguage.ENGLISH -> {
                if (englishSelection.isSupported) {
                    TtsVoiceStatus.Ready(
                        language = SoundboxLanguage.ENGLISH,
                        isOfflineVoice = englishSelection.isOffline,
                        usedFallbackEnglish = false,
                    )
                } else {
                    TtsVoiceStatus.Unavailable("English Text-to-Speech voice is not available.")
                }
            }
        }
    }

    fun announcePayment(
        amountPaise: Long,
        settings: SoundboxSettings,
        payerName: String? = null,
    ) {
        if (!settings.voiceEnabled) return
        preferredLanguage = settings.language

        // Keep CPU awake immediately before the mainHandler runnable executes.
        acquireWakeLock()

        mainHandler.post {
            if (pendingQueue.size < MAX_QUEUE_SIZE) {
                pendingQueue.addLast(QueuedUtterance(amountPaise, settings, payerName))
            }
            if (!isInitialized || tts == null) {
                ensureInitialized(settings.language)
                return@post
            }
            processNextInQueue()
        }
    }

    fun isMediaVolumeMuted(): Boolean {
        val manager = audioManager ?: return false
        return if (isExternalAudioOutputConnected()) {
            // When BT/wired audio is connected, announcements use STREAM_MUSIC.
            manager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
        } else {
            // On phone speaker, announcements use STREAM_ALARM to bypass media mute.
            manager.isVolumeFixed && manager.getStreamVolume(AudioManager.STREAM_ALARM) == 0
        }
    }

    fun shutdown() {
        mainHandler.post {
            pendingQueue.clear()
            cancelPendingPlayback()
            mainHandler.removeCallbacks(releaseRunnable)
            mainHandler.removeCallbacks(safetyReleaseRunnable)

            val staleSynth = activeSynthRequest
            activeSynthRequest = null
            activeFallbackUtteranceId = null
            isSpeakingCurrent = false
            deleteQuietly(staleSynth?.file)
            releaseActivePlayer()

            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {
                // Safe ignore during teardown
            } finally {
                tts = null
                isInitialized = false
                isInitializing = false
                releaseAudioSessionNow()
            }
        }
    }

    private fun processNextInQueue() {
        if (isSpeakingCurrent) return

        val engine = tts
        if (engine == null || !isInitialized) {
            scheduleReleaseIfIdle()
            return
        }

        val item = if (pendingQueue.isNotEmpty()) pendingQueue.removeFirst() else null
        if (item == null) {
            scheduleReleaseIfIdle()
            return
        }

        isSpeakingCurrent = true
        speakInternal(engine, item)
    }

    private fun speakInternal(
        engine: TextToSpeech,
        item: QueuedUtterance,
    ) {
        val settings = item.settings
        val desiredSelection = selectBestVoice(engine, settings.language)
        val effectiveLanguage: SoundboxLanguage
        val usedFallback: Boolean

        if (desiredSelection.isSupported) {
            applyVoiceSelection(engine, desiredSelection, settings.language)
            effectiveLanguage = settings.language
            usedFallback = false
        } else if (settings.language == SoundboxLanguage.HINDI) {
            val fallback = selectBestVoice(engine, SoundboxLanguage.ENGLISH)
            if (!fallback.isSupported) {
                _voiceStatus.value = TtsVoiceStatus.HindiVoiceMissing(englishFallbackAvailable = false)
                finishCurrentAnnouncement()
                return
            }
            applyVoiceSelection(engine, fallback, SoundboxLanguage.ENGLISH)
            effectiveLanguage = SoundboxLanguage.ENGLISH
            usedFallback = true
            _voiceStatus.value = TtsVoiceStatus.HindiVoiceMissing(englishFallbackAvailable = true)
        } else {
            _voiceStatus.value = TtsVoiceStatus.Unavailable("Requested voice is not available.")
            finishCurrentAnnouncement()
            return
        }

        if (!usedFallback) {
            _voiceStatus.value = TtsVoiceStatus.Ready(
                language = effectiveLanguage,
                isOfflineVoice = desiredSelection.isOffline,
                usedFallbackEnglish = false,
            )
        }

        engine.setSpeechRate(settings.speechSpeed.coerceIn(0.5f, 1.6f))
        engine.setPitch(1.0f)

        val effectivePayer = if (settings.announcePayerName) item.payerName else null
        val effectiveCustomMessage = if (settings.customMessageEnabled) settings.customMessageText else null

        val spokenText = AmountFormatter.formatSpokenAnnouncement(
            amountPaise = item.amountPaise,
            language = effectiveLanguage,
            payerName = effectivePayer,
            customMessage = effectiveCustomMessage,
        )

        val useBtMediaRoute = isExternalAudioOutputConnected()
        val requestedVolume = settings.volume.coerceIn(0.1f, 1.0f)
        val effectiveVolume = beginAudioSession(useBtMediaRoute, requestedVolume)
        val focusRequestedAtMs = SystemClock.elapsedRealtime()
        val utteranceId = "kannu_${UUID.randomUUID()}"
        val tempFile = File(appContext.cacheDir, "tts_alert_${utteranceId}.wav")

        val synthRequest = SynthRequest(
            utteranceId = utteranceId,
            file = tempFile,
            useBtMediaRoute = useBtMediaRoute,
            requestedVolume = requestedVolume,
            effectiveVolume = effectiveVolume,
            playChimeBeforeSpeech = settings.playChimeBeforeSpeech,
            spokenText = spokenText,
            focusRequestedAtMs = focusRequestedAtMs,
        )

        configureAudioAttributes(useBtMediaRoute)
        activeSynthRequest = synthRequest

        val synthResult = try {
            engine.synthesizeToFile(spokenText, Bundle(), tempFile, utteranceId)
        } catch (_: Exception) {
            TextToSpeech.ERROR
        }

        if (synthResult == TextToSpeech.ERROR) {
            activeSynthRequest = null
            deleteQuietly(tempFile)
            speakFallback(synthRequest)
        }
    }

    private fun onSynthComplete(req: SynthRequest) {
        if (!req.file.exists() || req.file.length() <= WAV_HEADER_BYTES) {
            deleteQuietly(req.file)
            speakFallback(req)
            return
        }

        val elapsedMs = SystemClock.elapsedRealtime() - req.focusRequestedAtMs
        val remainingDuckMs = (DUCK_PRE_DELAY_MS - elapsedMs).coerceIn(0L, DUCK_PRE_DELAY_MS)

        schedulePendingPlayback(remainingDuckMs) {
            if (req.playChimeBeforeSpeech) {
                playSubtleChime(
                    useBtMediaRoute = req.useBtMediaRoute,
                    volumeFactor = if (req.useBtMediaRoute) req.requestedVolume else req.effectiveVolume,
                )
                schedulePendingPlayback(CHIME_TO_SPEECH_DELAY_MS) {
                    playBoostedWav(req)
                }
            } else {
                playBoostedWav(req)
            }
        }
    }

    private fun playBoostedWav(req: SynthRequest) {
        releaseActivePlayer()
        activeTempFile = req.file

        val player = MediaPlayer()
        activeMediaPlayer = player

        try {
            player.setAudioAttributes(buildPlaybackAudioAttributes(req.useBtMediaRoute))
            FileInputStream(req.file).use { fis ->
                player.setDataSource(fis.fd)
            }

            player.setOnPreparedListener { mp ->
                if (activeMediaPlayer !== mp) return@setOnPreparedListener
                val playbackVolume = if (req.useBtMediaRoute) {
                    req.requestedVolume.coerceIn(0.1f, 1.0f)
                } else {
                    req.effectiveVolume.coerceIn(0.1f, 1.0f)
                }
                mp.setVolume(playbackVolume, playbackVolume)
                attachLoudnessBoost(mp, req.useBtMediaRoute, req.requestedVolume)
                try {
                    mp.start()
                } catch (_: Exception) {
                    releaseActivePlayer()
                    speakFallback(req)
                }
            }

            player.setOnCompletionListener { mp ->
                if (activeMediaPlayer !== mp) return@setOnCompletionListener
                releaseActivePlayer()
                finishCurrentAnnouncement()
            }

            player.setOnErrorListener { mp, _, _ ->
                if (activeMediaPlayer !== mp) return@setOnErrorListener true
                releaseActivePlayer()
                speakFallback(req)
                true
            }

            player.prepareAsync()
        } catch (_: Exception) {
            releaseActivePlayer()
            speakFallback(req)
        }
    }

    private fun attachLoudnessBoost(
        player: MediaPlayer,
        useBtMediaRoute: Boolean,
        requestedVolume: Float,
    ) {
        // Only boost above 50% slider so low volume settings stay genuinely quiet.
        if (requestedVolume < 0.5f) return
        val maxGainMb = if (useBtMediaRoute) MAX_BT_LOUDNESS_BOOST_MB else MAX_PHONE_LOUDNESS_BOOST_MB
        val scaled = ((requestedVolume - 0.3f) / 0.7f) * maxGainMb
        val targetGainMb = scaled.toInt().coerceIn(MIN_LOUDNESS_BOOST_MB, maxGainMb)
        try {
            val enhancer = LoudnessEnhancer(player.audioSessionId)
            enhancer.setTargetGain(targetGainMb)
            enhancer.enabled = true
            activeLoudnessEnhancer = enhancer
        } catch (_: Exception) {
            // Device audio HAL may not support LoudnessEnhancer; proceed with standard playback.
            activeLoudnessEnhancer = null
        }
    }

    private fun speakFallback(req: SynthRequest) {
        val engine = tts
        if (engine == null || !isInitialized) {
            finishCurrentAnnouncement()
            return
        }

        val elapsedMs = SystemClock.elapsedRealtime() - req.focusRequestedAtMs
        val remainingDuckMs = (DUCK_PRE_DELAY_MS - elapsedMs).coerceIn(0L, DUCK_PRE_DELAY_MS)
        val fallbackId = "kannu_fb_${UUID.randomUUID()}"
        activeFallbackUtteranceId = fallbackId

        val speakNow: () -> Unit = {
            if (tts !== engine || !isInitialized || activeFallbackUtteranceId != fallbackId) {
                if (activeFallbackUtteranceId == fallbackId) {
                    activeFallbackUtteranceId = null
                    finishCurrentAnnouncement()
                }
            } else {
                configureAudioAttributes(req.useBtMediaRoute)
                val targetStream = if (req.useBtMediaRoute) {
                    AudioManager.STREAM_MUSIC
                } else {
                    AudioManager.STREAM_ALARM
                }
                val targetVolume = if (req.useBtMediaRoute) req.requestedVolume else req.effectiveVolume
                val params = Bundle().apply {
                    putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, targetVolume)
                    putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, targetStream)
                }
                val result = try {
                    engine.speak(req.spokenText, TextToSpeech.QUEUE_FLUSH, params, fallbackId)
                } catch (_: Exception) {
                    TextToSpeech.ERROR
                }
                if (result == TextToSpeech.ERROR) {
                    activeFallbackUtteranceId = null
                    finishCurrentAnnouncement()
                }
            }
        }

        schedulePendingPlayback(remainingDuckMs) {
            if (req.playChimeBeforeSpeech) {
                playSubtleChime(
                    useBtMediaRoute = req.useBtMediaRoute,
                    volumeFactor = if (req.useBtMediaRoute) req.requestedVolume else req.effectiveVolume,
                )
                schedulePendingPlayback(CHIME_TO_SPEECH_DELAY_MS, speakNow)
            } else {
                speakNow()
            }
        }
    }

    private fun finishCurrentAnnouncement() {
        cancelPendingPlayback()
        isSpeakingCurrent = false
        if (pendingQueue.isNotEmpty()) {
            processNextInQueue()
        } else {
            scheduleReleaseIfIdle()
        }
    }

    private fun beginAudioSession(
        useBtMediaRoute: Boolean,
        requestedVolume: Float,
    ): Float {
        mainHandler.removeCallbacks(releaseRunnable)
        mainHandler.removeCallbacks(safetyReleaseRunnable)
        mainHandler.postDelayed(safetyReleaseRunnable, SAFETY_RELEASE_TIMEOUT_MS)

        acquireWakeLock()
        requestDuckingAudioFocus()

        return if (useBtMediaRoute) {
            // Never lower STREAM_MUSIC or alter ALARM while routing to Bluetooth speaker.
            restoreAlarmVolume()
            requestedVolume
        } else {
            applyTemporaryAlarmVolume(requestedVolume)
        }
    }

    private fun applyTemporaryAlarmVolume(requestedVolume: Float): Float {
        val manager = audioManager ?: return requestedVolume
        return try {
            val maxVol = manager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            if (maxVol <= 0) return requestedVolume

            if (savedAlarmVolume == null) {
                savedAlarmVolume = manager.getStreamVolume(AudioManager.STREAM_ALARM)
            }

            // Use ceil so playback attenuation maps cleanly to the requested percentage.
            val desiredStep = ceil(requestedVolume * maxVol).toInt().coerceIn(1, maxVol)
            try {
                manager.setStreamVolume(AudioManager.STREAM_ALARM, desiredStep, 0)
            } catch (_: SecurityException) {
                // Device DND/policy may disallow adjusting alarm volume; rely on playback volume.
            } catch (_: Exception) {
            }

            val currentStep = manager.getStreamVolume(AudioManager.STREAM_ALARM)
            if (currentStep > 0) {
                ((requestedVolume * maxVol) / currentStep).coerceIn(0.1f, 1.0f)
            } else {
                requestedVolume
            }
        } catch (_: Exception) {
            requestedVolume
        }
    }

    private fun restoreAlarmVolume() {
        val previousVolume = savedAlarmVolume ?: return
        savedAlarmVolume = null
        val manager = audioManager ?: return
        try {
            manager.setStreamVolume(AudioManager.STREAM_ALARM, previousVolume, 0)
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    private fun requestDuckingAudioFocus() {
        if (hasAudioFocus) return
        val manager = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(buildFocusAudioAttributes())
                    .setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(false)
                    .setOnAudioFocusChangeListener(focusChangeListener, mainHandler)
                    .build()
                val result = manager.requestAudioFocus(request)
                if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                    audioFocusRequest = request
                    hasAudioFocus = true
                }
            } else {
                @Suppress("DEPRECATION")
                val result = manager.requestAudioFocus(
                    focusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
                )
                hasAudioFocus = (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
            }
        } catch (_: Exception) {
            hasAudioFocus = false
        }
    }

    private fun abandonDuckingAudioFocus() {
        val manager = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = audioFocusRequest
                if (req != null) {
                    manager.abandonAudioFocusRequest(req)
                }
                audioFocusRequest = null
            } else if (hasAudioFocus) {
                @Suppress("DEPRECATION")
                manager.abandonAudioFocus(focusChangeListener)
            }
        } catch (_: Exception) {
        } finally {
            hasAudioFocus = false
        }
    }

    private fun isExternalAudioOutputConnected(): Boolean {
        val manager = audioManager ?: return false
        return try {
            val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            outputs.any { device ->
                when (device.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> true
                    else -> {
                        val isUsbHeadset = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                            device.type == AudioDeviceInfo.TYPE_USB_HEADSET
                        val isBleAudio = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            (device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                                device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
                        val isBleBroadcast = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            device.type == AudioDeviceInfo.TYPE_BLE_BROADCAST
                        isUsbHeadset || isBleAudio || isBleBroadcast
                    }
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun schedulePendingPlayback(delayMs: Long, action: () -> Unit) {
        cancelPendingPlayback()
        val runnable = Runnable {
            pendingPlaybackRunnable = null
            action()
        }
        pendingPlaybackRunnable = runnable
        if (delayMs <= 0L) {
            mainHandler.post(runnable)
        } else {
            mainHandler.postDelayed(runnable, delayMs)
        }
    }

    private fun cancelPendingPlayback() {
        val runnable = pendingPlaybackRunnable ?: return
        pendingPlaybackRunnable = null
        mainHandler.removeCallbacks(runnable)
    }

    private fun releaseActivePlayer() {
        try {
            activeLoudnessEnhancer?.enabled = false
            activeLoudnessEnhancer?.release()
        } catch (_: Exception) {
        } finally {
            activeLoudnessEnhancer = null
        }

        val player = activeMediaPlayer
        activeMediaPlayer = null
        if (player != null) {
            try {
                if (player.isPlaying) {
                    player.stop()
                }
            } catch (_: Exception) {
            }
            try {
                player.reset()
            } catch (_: Exception) {
            }
            try {
                player.release()
            } catch (_: Exception) {
            }
        }

        val temp = activeTempFile
        activeTempFile = null
        deleteQuietly(temp)
    }

    private fun acquireWakeLock() {
        try {
            wakeLock?.acquire(WAKE_LOCK_TIMEOUT_MS)
        } catch (_: Exception) {
        }
    }

    private fun releaseWakeLock() {
        try {
            val lock = wakeLock
            if (lock != null && lock.isHeld) {
                lock.release()
            }
        } catch (_: Exception) {
        }
    }

    private fun scheduleReleaseIfIdle() {
        if (isSpeakingCurrent || pendingQueue.isNotEmpty()) return
        mainHandler.removeCallbacks(safetyReleaseRunnable)
        mainHandler.removeCallbacks(releaseRunnable)
        // Hold focus briefly so the final syllable finishes before the song rises back up.
        mainHandler.postDelayed(releaseRunnable, RELEASE_TAIL_DELAY_MS)
    }

    private fun releaseAudioSessionNow() {
        mainHandler.removeCallbacks(safetyReleaseRunnable)
        mainHandler.removeCallbacks(releaseRunnable)
        restoreAlarmVolume()
        abandonDuckingAudioFocus()
        releaseWakeLock()
    }

    private fun playSubtleChime(
        useBtMediaRoute: Boolean,
        volumeFactor: Float,
    ) {
        val streamType = if (useBtMediaRoute) AudioManager.STREAM_MUSIC else AudioManager.STREAM_ALARM
        val toneVolume = (volumeFactor * 90f).toInt().coerceIn(20, 95)
        var generator: ToneGenerator? = null
        try {
            val created = ToneGenerator(streamType, toneVolume)
            generator = created
            created.startTone(ToneGenerator.TONE_PROP_ACK, 150)
            mainHandler.postDelayed({
                try {
                    created.release()
                } catch (_: Exception) {
                }
            }, 220L)
        } catch (_: Exception) {
            try {
                generator?.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun buildPlaybackAudioAttributes(useBtMediaRoute: Boolean): AudioAttributes {
        val usage = if (useBtMediaRoute) {
            AudioAttributes.USAGE_MEDIA
        } else {
            AudioAttributes.USAGE_ALARM
        }
        return AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    private fun buildFocusAudioAttributes(): AudioAttributes {
        // Navigation-guidance speech tells music apps to duck cleanly without pausing playback.
        return AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    private fun configureAudioAttributes(useBtMediaRoute: Boolean) {
        tts?.setAudioAttributes(buildPlaybackAudioAttributes(useBtMediaRoute))
    }

    private fun configureUtteranceListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                // Focus and wake lock are already active.
            }

            override fun onDone(utteranceId: String?) {
                mainHandler.post {
                    val synth = activeSynthRequest
                    if (synth != null && utteranceId == synth.utteranceId) {
                        activeSynthRequest = null
                        onSynthComplete(synth)
                        return@post
                    }
                    if (utteranceId != null && utteranceId == activeFallbackUtteranceId) {
                        activeFallbackUtteranceId = null
                        finishCurrentAnnouncement()
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                handleUtteranceFailure(utteranceId)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                handleUtteranceFailure(utteranceId)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                handleUtteranceFailure(utteranceId)
            }
        })
    }

    private fun handleUtteranceFailure(utteranceId: String?) {
        mainHandler.post {
            val synth = activeSynthRequest
            if (synth != null && utteranceId == synth.utteranceId) {
                activeSynthRequest = null
                deleteQuietly(synth.file)
                speakFallback(synth)
                return@post
            }
            if (utteranceId != null && utteranceId == activeFallbackUtteranceId) {
                activeFallbackUtteranceId = null
                finishCurrentAnnouncement()
            }
        }
    }

    private fun cleanupStaleTempFiles() {
        try {
            val now = System.currentTimeMillis()
            appContext.cacheDir
                .listFiles { file -> file.name.startsWith("tts_alert_") && file.name.endsWith(".wav") }
                ?.forEach { file ->
                    if (now - file.lastModified() > STALE_TEMP_AGE_MS) {
                        file.delete()
                    }
                }
        } catch (_: Exception) {
        }
    }

    private fun deleteQuietly(file: File?) {
        if (file == null) return
        try {
            if (file.exists()) file.delete()
        } catch (_: Exception) {
        }
    }

    private data class VoiceSelection(
        val isSupported: Boolean,
        val locale: Locale,
        val voice: Voice? = null,
        val isOffline: Boolean = false,
    )

    private fun selectBestVoice(engine: TextToSpeech, language: SoundboxLanguage): VoiceSelection {
        val primaryLocale = when (language) {
            SoundboxLanguage.HINDI -> Locale("hi", "IN")
            SoundboxLanguage.ENGLISH -> Locale("en", "IN")
        }
        val secondaryLocale = when (language) {
            SoundboxLanguage.HINDI -> Locale("hi")
            SoundboxLanguage.ENGLISH -> Locale.US
        }

        val matchingVoices = try {
            engine.voices
                ?.filter { voice ->
                    val vLang = voice.locale?.language?.lowercase(Locale.ROOT)
                    vLang == primaryLocale.language.lowercase(Locale.ROOT)
                }
                ?.sortedWith(
                    compareByDescending<Voice> { !it.isNetworkConnectionRequired }
                        .thenByDescending { it.locale?.country.equals("IN", ignoreCase = true) }
                        .thenByDescending { it.quality },
                )
                .orEmpty()
        } catch (_: Exception) {
            emptyList()
        }

        val bestVoice = matchingVoices.firstOrNull()
        if (bestVoice != null) {
            val installedAndOffline = !bestVoice.isNetworkConnectionRequired &&
                bestVoice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
            val isNotMissing = bestVoice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
            if (isNotMissing) {
                return VoiceSelection(
                    isSupported = true,
                    locale = bestVoice.locale ?: primaryLocale,
                    voice = bestVoice,
                    isOffline = installedAndOffline,
                )
            }
        }

        val primaryAvailability = engine.isLanguageAvailable(primaryLocale)
        if (primaryAvailability >= TextToSpeech.LANG_AVAILABLE) {
            return VoiceSelection(
                isSupported = true,
                locale = primaryLocale,
                voice = null,
                isOffline = true,
            )
        }

        val secondaryAvailability = engine.isLanguageAvailable(secondaryLocale)
        if (secondaryAvailability >= TextToSpeech.LANG_AVAILABLE) {
            return VoiceSelection(
                isSupported = true,
                locale = secondaryLocale,
                voice = null,
                isOffline = true,
            )
        }

        return VoiceSelection(
            isSupported = false,
            locale = primaryLocale,
            voice = null,
            isOffline = false,
        )
    }

    private fun applyVoiceSelection(
        engine: TextToSpeech,
        selection: VoiceSelection,
        language: SoundboxLanguage,
    ) {
        if (selection.voice != null) {
            val result = engine.setVoice(selection.voice)
            if (result != TextToSpeech.ERROR) return
        }
        val locale = selection.locale.takeIf { it.language.isNotEmpty() }
            ?: if (language == SoundboxLanguage.HINDI) Locale("hi", "IN") else Locale("en", "IN")
        engine.language = locale
    }

    companion object {
        private const val MAX_QUEUE_SIZE = 10
        private const val WAV_HEADER_BYTES = 44L
        private const val WAKE_LOCK_TIMEOUT_MS = 16_000L
        private const val SAFETY_RELEASE_TIMEOUT_MS = 16_000L
        private const val DUCK_PRE_DELAY_MS = 280L
        private const val CHIME_TO_SPEECH_DELAY_MS = 220L
        private const val RELEASE_TAIL_DELAY_MS = 350L
        private const val STALE_TEMP_AGE_MS = 60_000L
        private const val MIN_LOUDNESS_BOOST_MB = 250
        private const val MAX_BT_LOUDNESS_BOOST_MB = 1000
        private const val MAX_PHONE_LOUDNESS_BOOST_MB = 800
    }
}
