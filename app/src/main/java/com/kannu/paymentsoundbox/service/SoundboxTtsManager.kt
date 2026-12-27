package com.kannu.paymentsoundbox.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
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

/**
 * Offline-first Android TextToSpeech manager for payment announcements.
 *
 * - Prefers installed offline voices (isNetworkConnectionRequired == false).
 * - Uses USAGE_MEDIA audio attributes so announcements play clearly with screen off.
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

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingQueue = ArrayDeque<QueuedUtterance>()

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
                tts = TextToSpeech(context.applicationContext) { status ->
                    isInitializing = false
                    if (status == TextToSpeech.SUCCESS) {
                        isInitialized = true
                        configureAudioAttributes()
                        refreshVoiceStatus(preferredLanguage)
                        drainPendingQueue()
                    } else {
                        isInitialized = false
                        _voiceStatus.value = TtsVoiceStatus.Unavailable(
                            "Text-to-Speech engine could not be initialized on this device.",
                        )
                        pendingQueue.clear()
                    }
                }
            } catch (_: Exception) {
                isInitializing = false
                isInitialized = false
                _voiceStatus.value = TtsVoiceStatus.Unavailable(
                    "No Text-to-Speech engine is available on this device.",
                )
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
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return false
        return audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
    }

    fun shutdown() {
        mainHandler.post {
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {
                // Safe ignore during teardown
            } finally {
                tts = null
                isInitialized = false
                isInitializing = false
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
        items.forEach { item ->
            mainHandler.post { speakInternal(item.amountPaise, item.settings, item.payerName) }
        }
    }

    private fun speakInternal(
        amountPaise: Long,
        settings: SoundboxSettings,
        payerName: String? = null,
    ) {
        val engine = tts ?: return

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
                return
            }
            applyVoiceSelection(engine, fallback, SoundboxLanguage.ENGLISH)
            effectiveLanguage = SoundboxLanguage.ENGLISH
            usedFallback = true
            _voiceStatus.value = TtsVoiceStatus.HindiVoiceMissing(englishFallbackAvailable = true)
        } else {
            _voiceStatus.value = TtsVoiceStatus.Unavailable("Requested voice is not available.")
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
        val volumeParam = settings.volume.coerceIn(0.1f, 1.0f)

        val speakBlock: () -> Unit = {
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volumeParam)
            }
            val utteranceId = "kannu_${UUID.randomUUID()}"
            engine.speak(spokenText, TextToSpeech.QUEUE_ADD, params, utteranceId)
        }

        if (settings.playChimeBeforeSpeech) {
            playSubtleChime(volumeParam)
            mainHandler.postDelayed(speakBlock, 240L)
        } else {
            speakBlock()
        }
    }

    private fun playSubtleChime(volumeFactor: Float) {
        val toneVolume = (volumeFactor * 70f).toInt().coerceIn(10, 80)
        var generator: ToneGenerator? = null
        try {
            generator = ToneGenerator(AudioManager.STREAM_MUSIC, toneVolume)
            generator.startTone(ToneGenerator.TONE_PROP_ACK, 150)
            mainHandler.postDelayed({
                try {
                    generator.release()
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

    private fun configureAudioAttributes() {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        tts?.setAudioAttributes(attributes)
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
}
