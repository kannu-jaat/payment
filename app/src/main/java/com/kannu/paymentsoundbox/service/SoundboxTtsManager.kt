package com.kannu.paymentsoundbox.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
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
import java.util.Locale
import java.util.UUID
import kotlin.math.ceil

/**
 * Offline-first Android TextToSpeech manager for payment announcements.
 *
 * - Prefers installed offline voices (isNetworkConnectionRequired == false).
 * - Uses USAGE_ALARM / STREAM_ALARM so announcements bypass media mute and follow app volume.
 * - Requests transient ducking audio focus so active music lowers while speaking.
 * - Uses a short 10-second PARTIAL_WAKE_LOCK only during initialization/playback with screen off.
 * - Gracefully handles missing Hindi voices by reporting status and falling back to English.
 * - Queues announcements made while the TTS engine is still initializing.
 */
class SoundboxTtsManager(
    private val context: Context,
) {
    private data class QueuedUtterance(
        val amountPaise: Long,
        val settings: SoundboxSettings,
        val payerName: String? = null,
    )

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingQueue = ArrayDeque<QueuedUtterance>()
    private val activeUtteranceIds = mutableSetOf<String>()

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
        // Transient playback continues smoothly; focus is released once utterances finish.
    }

    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus: Boolean = false
    private var savedAlarmVolume: Int? = null

    private val releaseRunnable = Runnable {
        if (activeUtteranceIds.isEmpty()) {
            releaseAudioSessionNow()
        }
    }

    // Safety net in case a third-party TTS engine drops its onDone/onError callback.
    private val safetyReleaseRunnable = Runnable {
        activeUtteranceIds.clear()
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
            isInitializing = true
            _voiceStatus.value = TtsVoiceStatus.Initializing
            try {
                tts = TextToSpeech(appContext) { status ->
                    isInitializing = false
                    if (status == TextToSpeech.SUCCESS) {
                        isInitialized = true
                        configureAudioAttributes()
                        configureUtteranceListener()
                        refreshVoiceStatus(preferredLanguage)
                        drainPendingQueue()
                    } else {
                        isInitialized = false
                        _voiceStatus.value = TtsVoiceStatus.Unavailable(
                            "Text-to-Speech engine could not be initialized on this device.",
                        )
                        synchronized(pendingQueue) {
                            pendingQueue.clear()
                        }
                        mainHandler.post { releaseAudioSessionNow() }
                    }
                }
            } catch (_: Exception) {
                isInitializing = false
                isInitialized = false
                _voiceStatus.value = TtsVoiceStatus.Unavailable(
                    "No Text-to-Speech engine is available on this device.",
                )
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

        // Keep CPU awake while TTS initializes or speaks with the screen off.
        acquireWakeLock()

        if (!isInitialized || tts == null) {
            synchronized(pendingQueue) {
                if (pendingQueue.size < 10) {
                    pendingQueue.addLast(QueuedUtterance(amountPaise, settings, payerName))
                }
            }
            ensureInitialized(settings.language)
            return
        }

        mainHandler.post {
            speakInternal(amountPaise, settings, payerName)
        }
    }

    fun isMediaVolumeMuted(): Boolean {
        val manager = audioManager ?: return false
        // Announcements play on STREAM_ALARM and scale to app volume, bypassing media mute.
        // Only surface a mute warning on fixed-volume devices where the alarm stream is 0.
        if (manager.isVolumeFixed) {
            return manager.getStreamVolume(AudioManager.STREAM_ALARM) == 0
        }
        return false
    }

    fun shutdown() {
        mainHandler.post {
            synchronized(pendingQueue) {
                pendingQueue.clear()
            }
            activeUtteranceIds.clear()
            mainHandler.removeCallbacks(releaseRunnable)
            mainHandler.removeCallbacks(safetyReleaseRunnable)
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

    private fun drainPendingQueue() {
        val items = mutableListOf<QueuedUtterance>()
        synchronized(pendingQueue) {
            while (pendingQueue.isNotEmpty()) {
                items.add(pendingQueue.removeFirst())
            }
        }
        if (items.isEmpty()) {
            mainHandler.post { scheduleReleaseIfIdle() }
            return
        }
        items.forEach { item ->
            mainHandler.post { speakInternal(item.amountPaise, item.settings, item.payerName) }
        }
    }

    private fun speakInternal(
        amountPaise: Long,
        settings: SoundboxSettings,
        payerName: String? = null,
    ) {
        val engine = tts ?: run {
            scheduleReleaseIfIdle()
            return
        }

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
                scheduleReleaseIfIdle()
                return
            }
            applyVoiceSelection(engine, fallback, SoundboxLanguage.ENGLISH)
            effectiveLanguage = SoundboxLanguage.ENGLISH
            usedFallback = true
            _voiceStatus.value = TtsVoiceStatus.HindiVoiceMissing(englishFallbackAvailable = true)
        } else {
            _voiceStatus.value = TtsVoiceStatus.Unavailable("Requested voice is not available.")
            scheduleReleaseIfIdle()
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

        val effectivePayer = if (settings.announcePayerName) payerName else null
        val effectiveCustomMessage = if (settings.customMessageEnabled) settings.customMessageText else null

        val spokenText = AmountFormatter.formatSpokenAnnouncement(
            amountPaise = amountPaise,
            language = effectiveLanguage,
            payerName = effectivePayer,
            customMessage = effectiveCustomMessage,
        )
        val requestedVolume = settings.volume.coerceIn(0.1f, 1.0f)
        val utteranceId = "kannu_${UUID.randomUUID()}"

        activeUtteranceIds.add(utteranceId)
        val effectiveVolume = beginAudioSession(requestedVolume)

        val speakBlock: () -> Unit = {
            if (tts !== engine || !isInitialized) {
                onUtteranceFinished(utteranceId)
            } else {
                val params = Bundle().apply {
                    putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, effectiveVolume)
                    putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_ALARM)
                }
                val result = try {
                    engine.speak(spokenText, TextToSpeech.QUEUE_ADD, params, utteranceId)
                } catch (_: Exception) {
                    TextToSpeech.ERROR
                }
                if (result == TextToSpeech.ERROR) {
                    onUtteranceFinished(utteranceId)
                }
            }
        }

        if (settings.playChimeBeforeSpeech) {
            playSubtleChime(effectiveVolume)
            mainHandler.postDelayed(speakBlock, 240L)
        } else {
            speakBlock()
        }
    }

    private fun beginAudioSession(requestedVolume: Float): Float {
        mainHandler.removeCallbacks(releaseRunnable)
        mainHandler.removeCallbacks(safetyReleaseRunnable)
        mainHandler.postDelayed(safetyReleaseRunnable, SAFETY_RELEASE_TIMEOUT_MS)

        acquireWakeLock()
        requestDuckingAudioFocus()
        return applyTemporaryAlarmVolume(requestedVolume)
    }

    private fun applyTemporaryAlarmVolume(requestedVolume: Float): Float {
        val manager = audioManager ?: return requestedVolume
        return try {
            val maxVol = manager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            if (maxVol <= 0) return requestedVolume

            if (savedAlarmVolume == null) {
                savedAlarmVolume = manager.getStreamVolume(AudioManager.STREAM_ALARM)
            }

            // Use ceil so KEY_PARAM_VOLUME can attenuate precisely to the requested percentage.
            val desiredStep = ceil(requestedVolume * maxVol).toInt().coerceIn(1, maxVol)
            try {
                manager.setStreamVolume(AudioManager.STREAM_ALARM, desiredStep, 0)
            } catch (_: SecurityException) {
                // Device DND/policy may disallow adjusting alarm volume; fall back to KEY_PARAM_VOLUME.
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
                    .setAudioAttributes(buildSpeechAudioAttributes())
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
                    AudioManager.STREAM_ALARM,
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

    private fun onUtteranceFinished(utteranceId: String?) {
        mainHandler.post {
            if (utteranceId != null) {
                activeUtteranceIds.remove(utteranceId)
            }
            scheduleReleaseIfIdle()
        }
    }

    private fun scheduleReleaseIfIdle() {
        if (activeUtteranceIds.isNotEmpty()) return
        mainHandler.removeCallbacks(safetyReleaseRunnable)
        mainHandler.removeCallbacks(releaseRunnable)
        // Small tail delay keeps the last spoken syllable from being clipped on volume restore.
        mainHandler.postDelayed(releaseRunnable, RELEASE_TAIL_DELAY_MS)
    }

    private fun releaseAudioSessionNow() {
        mainHandler.removeCallbacks(safetyReleaseRunnable)
        mainHandler.removeCallbacks(releaseRunnable)
        restoreAlarmVolume()
        abandonDuckingAudioFocus()
        releaseWakeLock()
    }

    private fun playSubtleChime(volumeFactor: Float) {
        val toneVolume = (volumeFactor * 80f).toInt().coerceIn(15, 85)
        var generator: ToneGenerator? = null
        try {
            val created = ToneGenerator(AudioManager.STREAM_ALARM, toneVolume)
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

    private fun buildSpeechAudioAttributes(): AudioAttributes {
        return AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    private fun configureAudioAttributes() {
        tts?.setAudioAttributes(buildSpeechAudioAttributes())
    }

    private fun configureUtteranceListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                // Focus and wake lock are already active.
            }

            override fun onDone(utteranceId: String?) {
                onUtteranceFinished(utteranceId)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                onUtteranceFinished(utteranceId)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                onUtteranceFinished(utteranceId)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                onUtteranceFinished(utteranceId)
            }
        })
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

        // Check installed voices first and strongly prefer offline (no network required) voices.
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
        private const val WAKE_LOCK_TIMEOUT_MS = 10_000L
        private const val SAFETY_RELEASE_TIMEOUT_MS = 12_000L
        private const val RELEASE_TAIL_DELAY_MS = 220L
    }
}
