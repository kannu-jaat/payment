package com.kannu.paymentsoundbox.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kannu.paymentsoundbox.AppContainer
import com.kannu.paymentsoundbox.domain.formatter.AmountFormatter
import com.kannu.paymentsoundbox.domain.model.DashboardStats
import com.kannu.paymentsoundbox.domain.model.ListenerConnectionState
import com.kannu.paymentsoundbox.domain.model.PaymentRecord
import com.kannu.paymentsoundbox.domain.model.SoundboxLanguage
import com.kannu.paymentsoundbox.domain.model.SoundboxSettings
import com.kannu.paymentsoundbox.domain.model.TtsVoiceStatus
import com.kannu.paymentsoundbox.service.NotificationAccessHelper
import com.kannu.paymentsoundbox.service.PaymentNotificationListenerService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SoundboxUiState(
    val settings: SoundboxSettings = SoundboxSettings(),
    val stats: DashboardStats = DashboardStats(),
    val payments: List<PaymentRecord> = emptyList(),
    val isNotificationAccessGranted: Boolean = false,
    val listenerState: ListenerConnectionState = ListenerConnectionState.ACCESS_NOT_GRANTED,
    val voiceStatus: TtsVoiceStatus = TtsVoiceStatus.Initializing,
    val isMediaVolumeMuted: Boolean = false,
    val isPhonePeInstalled: Boolean = false,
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

    val uiState: StateFlow<SoundboxUiState> = combine(
        container.preferencesRepository.settingsFlow,
        statsFlow,
        container.paymentRepository.allPayments,
        environmentFlow,
    ) { settings, stats, payments, env ->
        SoundboxUiState(
            settings = settings,
            stats = stats,
            payments = payments,
            isNotificationAccessGranted = env.granted,
            listenerState = env.listenerState,
            voiceStatus = env.voiceStatus,
            isMediaVolumeMuted = env.muted,
            isPhonePeInstalled = env.phonePeInstalled,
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

    fun clearHistory() {
        viewModelScope.launch {
            container.paymentRepository.clearHistory()
            container.duplicateFilter.clear()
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
}
