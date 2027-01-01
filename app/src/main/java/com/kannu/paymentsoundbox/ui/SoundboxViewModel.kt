package com.kannu.paymentsoundbox.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kannu.paymentsoundbox.AppContainer
import com.kannu.paymentsoundbox.data.repository.BackupImportResult
import com.kannu.paymentsoundbox.domain.formatter.AmountFormatter
import com.kannu.paymentsoundbox.domain.model.DashboardStats
import com.kannu.paymentsoundbox.domain.model.ListenerConnectionState
import com.kannu.paymentsoundbox.domain.model.PaymentRecord
import com.kannu.paymentsoundbox.domain.model.SmsAppOption
import com.kannu.paymentsoundbox.domain.model.SoundboxLanguage
import com.kannu.paymentsoundbox.domain.model.SoundboxSettings
import com.kannu.paymentsoundbox.domain.model.TtsVoiceStatus
import com.kannu.paymentsoundbox.domain.model.UpiAppOption
import com.kannu.paymentsoundbox.domain.parser.PaymentNotificationParser
import com.kannu.paymentsoundbox.service.NotificationAccessHelper
import com.kannu.paymentsoundbox.service.PaymentNotificationListenerService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

data class SoundboxUiState(
    val settings: SoundboxSettings = SoundboxSettings(),
    val stats: DashboardStats = DashboardStats(),
    val payments: List<PaymentRecord> = emptyList(),
    val isNotificationAccessGranted: Boolean = false,
    val listenerState: ListenerConnectionState = ListenerConnectionState.ACCESS_NOT_GRANTED,
    val voiceStatus: TtsVoiceStatus = TtsVoiceStatus.Initializing,
    val isMediaVolumeMuted: Boolean = false,
    val isPhonePeInstalled: Boolean = false,
    val recentNotificationPackages: List<String> = emptyList(),
    val recentSmsSenders: List<String> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class SoundboxViewModel(
    application: Application,
    private val container: AppContainer,
) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val todayStartMillis = MutableStateFlow(AmountFormatter.startOfDayMillis())
    private val isAccessGranted = MutableStateFlow(NotificationAccessHelper.isNotificationAccessGranted(appContext))
    private val isMediaMuted = MutableStateFlow(container.ttsManager.isMediaVolumeMuted())
    private val isPhonePeInstalled = MutableStateFlow(NotificationAccessHelper.isPhonePeInstalled(appContext))

    private val _isBackupInProgress = MutableStateFlow(false)
    val isBackupInProgress: StateFlow<Boolean> = _isBackupInProgress.asStateFlow()

    private val todayTotalFlow = todayStartMillis.flatMapLatest { start ->
        container.paymentRepository.observeTodayTotalPaise(start)
    }
    private val todayCountFlow = todayStartMillis.flatMapLatest { start ->
        container.paymentRepository.observeTodayCount(start)
    }

    private val statsFlow = combine(
        todayTotalFlow,
        todayCountFlow,
        container.paymentRepository.allPayments,
        container.paymentRepository.latestPayment,
    ) { todayTotal, todayCount, allPayments, latest ->
        DashboardStats(
            todayTotalPaise = todayTotal,
            todayCount = todayCount,
            totalStoredCount = allPayments.size,
            lastPayment = latest,
        )
    }

    private val environmentFlow = combine(
        isAccessGranted,
        PaymentNotificationListenerService.isConnected,
        container.ttsManager.voiceStatus,
        isMediaMuted,
        isPhonePeInstalled,
    ) { granted, connected, voiceStatus, muted, phonePeInstalled ->
        val listenerState = when {
            !granted -> ListenerConnectionState.ACCESS_NOT_GRANTED
            connected -> ListenerConnectionState.CONNECTED
            else -> ListenerConnectionState.CONNECTING
        }
        EnvironmentSnapshot(
            granted = granted,
            listenerState = listenerState,
            voiceStatus = voiceStatus,
            muted = muted,
            phonePeInstalled = phonePeInstalled,
        )
    }

    private val recentDiscoveryFlow = combine(
        PaymentNotificationListenerService.recentNotificationPackages,
        PaymentNotificationListenerService.recentSmsSenders,
    ) { recentApps, recentSenders ->
        recentApps to recentSenders
    }

    val uiState: StateFlow<SoundboxUiState> = combine(
        container.preferencesRepository.settingsFlow,
        statsFlow,
        container.paymentRepository.allPayments,
        environmentFlow,
        recentDiscoveryFlow,
    ) { settings, stats, payments, env, recent ->
        SoundboxUiState(
            settings = settings,
            stats = stats,
            payments = payments,
            isNotificationAccessGranted = env.granted,
            listenerState = env.listenerState,
            voiceStatus = env.voiceStatus,
            isMediaVolumeMuted = env.muted,
            isPhonePeInstalled = env.phonePeInstalled,
            recentNotificationPackages = recent.first,
            recentSmsSenders = recent.second,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SoundboxUiState(),
    )

    init {
        refreshSystemState()
    }

    fun refreshSystemState() {
        todayStartMillis.value = AmountFormatter.startOfDayMillis()
        val granted = NotificationAccessHelper.isNotificationAccessGranted(appContext)
        isAccessGranted.value = granted
        isMediaMuted.value = container.ttsManager.isMediaVolumeMuted()
        isPhonePeInstalled.value = NotificationAccessHelper.isPhonePeInstalled(appContext)
        container.ttsManager.ensureInitialized(container.latestSettingsSnapshot().language)
        if (granted) {
            NotificationAccessHelper.requestListenerRebindIfNeeded(appContext)
        }
    }

    fun toggleServiceActive() {
        val next = !uiState.value.settings.isServiceActive
        viewModelScope.launch {
            container.preferencesRepository.setServiceActive(next)
        }
    }

    fun setVoiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setVoiceEnabled(enabled)
        }
    }

    fun setLanguage(language: SoundboxLanguage) {
        viewModelScope.launch {
            container.preferencesRepository.setLanguage(language)
            container.ttsManager.refreshVoiceStatus(language)
        }
    }

    fun setSpeechSpeed(speed: Float) {
        viewModelScope.launch {
            container.preferencesRepository.setSpeechSpeed(speed)
        }
    }

    fun setVolume(volume: Float) {
        viewModelScope.launch {
            container.preferencesRepository.setVolume(volume)
        }
    }

    fun setPlayChime(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setPlayChime(enabled)
        }
    }

    fun setAnnouncePayerName(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setAnnouncePayerName(enabled)
        }
    }

    fun setCustomMessageEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setCustomMessageEnabled(enabled)
        }
    }

    fun setCustomMessageText(message: String) {
        viewModelScope.launch {
            container.preferencesRepository.setCustomMessageText(message)
        }
    }

    fun setDuplicateFilterEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setDuplicateFilterEnabled(enabled)
            if (!enabled) container.duplicateFilter.clear()
        }
    }

    fun setDuplicateWindowSeconds(seconds: Int) {
        viewModelScope.launch {
            container.preferencesRepository.setDuplicateWindowSeconds(seconds)
        }
    }

    fun setDetectPhonePeConsumer(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setDetectPhonePeConsumer(enabled)
        }
    }

    fun setDetectPhonePeBusiness(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setDetectPhonePeBusiness(enabled)
        }
    }

    fun setUpiAppEnabled(option: UpiAppOption, enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setUpiAppEnabled(option, enabled)
        }
    }

    fun setDetectBankSms(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setDetectBankSms(enabled)
        }
    }

    fun setSmsAppEnabled(option: SmsAppOption, enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setSmsAppEnabled(option, enabled)
        }
    }

    fun setBankSmsAllowAllHeaders(allowAll: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setBankSmsAllowAllHeaders(allowAll)
        }
    }

    fun addCustomApp(
        rawPackageOrPlayUrl: String,
        displayName: String,
        isSmsApp: Boolean = false,
    ): Boolean {
        val pkg = PaymentNotificationParser.normalizePackageName(rawPackageOrPlayUrl) ?: return false

        // Enable built-in option instead of creating a duplicate custom entry.
        UpiAppOption.fromPackage(pkg)?.let { builtIn ->
            setUpiAppEnabled(builtIn, true)
            return true
        }
        SmsAppOption.fromPackage(pkg)?.let { builtIn ->
            setSmsAppEnabled(builtIn, true)
            return true
        }

        viewModelScope.launch {
            container.preferencesRepository.addOrUpdateCustomApp(
                rawPackageName = pkg,
                displayName = displayName,
                isSmsApp = isSmsApp,
            )
        }
        return true
    }

    fun setCustomAppEnabled(packageName: String, enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setCustomAppEnabled(packageName, enabled)
        }
    }

    fun removeCustomApp(packageName: String) {
        viewModelScope.launch {
            container.preferencesRepository.removeCustomApp(packageName)
        }
    }

    fun addCustomBankSender(
        rawSenderCode: String,
        displayName: String,
    ): Boolean {
        val code = PaymentNotificationParser.normalizeBankSenderCode(rawSenderCode) ?: return false
        viewModelScope.launch {
            container.preferencesRepository.addOrUpdateCustomBankSender(
                rawSenderCode = code,
                displayName = displayName,
            )
        }
        return true
    }

    fun setCustomBankSenderEnabled(senderCode: String, enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setCustomBankSenderEnabled(senderCode, enabled)
        }
    }

    fun removeCustomBankSender(senderCode: String) {
        viewModelScope.launch {
            container.preferencesRepository.removeCustomBankSender(senderCode)
        }
    }

    fun clearRecentDiscoveryLists() {
        PaymentNotificationListenerService.clearRecentDiscovery()
    }

    fun setRequireIncomingKeywords(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setRequireIncomingKeywords(enabled)
        }
    }

    fun setIgnoreBalanceAndWallet(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setIgnoreBalanceAndWallet(enabled)
        }
    }

    fun setIgnoreOutgoingPayments(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setIgnoreOutgoingPayments(enabled)
        }
    }

    fun setMinimumAmountRupees(amount: Int) {
        viewModelScope.launch {
            container.preferencesRepository.setMinimumAmountRupees(amount)
        }
    }

    fun setCustomIgnoredKeywords(keywords: String) {
        viewModelScope.launch {
            container.preferencesRepository.setCustomIgnoredKeywords(keywords)
        }
    }

    fun playTestAnnouncement(amountRupees: Long = 50L) {
        isMediaMuted.value = container.ttsManager.isMediaVolumeMuted()
        val testSettings = uiState.value.settings.copy(voiceEnabled = true)
        val samplePayer = if (testSettings.language == SoundboxLanguage.HINDI) "राहुल" else "Rahul"
        container.ttsManager.announcePayment(
            amountPaise = amountRupees * 100L,
            settings = testSettings,
            payerName = samplePayer,
        )
    }

    fun replayPayment(payment: PaymentRecord) {
        isMediaMuted.value = container.ttsManager.isMediaVolumeMuted()
        val replaySettings = uiState.value.settings.copy(voiceEnabled = true)
        container.ttsManager.announcePayment(
            amountPaise = payment.amountPaise,
            settings = replaySettings,
            payerName = payment.payerName,
        )
    }

    fun replayLastPayment(): Boolean {
        val last = uiState.value.stats.lastPayment ?: return false
        replayPayment(last)
        return true
    }

    fun reannounceActiveNotification(): Boolean {
        isMediaMuted.value = container.ttsManager.isMediaVolumeMuted()
        val currentSettings = uiState.value.settings
        return PaymentNotificationListenerService.reannounceLatestActiveNotification(currentSettings)
    }

    fun addManualPayment(
        amountPaise: Long,
        payerName: String?,
        announceNow: Boolean,
    ) {
        if (amountPaise <= 0L) return
        val cleanPayer = payerName?.trim()?.takeIf { it.isNotEmpty() }
        todayStartMillis.value = AmountFormatter.startOfDayMillis()

        viewModelScope.launch {
            container.paymentRepository.recordPayment(
                amountPaise = amountPaise,
                timestamp = System.currentTimeMillis(),
                payerName = cleanPayer,
            )
            if (announceNow) {
                isMediaMuted.value = container.ttsManager.isMediaVolumeMuted()
                val speakSettings = uiState.value.settings.copy(voiceEnabled = true)
                container.ttsManager.announcePayment(
                    amountPaise = amountPaise,
                    settings = speakSettings,
                    payerName = cleanPayer,
                )
            }
        }
    }

    fun deletePayment(paymentId: Long) {
        viewModelScope.launch {
            container.paymentRepository.deletePayment(paymentId)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            container.paymentRepository.clearHistory()
            container.duplicateFilter.clear()
        }
    }

    fun exportBackupToUri(
        uri: Uri,
        onResult: (Result<Unit>) -> Unit,
    ) {
        if (_isBackupInProgress.value) return
        _isBackupInProgress.value = true

        viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    val json = container.paymentRepository.exportBackupJson()
                    val outputStream = try {
                        appContext.contentResolver.openOutputStream(uri, "wt")
                    } catch (_: Exception) {
                        null
                    } ?: appContext.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("Unable to open selected file for writing.")

                    outputStream.use { stream ->
                        stream.write(json.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    }
                }
                Result.success(Unit)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                _isBackupInProgress.value = false
            }
            onResult(result)
        }
    }

    fun importBackupFromUri(
        uri: Uri,
        onResult: (Result<BackupImportResult>) -> Unit,
    ) {
        if (_isBackupInProgress.value) return
        _isBackupInProgress.value = true

        viewModelScope.launch {
            val result = try {
                val importSummary = withContext(Dispatchers.IO) {
                    val rawJson = readBackupTextSafely(uri).removePrefix("\uFEFF")
                    container.paymentRepository.importBackupJson(rawJson)
                }
                todayStartMillis.value = AmountFormatter.startOfDayMillis()
                Result.success(importSummary)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                _isBackupInProgress.value = false
            }
            onResult(result)
        }
    }

    private fun readBackupTextSafely(uri: Uri): String {
        val inputStream = appContext.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Unable to open selected backup file.")

        return inputStream.use { stream ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var totalBytes = 0
            while (true) {
                val read = stream.read(chunk)
                if (read == -1) break
                totalBytes += read
                if (totalBytes > MAX_BACKUP_BYTES) {
                    throw IllegalArgumentException("Backup file is too large (max 10 MB).")
                }
                buffer.write(chunk, 0, read)
            }
            buffer.toString(Charsets.UTF_8.name())
        }
    }

    private data class EnvironmentSnapshot(
        val granted: Boolean,
        val listenerState: ListenerConnectionState,
        val voiceStatus: TtsVoiceStatus,
        val muted: Boolean,
        val phonePeInstalled: Boolean,
    )

    class Factory(
        private val application: Application,
        private val container: AppContainer,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SoundboxViewModel(application, container) as T
        }
    }

    companion object {
        private const val MAX_BACKUP_BYTES = 10 * 1024 * 1024
    }
}
