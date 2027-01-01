package com.kannu.paymentsoundbox.service

import android.app.Notification
import android.app.Person
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.kannu.paymentsoundbox.KannuSoundboxApp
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
 * System-managed NotificationListenerService for Multi-UPI and Bank SMS notification alerts.
 *
 * PRIVACY GUARANTEE:
 * - For non-allowed packages, returns BEFORE reading any notification extras (records only
 *   the packageName in RAM so users can 1-tap add custom apps in Settings).
 * - For SMS notifications, records only valid alphanumeric bank sender codes in RAM
 *   (never stores raw SMS text, OTPs, or personal mobile numbers).
 * - Persists ONLY (amountPaise, timestamp, optional payerName) into local Room storage.
 * - Does NOT require a foreground service, SMS runtime permissions, or INTERNET permission.
 */
class PaymentNotificationListenerService : NotificationListenerService() {

    private data class NotificationPayload(
        val title: String?,
        val text: String?,
        val bigText: String?,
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

        // Fast privacy gate: inspect NO extras for non-allowed packages.
        val pkg = sbn.packageName ?: return
        val cachedSettings = container.latestSettingsSnapshot()
        if (!container.parser.isPackageAllowed(pkg, cachedSettings)) {
            recordRecentNotificationPackage(pkg)
            return
        }

        // Ignore group summary notifications so payments are never double-read.
        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) {
            return
        }

        val extras = notification.extras ?: return
        val isSmsPkg = container.parser.isEnabledSmsPackage(pkg, cachedSettings)
        val payload = extractNotificationPayload(extras, isSmsPkg)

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
            val payload = extractNotificationPayload(extras, isSmsPkg)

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

    private fun extractNotificationPayload(extras: Bundle, isSmsPkg: Boolean): NotificationPayload {
        var title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        var text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        var bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()

        if (!isSmsPkg) {
            return NotificationPayload(title = title, text = text, bigText = bigText)
        }

        // Messaging apps often place the latest SMS inside MessagingStyle EXTRA_MESSAGES.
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
            if (!msgSender.isNullOrBlank()) {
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
        private val SUMMARY_TEXT_REGEX = Regex("""^\d+\s+new\s+messages?$""", RegexOption.IGNORE_CASE)

        private var instanceRef: WeakReference<PaymentNotificationListenerService>? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _recentNotificationPackages = MutableStateFlow<List<String>>(emptyList())
        val recentNotificationPackages: StateFlow<List<String>> = _recentNotificationPackages.asStateFlow()

        private val _recentSmsSenders = MutableStateFlow<List<String>>(emptyList())
        val recentSmsSenders: StateFlow<List<String>> = _recentSmsSenders.asStateFlow()

        fun clearRecentDiscovery() {
            _recentNotificationPackages.value = emptyList()
            _recentSmsSenders.value = emptyList()
        }

        fun reannounceLatestActiveNotification(settings: SoundboxSettings): Boolean {
            return instanceRef?.get()?.scanAndReannounceActive(settings) ?: false
        }
    }
}
