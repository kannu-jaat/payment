package com.kannu.paymentsoundbox.service

import android.app.Notification
import android.app.Person
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.kannu.paymentsoundbox.KannuSoundboxApp
import com.kannu.paymentsoundbox.domain.model.CapturedNotificationSample
import com.kannu.paymentsoundbox.domain.model.NotificationParseResult
import com.kannu.paymentsoundbox.domain.model.SoundboxSettings
import com.kannu.paymentsoundbox.domain.parser.PaymentNotificationParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * System-managed NotificationListenerService for Multi-UPI apps, Bank SMS notifications,
 * and optional 60-second RAM-only sample capture for building custom notification format rules.
 */
class PaymentNotificationListenerService : NotificationListenerService() {

    private data class NotificationPayload(
        val title: String?,
        val text: String?,
        val bigText: String?,
    )

    private data class CaptureSession(
        val targetPackage: String,
        val expiresAtElapsedMs: Long,
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        instanceRef = WeakReference(this)
        _isConnected.value = true
        (application as? KannuSoundboxApp)?.container?.ttsManager?.ensureInitialized()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        _isConnected.value = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return

        val app = application as? KannuSoundboxApp ?: return
        val container = app.container

        val pkg = sbn.packageName ?: return
        val notification = sbn.notification ?: return
        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0

        // Optional 60-second RAM-only sample capture for the single target app chosen by the user.
        if (!isGroupSummary) {
            handleSampleCaptureIfActive(pkg, notification)
        }

        // Fast privacy gate: inspect NO extras for non-allowed packages.
        val cachedSettings = container.latestSettingsSnapshot()
        if (!container.parser.isPackageAllowed(pkg, cachedSettings)) {
            recordRecentNotificationPackage(pkg)
            return
        }

        // Ignore group summary notifications so payments are never double-read.
        if (isGroupSummary) {
            return
        }

        val extras = notification.extras ?: return
        val isSmsPkg = container.parser.isEnabledSmsPackage(pkg, cachedSettings)
        val useMessagingStyle = isSmsPkg ||
            pkg in MESSAGING_STYLE_PACKAGES ||
            extras.containsKey(Notification.EXTRA_MESSAGES)
        val payload = extractNotificationPayload(extras, useMessagingStyle)

        if (isSmsPkg) {
            recordRecentSmsSender(payload.title)
        }

        val notificationKey = sbn.key
        val eventTimestamp = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()

        serviceScope.launch {
            val settings = container.preferencesRepository.getCurrentSettings()
            if (!settings.isServiceActive) return@launch

            val parseResult = container.parser.parse(
                packageName = pkg,
                title = payload.title,
                text = payload.text,
                bigText = payload.bigText,
                settings = settings,
            )

            if (parseResult !is NotificationParseResult.Accepted) return@launch

            val parsed = parseResult.payment
            val isDuplicate = container.duplicateFilter.isDuplicate(
                sourcePackage = parsed.sourcePackage,
                notificationKey = notificationKey,
                amountPaise = parsed.amountPaise,
                windowSeconds = settings.duplicateWindowSeconds,
                enabled = settings.duplicateFilterEnabled,
            )
            if (isDuplicate) return@launch

            container.paymentRepository.recordPayment(
                amountPaise = parsed.amountPaise,
                timestamp = eventTimestamp,
                payerName = parsed.payerName,
            )

            if (settings.voiceEnabled) {
                container.ttsManager.announcePayment(
                    amountPaise = parsed.amountPaise,
                    settings = settings,
                    payerName = parsed.payerName,
                )
            }
        }
    }

