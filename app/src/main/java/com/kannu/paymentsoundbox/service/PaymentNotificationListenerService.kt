package com.kannu.paymentsoundbox.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.kannu.paymentsoundbox.KannuSoundboxApp
import com.kannu.paymentsoundbox.domain.model.NotificationParseResult
import com.kannu.paymentsoundbox.domain.model.SoundboxSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * System-managed NotificationListenerService for PhonePe incoming payment alerts.
 *
 * PRIVACY GUARANTEE:
 * - Immediately returns for every non-allowed package without inspecting notification extras.
 * - Never processes or stores OTPs, WhatsApp messages, or unrelated notifications.
 * - Never saves raw notification text or UPI details.
 * - Persists ONLY (amountPaise, timestamp, optional payerName) into local Room storage.
 * - Does NOT require a foreground service or INTERNET permission.
 */
class PaymentNotificationListenerService : NotificationListenerService() {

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

        // Fast privacy gate: ignore non-PhonePe notifications BEFORE reading any extras.
        val pkg = sbn.packageName ?: return
        val cachedSettings = container.latestSettingsSnapshot()
        if (!container.parser.isPackageAllowed(pkg, cachedSettings)) {
            return
        }

        // Ignore ongoing/group summary notifications so payments are never double-read.
        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) {
            return
        }

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val notificationKey = sbn.key
        val eventTimestamp = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()

        serviceScope.launch {
            val settings = container.preferencesRepository.getCurrentSettings()
            if (!settings.isServiceActive) return@launch

            val parseResult = container.parser.parse(
                packageName = pkg,
                title = title,
                text = text,
                bigText = bigText,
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

            // Store amount (in integer paise), timestamp, and optional payer name locally.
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
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()

            val parseResult = container.parser.parse(
                packageName = pkg,
                title = title,
                text = text,
                bigText = bigText,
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

    override fun onDestroy() {
        _isConnected.value = false
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private var instanceRef: WeakReference<PaymentNotificationListenerService>? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        fun reannounceLatestActiveNotification(settings: SoundboxSettings): Boolean {
            return instanceRef?.get()?.scanAndReannounceActive(settings) ?: false
        }
    }
}
