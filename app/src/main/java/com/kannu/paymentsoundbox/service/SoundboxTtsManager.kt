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
import com.kannu.paymentsoundbox.data.audio.SoundboxAudioStorage
import com.kannu.paymentsoundbox.domain.formatter.AmountFormatter
import com.kannu.paymentsoundbox.domain.model.ChimeMode
import com.kannu.paymentsoundbox.domain.model.CustomEndMessageMode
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
 * Offline-first Android TextToSpeech & audio clip manager for payment announcements.
 *
 * - Keeps BT/wired auto-routing (USAGE_MEDIA / STREAM_MUSIC) and phone fallback (USAGE_ALARM).
 * - Uses navigation-guidance transient ducking (no song pause) with pre-speech wait.
 * - Supports Default Beep, Custom Chime Audio, or Off before speech.
 * - Supports Custom End Message as Text (TTS), Custom Audio, or Both in the same audio session.
 * - Plays speech WAVs and custom clips through MediaPlayer + LoudnessEnhancer with dynamic
 *   safety timeouts and automatic fallback to standard beep / tts.speak().
 */
class SoundboxTtsManager(
    private val context: Context,
    private val audioStorage: SoundboxAudioStorage = SoundboxAudioStorage(context.applicationContext),
) {
    private enum class PlaybackStage {
        IDLE,
        SYNTHESIZING,
        WAITING_FOR_DUCK,
        PLAYING_CHIME,
        PLAYING_SPEECH,
        PLAYING_END_AUDIO,
    }

    private data class QueuedUtterance(
        val amountPaise: Long,
        val settings: SoundboxSettings,
        val payerName: String? = null,
    )

    private data class ActiveAnnouncement(
        val utteranceId: String,
        val speechFile: File,
        val useBtMediaRoute: Boolean,
        val requestedVolume: Float,
        val effectiveVolume: Float,
        val chimeMode: ChimeMode,
        val customChimeFile: File?,
        val customEndAudioFile: File?,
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
        // Transient announcement continues; focus is released once playback completes.
    }

    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus: Boolean = false
    private var savedAlarmVolume: Int? = null

    @Volatile
    private var isSpeakingCurrent: Boolean = false
    private var activeStage: PlaybackStage = PlaybackStage.IDLE
    private var activeRequest: ActiveAnnouncement? = null
    private var activeFallbackUtteranceId: String? = null
    private var activeMediaPlayer: MediaPlayer? = null
    private var activeLoudnessEnhancer: LoudnessEnhancer? = null
    // Holds ONLY temporary cache WAV files created by synthesizeToFile (never user audio clips).
    private var activeTempSpeechFile: File? = null
    private var pendingPlaybackRunnable: Runnable? = null

    private var isPreviewPlaying: Boolean = false
    private var activePreviewToken: String? = null

    private val releaseRunnable = Runnable {
        if (!isSpeakingCurrent && !isPreviewPlaying && pendingQueue.isEmpty()) {
            releaseAudioSessionNow()
        }
    }

    // Safety net in case a TTS engine or MediaPlayer drops its completion callback.
    private val safetyReleaseRunnable = Runnable {
        cancelPendingPlayback()
        val staleReq = activeRequest
        activeRequest = null
        activeFallbackUtteranceId = null
        activePreviewToken = null
        isPreviewPlaying = false
        activeStage = PlaybackStage.IDLE
        deleteQuietly(staleReq?.speechFile)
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
                            activeStage = PlaybackStage.IDLE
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
                activeStage = PlaybackStage.IDLE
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

        acquireWakeLock(DEFAULT_SAFETY_TIMEOUT_MS + 2_000L)

        mainHandler.post {
            // Live payment announcements always preempt any settings preview clip.
            cancelActivePreviewInternal()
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

    /**
     * Previews an uploaded custom chime or custom end audio file using the same
     * BT speaker routing, loudness enhancer, and transient ducking.
     * Returns false immediately if the file is missing or a live announcement is playing.
     */
    fun previewCustomAudio(
        fileName: String?,
        settings: SoundboxSettings,
    ): Boolean {
        val file = audioStorage.resolveAudioFile(fileName) ?: return false
        if (isSpeakingCurrent) return false

        mainHandler.post {
            if (isSpeakingCurrent) return@post
            cancelActivePreviewInternal()

            val useBtMediaRoute = isExternalAudioOutputConnected()
            val requestedVolume = settings.volume.coerceIn(0.1f, 1.0f)
            val effectiveVolume = beginAudioSession(useBtMediaRoute, requestedVolume)
            val token = UUID.randomUUID().toString()
            activePreviewToken = token
            isPreviewPlaying = true

            schedulePendingPlayback(DUCK_PRE_DELAY_MS) {
                if (activePreviewToken != token) return@schedulePendingPlayback
                playMediaFile(
                    file = file,
                    useBtMediaRoute = useBtMediaRoute,
                    requestedVolume = requestedVolume,
                    effectiveVolume = effectiveVolume,
                    deleteOnRelease = false,
                    isStillValid = { activePreviewToken == token },
                    onComplete = { finishPreview(token) },
                    onError = { finishPreview(token) },
                )
            }
        }
        return true
    }

    fun stopPreview() {
        mainHandler.post {
            cancelActivePreviewInternal()
        }
    }

    fun isMediaVolumeMuted(): Boolean {
        val manager = audioManager ?: return false
        return if (isExternalAudioOutputConnected()) {
            manager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
        } else {
            manager.isVolumeFixed && manager.getStreamVolume(AudioManager.STREAM_ALARM) == 0
        }
    }

    fun shutdown() {
        mainHandler.post {
            pendingQueue.clear()
            cancelPendingPlayback()
            mainHandler.removeCallbacks(releaseRunnable)
            mainHandler.removeCallbacks(safetyReleaseRunnable)

            val staleReq = activeRequest
            activeRequest = null
            activeFallbackUtteranceId = null
            activePreviewToken = null
            isPreviewPlaying = false
            activeStage = PlaybackStage.IDLE
            isSpeakingCurrent = false
            deleteQuietly(staleReq?.speechFile)
            releaseActivePlayer()

            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {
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

        val effectiveCustomText = if (
            settings.customMessageEnabled &&
            (settings.customEndMessageMode == CustomEndMessageMode.TEXT ||
                settings.customEndMessageMode == CustomEndMessageMode.BOTH)
        ) {
            settings.customMessageText
        } else {
            null
        }

        val customEndAudioFile = if (
            settings.customMessageEnabled &&
            (settings.customEndMessageMode == CustomEndMessageMode.AUDIO ||
                settings.customEndMessageMode == CustomEndMessageMode.BOTH)
        ) {
            audioStorage.resolveAudioFile(settings.customEndAudioFileName)
        } else {
            null
        }

        val resolvedChimeMode = settings.chimeMode
        val customChimeFile = if (resolvedChimeMode == ChimeMode.CUSTOM_AUDIO) {
            audioStorage.resolveAudioFile(settings.customChimeFileName)
        } else {
            null
        }

        val spokenText = AmountFormatter.formatSpokenAnnouncement(
            amountPaise = item.amountPaise,
            language = effectiveLanguage,
            payerName = effectivePayer,
            customMessage = effectiveCustomText,
        )

        val useBtMediaRoute = isExternalAudioOutputConnected()
        val requestedVolume = settings.volume.coerceIn(0.1f, 1.0f)
        val effectiveVolume = beginAudioSession(useBtMediaRoute, requestedVolume)
        val focusRequestedAtMs = SystemClock.elapsedRealtime()
        val utteranceId = "kannu_${UUID.randomUUID()}"
        val tempFile = File(appContext.cacheDir, "tts_alert_${utteranceId}.wav")

        val request = ActiveAnnouncement(
            utteranceId = utteranceId,
            speechFile = tempFile,
            useBtMediaRoute = useBtMediaRoute,
            requestedVolume = requestedVolume,
            effectiveVolume = effectiveVolume,
            chimeMode = resolvedChimeMode,
            customChimeFile = customChimeFile,
            customEndAudioFile = customEndAudioFile,
            spokenText = spokenText,
            focusRequestedAtMs = focusRequestedAtMs,
        )

        activeRequest = request
        activeStage = PlaybackStage.SYNTHESIZING
        configureAudioAttributes(useBtMediaRoute)

        val synthResult = try {
            engine.synthesizeToFile(spokenText, Bundle(), tempFile, utteranceId)
        } catch (_: Exception) {
            TextToSpeech.ERROR
        }

        if (synthResult == TextToSpeech.ERROR) {
            deleteQuietly(tempFile)
            proceedAfterSpeechReady(request, useFallbackTts = true)
        }
    }

    private fun onSynthComplete(req: ActiveAnnouncement) {
        if (activeRequest?.utteranceId != req.utteranceId) {
            deleteQuietly(req.speechFile)
            return
        }
        if (!req.speechFile.exists() || req.speechFile.length() <= WAV_HEADER_BYTES) {
            deleteQuietly(req.speechFile)
            proceedAfterSpeechReady(req, useFallbackTts = true)
            return
        }
        proceedAfterSpeechReady(req, useFallbackTts = false)
    }

    private fun proceedAfterSpeechReady(
        req: ActiveAnnouncement,
        useFallbackTts: Boolean,
    ) {
        if (activeRequest?.utteranceId != req.utteranceId) return

        val elapsedMs = SystemClock.elapsedRealtime() - req.focusRequestedAtMs
        val remainingDuckMs = (DUCK_PRE_DELAY_MS - elapsedMs).coerceIn(0L, DUCK_PRE_DELAY_MS)
        activeStage = PlaybackStage.WAITING_FOR_DUCK

        schedulePendingPlayback(remainingDuckMs) {
            if (activeRequest?.utteranceId != req.utteranceId) return@schedulePendingPlayback
            playChimeThen(req) {
                playSpeechOrFallback(req, useFallbackTts)
            }
        }
    }

    private fun playChimeThen(
        req: ActiveAnnouncement,
        onAfterChime: () -> Unit,
    ) {
        if (activeRequest?.utteranceId != req.utteranceId) return
        val volumeFactor = if (req.useBtMediaRoute) req.requestedVolume else req.effectiveVolume

        when (req.chimeMode) {
            ChimeMode.OFF -> onAfterChime()
            ChimeMode.DEFAULT_BEEP -> {
                activeStage = PlaybackStage.PLAYING_CHIME
                playSubtleChime(req.useBtMediaRoute, volumeFactor)
                schedulePendingPlayback(CHIME_TO_SPEECH_DELAY_MS, onAfterChime)
            }
            ChimeMode.CUSTOM_AUDIO -> {
                val chimeFile = req.customChimeFile
                if (chimeFile != null && chimeFile.exists()) {
                    activeStage = PlaybackStage.PLAYING_CHIME
                    playMediaFile(
                        file = chimeFile,
                        useBtMediaRoute = req.useBtMediaRoute,
                        requestedVolume = req.requestedVolume,
                        effectiveVolume = req.effectiveVolume,
                        deleteOnRelease = false,
                        isStillValid = { activeRequest?.utteranceId == req.utteranceId },
                        onComplete = {
                            schedulePendingPlayback(CUSTOM_CHIME_GAP_MS, onAfterChime)
                        },
                        onError = {
                            // Fall back to default electronic chime if custom clip fails to decode.
                            playSubtleChime(req.useBtMediaRoute, volumeFactor)
                            schedulePendingPlayback(CHIME_TO_SPEECH_DELAY_MS, onAfterChime)
                        },
                    )
                } else {
                    activeStage = PlaybackStage.PLAYING_CHIME
                    playSubtleChime(req.useBtMediaRoute, volumeFactor)
                    schedulePendingPlayback(CHIME_TO_SPEECH_DELAY_MS, onAfterChime)
                }
            }
        }
    }

    private fun playSpeechOrFallback(
        req: ActiveAnnouncement,
        useFallbackTts: Boolean,
    ) {
        if (activeRequest?.utteranceId != req.utteranceId) return
        activeStage = PlaybackStage.PLAYING_SPEECH

        if (useFallbackTts) {
            speakFallbackSpeech(req)
        } else {
            playMediaFile(
                file = req.speechFile,
                useBtMediaRoute = req.useBtMediaRoute,
                requestedVolume = req.requestedVolume,
                effectiveVolume = req.effectiveVolume,
                deleteOnRelease = true,
                isStillValid = { activeRequest?.utteranceId == req.utteranceId },
                onComplete = { afterSpeechFinished(req) },
                onError = { speakFallbackSpeech(req) },
            )
        }
    }

    private fun speakFallbackSpeech(req: ActiveAnnouncement) {
        val engine = tts
        if (engine == null || !isInitialized || activeRequest?.utteranceId != req.utteranceId) {
            finishCurrentAnnouncement()
            return
        }

        val fallbackId = "kannu_fb_${UUID.randomUUID()}"
        activeFallbackUtteranceId = fallbackId
        extendAudioSessionSafety(DEFAULT_SAFETY_TIMEOUT_MS)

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

    private fun afterSpeechFinished(req: ActiveAnnouncement) {
        if (activeRequest?.utteranceId != req.utteranceId) return
        releaseActivePlayer()
        deleteQuietly(req.speechFile)

        val endAudioFile = req.customEndAudioFile
        if (endAudioFile != null && endAudioFile.exists()) {
            schedulePendingPlayback(SPEECH_TO_END_AUDIO_GAP_MS) {
                if (activeRequest?.utteranceId != req.utteranceId) return@schedulePendingPlayback
                activeStage = PlaybackStage.PLAYING_END_AUDIO
                playMediaFile(
                    file = endAudioFile,
                    useBtMediaRoute = req.useBtMediaRoute,
                    requestedVolume = req.requestedVolume,
                    effectiveVolume = req.effectiveVolume,
                    deleteOnRelease = false,
                    isStillValid = { activeRequest?.utteranceId == req.utteranceId },
                    onComplete = { finishCurrentAnnouncement() },
                    onError = { finishCurrentAnnouncement() },
                )
            }
        } else {
            finishCurrentAnnouncement()
        }
    }

    private fun playMediaFile(
        file: File,
        useBtMediaRoute: Boolean,
        requestedVolume: Float,
        effectiveVolume: Float,
        deleteOnRelease: Boolean,
        isStillValid: () -> Boolean,
        onComplete: () -> Unit,
        onError: () -> Unit,
    ) {
        releaseActivePlayer()
        if (deleteOnRelease) {
            activeTempSpeechFile = file
        }

        val player = MediaPlayer()
        activeMediaPlayer = player

        try {
            player.setAudioAttributes(buildPlaybackAudioAttributes(useBtMediaRoute))
            FileInputStream(file).use { fis ->
                player.setDataSource(fis.fd)
            }

            player.setOnPreparedListener { mp ->
                if (activeMediaPlayer !== mp || !isStillValid()) return@setOnPreparedListener

                val durationMs = try {
                    mp.duration.toLong()
                } catch (_: Exception) {
                    0L
                }
                if (durationMs > 0L) {
                    extendAudioSessionSafety(durationMs.coerceAtMost(MAX_CLIP_TIMEOUT_MS))
                }

                val playbackVolume = if (useBtMediaRoute) {
                    requestedVolume.coerceIn(0.1f, 1.0f)
                } else {
                    effectiveVolume.coerceIn(0.1f, 1.0f)
                }
                mp.setVolume(playbackVolume, playbackVolume)
                attachLoudnessBoost(mp, useBtMediaRoute, requestedVolume)
                try {
                    mp.start()
                } catch (_: Exception) {
                    releaseActivePlayer()
                    onError()
                }
            }

            player.setOnCompletionListener { mp ->
                if (activeMediaPlayer !== mp || !isStillValid()) return@setOnCompletionListener
                releaseActivePlayer()
                onComplete()
            }

            player.setOnErrorListener { mp, _, _ ->
                if (activeMediaPlayer !== mp || !isStillValid()) return@setOnErrorListener true
                releaseActivePlayer()
                onError()
                true
            }

            player.prepareAsync()
        } catch (_: Exception) {
            releaseActivePlayer()
            onError()
        }
    }

    private fun attachLoudnessBoost(
        player: MediaPlayer,
        useBtMediaRoute: Boolean,
        requestedVolume: Float,
    ) {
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
            activeLoudnessEnhancer = null
        }
    }

    private fun finishCurrentAnnouncement() {
        cancelPendingPlayback()
        releaseActivePlayer()
        deleteQuietly(activeRequest?.speechFile)
        activeRequest = null
        activeFallbackUtteranceId = null
        activeStage = PlaybackStage.IDLE
        isSpeakingCurrent = false
        if (pendingQueue.isNotEmpty()) {
            processNextInQueue()
        } else {
            scheduleReleaseIfIdle()
        }
    }

    private fun finishPreview(token: String) {
        if (activePreviewToken != token) return
        activePreviewToken = null
        isPreviewPlaying = false
        scheduleReleaseIfIdle()
    }

    private fun cancelActivePreviewInternal() {
        if (!isPreviewPlaying && activePreviewToken == null) return
        activePreviewToken = null
        isPreviewPlaying = false
        cancelPendingPlayback()
        releaseActivePlayer()
        if (!isSpeakingCurrent && pendingQueue.isEmpty()) {
            releaseAudioSessionNow()
        }
    }

    private fun beginAudioSession(
        useBtMediaRoute: Boolean,
        requestedVolume: Float,
    ): Float {
        mainHandler.removeCallbacks(releaseRunnable)
        extendAudioSessionSafety(DEFAULT_SAFETY_TIMEOUT_MS)
        requestDuckingAudioFocus()

        return if (useBtMediaRoute) {
            restoreAlarmVolume()
            requestedVolume
        } else {
            applyTemporaryAlarmVolume(requestedVolume)
        }
    }

    private fun extendAudioSessionSafety(estimatedDurationMs: Long) {
        val timeoutMs = (estimatedDurationMs + SAFETY_BUFFER_MS)
            .coerceIn(DEFAULT_SAFETY_TIMEOUT_MS, MAX_SAFETY_TIMEOUT_MS)
        mainHandler.removeCallbacks(safetyReleaseRunnable)
        mainHandler.postDelayed(safetyReleaseRunnable, timeoutMs)
        acquireWakeLock(timeoutMs + 2_000L)
    }

    private fun applyTemporaryAlarmVolume(requestedVolume: Float): Float {
        val manager = audioManager ?: return requestedVolume
        return try {
            val maxVol = manager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            if (maxVol <= 0) return requestedVolume

            if (savedAlarmVolume == null) {
                savedAlarmVolume = manager.getStreamVolume(AudioManager.STREAM_ALARM)
            }

            val desiredStep = ceil(requestedVolume * maxVol).toInt().coerceIn(1, maxVol)
            try {
                manager.setStreamVolume(AudioManager.STREAM_ALARM, desiredStep, 0)
            } catch (_: SecurityException) {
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

        val temp = activeTempSpeechFile
        activeTempSpeechFile = null
        deleteQuietly(temp)
    }

    private fun acquireWakeLock(timeoutMs: Long) {
        try {
            wakeLock?.acquire(timeoutMs)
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
        if (isSpeakingCurrent || isPreviewPlaying || pendingQueue.isNotEmpty()) return
        mainHandler.removeCallbacks(safetyReleaseRunnable)
        mainHandler.removeCallbacks(releaseRunnable)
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
                    val req = activeRequest
                    if (req != null &&
                        activeStage == PlaybackStage.SYNTHESIZING &&
                        utteranceId == req.utteranceId
                    ) {
                        onSynthComplete(req)
                        return@post
                    }
                    if (utteranceId != null && utteranceId == activeFallbackUtteranceId) {
                        activeFallbackUtteranceId = null
                        if (req != null) {
                            afterSpeechFinished(req)
                        } else {
                            finishCurrentAnnouncement()
                        }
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
            val req = activeRequest
            if (req != null &&
                activeStage == PlaybackStage.SYNTHESIZING &&
                utteranceId == req.utteranceId
            ) {
                deleteQuietly(req.speechFile)
                proceedAfterSpeechReady(req, useFallbackTts = true)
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
        private const val DEFAULT_SAFETY_TIMEOUT_MS = 16_000L
        private const val MAX_CLIP_TIMEOUT_MS = 60_000L
        private const val SAFETY_BUFFER_MS = 6_000L
        private const val MAX_SAFETY_TIMEOUT_MS = 66_000L
        private const val DUCK_PRE_DELAY_MS = 280L
        private const val CHIME_TO_SPEECH_DELAY_MS = 220L
        private const val CUSTOM_CHIME_GAP_MS = 120L
        private const val SPEECH_TO_END_AUDIO_GAP_MS = 140L
        private const val RELEASE_TAIL_DELAY_MS = 350L
        private const val STALE_TEMP_AGE_MS = 60_000L
        private const val MIN_LOUDNESS_BOOST_MB = 250
        private const val MAX_BT_LOUDNESS_BOOST_MB = 1000
        private const val MAX_PHONE_LOUDNESS_BOOST_MB = 800
    }
}