    /**
     * Scans currently active status bar notifications for the newest valid payment
     * and announces it immediately (without saving a duplicate record to history).
     */
    fun scanAndReannounceActive(settings: SoundboxSettings): Boolean {
        val app = application as? KannuSoundboxApp ?: return false
        val container = app.container

        val activeList = try {
            activeNotifications
        } catch (_: Exception) {
            null
        } ?: return false

        val sorted = activeList.sortedByDescending { it.postTime }
        for (sbn in sorted) {
            val pkg = sbn.packageName ?: continue
            if (!container.parser.isPackageAllowed(pkg, settings)) continue

            val notification = sbn.notification ?: continue
            if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) continue

            val extras = notification.extras ?: continue
            val isSmsPkg = container.parser.isEnabledSmsPackage(pkg, settings)
            val useMessagingStyle = isSmsPkg ||
                pkg in MESSAGING_STYLE_PACKAGES ||
                extras.containsKey(Notification.EXTRA_MESSAGES)
            val payload = extractNotificationPayload(extras, useMessagingStyle)

            val parseResult = container.parser.parse(
                packageName = pkg,
                title = payload.title,
                text = payload.text,
                bigText = payload.bigText,
                settings = settings,
            )

            if (parseResult is NotificationParseResult.Accepted) {
                val parsed = parseResult.payment
                val announceSettings = settings.copy(voiceEnabled = true)
                container.ttsManager.announcePayment(
                    amountPaise = parsed.amountPaise,
                    settings = announceSettings,
                    payerName = parsed.payerName,
                )
                return true
            }
        }
        return false
    }

    private fun handleSampleCaptureIfActive(
        pkg: String,
        notification: Notification,
    ) {
        val session = activeCapture ?: return
        if (SystemClock.elapsedRealtime() > session.expiresAtElapsedMs) {
            stopSampleCapture()
            return
        }
        if (pkg != session.targetPackage) return

        val extras = notification.extras ?: return
        val payload = extractNotificationPayload(extras, useMessagingStyle = true)
        val cleanTitle = PaymentNotificationParser.sanitizeForMatching(payload.title)
            .take(MAX_SAMPLE_LENGTH)
        val cleanBody = PaymentNotificationParser.sanitizeForMatching(payload.bigText)
            .ifEmpty { PaymentNotificationParser.sanitizeForMatching(payload.text) }
            .take(MAX_SAMPLE_LENGTH)

        // Ignore unrelated chats or system promos during the capture window.
        if (!PaymentNotificationParser.looksLikePaymentNotification(cleanTitle, cleanBody)) {
            return
        }

        _capturedSample.value = CapturedNotificationSample(
            packageName = pkg,
            title = cleanTitle,
            text = cleanBody,
            capturedAtMillis = System.currentTimeMillis(),
        )
        stopSampleCapture()
    }

    private fun extractNotificationPayload(
        extras: Bundle,
        useMessagingStyle: Boolean,
    ): NotificationPayload {
        var title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        var text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        var bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()

        if (!useMessagingStyle) {
            return NotificationPayload(title = title, text = text, bigText = bigText)
        }

        // Messaging apps (SMS, WhatsApp) often place the newest message inside EXTRA_MESSAGES.
        val rawMessages: Array<out Parcelable>? = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable::class.java)
            } else {
                @Suppress("DEPRECATION")
                extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            }
        } catch (_: Exception) {
            null
        }

        val lastMessageBundle = rawMessages
            ?.lastOrNull { it is Bundle } as? Bundle

        if (lastMessageBundle != null) {
            val msgSender = extractSenderFromMessageBundle(lastMessageBundle)
            val msgText = lastMessageBundle.getCharSequence("text")?.toString()
            if (!msgSender.isNullOrBlank() && !msgSender.equals("You", ignoreCase = true)) {
                title = msgSender
            }
            if (!msgText.isNullOrBlank()) {
                bigText = msgText
            }
        }

        if (bigText.isNullOrBlank() && (text.isNullOrBlank() || SUMMARY_TEXT_REGEX.matches(text.trim()))) {
            val lastLine = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                ?.lastOrNull { !it.isNullOrBlank() }
                ?.toString()
            if (!lastLine.isNullOrBlank()) {
                text = lastLine
            }
        }

        if (title.isNullOrBlank()) {
            title = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
        }

        return NotificationPayload(title = title, text = text, bigText = bigText)
    }

    private fun extractSenderFromMessageBundle(bundle: Bundle): String? {
        val directSender = bundle.getCharSequence("sender")?.toString()
        if (!directSender.isNullOrBlank()) return directSender

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return try {
                val person = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    bundle.getParcelable("sender_person", Person::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    bundle.getParcelable("sender_person") as? Person
                }
                person?.name?.toString()
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    private fun recordRecentNotificationPackage(pkg: String) {
        if (pkg.isBlank() ||
            pkg == packageName ||
            pkg == "android" ||
            pkg == "com.android.systemui" ||
            PaymentNotificationParser.isBuiltInKnownPackage(pkg)
        ) {
            return
        }
        _recentNotificationPackages.update { current ->
            if (current.firstOrNull() == pkg) return@update current
            buildList(MAX_RECENT_APPS) {
                add(pkg)
                for (existing in current) {
                    if (existing != pkg) add(existing)
                    if (size >= MAX_RECENT_APPS) break
                }
            }
        }
    }

    private fun recordRecentSmsSender(rawSender: String?) {
        if (!PaymentNotificationParser.isValidAutoBankHeader(rawSender)) return
        val coreCode = PaymentNotificationParser.normalizeBankSenderCode(rawSender ?: return) ?: return
        _recentSmsSenders.update { current ->
            if (current.firstOrNull() == coreCode) return@update current
            buildList(MAX_RECENT_SENDERS) {
                add(coreCode)
                for (existing in current) {
                    if (existing != coreCode) add(existing)
                    if (size >= MAX_RECENT_SENDERS) break
                }
            }
        }
    }

    override fun onDestroy() {
        _isConnected.value = false
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val MAX_RECENT_APPS = 20
        private const val MAX_RECENT_SENDERS = 15
        private const val MAX_SAMPLE_LENGTH = 240
        private val MESSAGING_STYLE_PACKAGES = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
        )
        private val SUMMARY_TEXT_REGEX = Regex(
            pattern = """^\d+\s+(?:new\s+)?messages?(?:\s+from\s+\d+\s+chats?)?$""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        @Volatile
        private var activeCapture: CaptureSession? = null

        private var instanceRef: WeakReference<PaymentNotificationListenerService>? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _recentNotificationPackages = MutableStateFlow<List<String>>(emptyList())
        val recentNotificationPackages: StateFlow<List<String>> = _recentNotificationPackages.asStateFlow()

        private val _recentSmsSenders = MutableStateFlow<List<String>>(emptyList())
        val recentSmsSenders: StateFlow<List<String>> = _recentSmsSenders.asStateFlow()

        private val _capturingPackage = MutableStateFlow<String?>(null)
        val capturingPackage: StateFlow<String?> = _capturingPackage.asStateFlow()

        private val _captureExpiresAtMillis = MutableStateFlow(0L)
        val captureExpiresAtMillis: StateFlow<Long> = _captureExpiresAtMillis.asStateFlow()

        private val _capturedSample = MutableStateFlow<CapturedNotificationSample?>(null)
        val capturedSample: StateFlow<CapturedNotificationSample?> = _capturedSample.asStateFlow()

        fun startSampleCapture(
            rawPackageName: String,
            durationSeconds: Int = 60,
        ): Boolean {
            val normalizedPkg = PaymentNotificationParser.normalizePackageName(rawPackageName)
                ?: return false
            val clampedMs = durationSeconds.coerceIn(15, 180) * 1000L
            _capturedSample.value = null
            activeCapture = CaptureSession(
                targetPackage = normalizedPkg,
                expiresAtElapsedMs = SystemClock.elapsedRealtime() + clampedMs,
            )
            _capturingPackage.value = normalizedPkg
            _captureExpiresAtMillis.value = System.currentTimeMillis() + clampedMs
            return true
        }

        fun stopSampleCapture() {
            activeCapture = null
            _capturingPackage.value = null
            _captureExpiresAtMillis.value = 0L
        }

        fun clearCapturedSample() {
            _capturedSample.value = null
        }

        fun clearRecentDiscovery() {
            _recentNotificationPackages.value = emptyList()
            _recentSmsSenders.value = emptyList()
        }

        fun reannounceLatestActiveNotification(settings: SoundboxSettings): Boolean {
            return instanceRef?.get()?.scanAndReannounceActive(settings) ?: false
        }
    }
}
