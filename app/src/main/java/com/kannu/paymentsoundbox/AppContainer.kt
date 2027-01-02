package com.kannu.paymentsoundbox

import android.content.Context
import com.kannu.paymentsoundbox.data.audio.SoundboxAudioStorage
import com.kannu.paymentsoundbox.data.local.PaymentDatabase
import com.kannu.paymentsoundbox.data.preferences.SoundboxPreferencesRepository
import com.kannu.paymentsoundbox.data.repository.PaymentRepository
import com.kannu.paymentsoundbox.domain.model.SoundboxSettings
import com.kannu.paymentsoundbox.domain.parser.DuplicatePaymentFilter
import com.kannu.paymentsoundbox.domain.parser.PaymentNotificationParser
import com.kannu.paymentsoundbox.service.SoundboxTtsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * Lightweight manual dependency container (no Hilt/DI code-gen bloat).
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext
    private val containerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val database: PaymentDatabase = PaymentDatabase.getInstance(appContext)

    val audioStorage: SoundboxAudioStorage = SoundboxAudioStorage(appContext)
    val paymentRepository: PaymentRepository = PaymentRepository(database.paymentDao())
    val preferencesRepository: SoundboxPreferencesRepository = SoundboxPreferencesRepository(appContext)
    val parser: PaymentNotificationParser = PaymentNotificationParser()
    val duplicateFilter: DuplicatePaymentFilter = DuplicatePaymentFilter()
    val ttsManager: SoundboxTtsManager = SoundboxTtsManager(appContext, audioStorage)

    // Hot snapshot for fast zero-allocation package gating inside onNotificationPosted.
    val settingsState: StateFlow<SoundboxSettings> = preferencesRepository.settingsFlow
        .stateIn(
            scope = containerScope,
            started = SharingStarted.Eagerly,
            initialValue = SoundboxSettings(),
        )

    fun latestSettingsSnapshot(): SoundboxSettings = settingsState.value
}
