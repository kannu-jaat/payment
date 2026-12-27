package com.kannu.paymentsoundbox.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kannu.paymentsoundbox.domain.model.SoundboxLanguage
import com.kannu.paymentsoundbox.domain.model.SoundboxSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.soundboxDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "kannu_soundbox_preferences",
)

class SoundboxPreferencesRepository(
    private val context: Context,
) {
    private object Keys {
        val SERVICE_ACTIVE = booleanPreferencesKey("service_active")
        val VOICE_ENABLED = booleanPreferencesKey("voice_enabled")
        val LANGUAGE = stringPreferencesKey("language")
        val SPEECH_SPEED = floatPreferencesKey("speech_speed")
        val VOLUME = floatPreferencesKey("volume")
        val PLAY_CHIME = booleanPreferencesKey("play_chime")
        val ANNOUNCE_PAYER_NAME = booleanPreferencesKey("announce_payer_name")
        val CUSTOM_MESSAGE_ENABLED = booleanPreferencesKey("custom_message_enabled")
        val CUSTOM_MESSAGE_TEXT = stringPreferencesKey("custom_message_text")
        val DUPLICATE_FILTER_ENABLED = booleanPreferencesKey("duplicate_filter_enabled")
        val DUPLICATE_WINDOW_SECONDS = intPreferencesKey("duplicate_window_seconds")
        val DETECT_PHONEPE_CONSUMER = booleanPreferencesKey("detect_phonepe_consumer")
        val DETECT_PHONEPE_BUSINESS = booleanPreferencesKey("detect_phonepe_business")
        val REQUIRE_INCOMING_KEYWORDS = booleanPreferencesKey("require_incoming_keywords")
        val IGNORE_BALANCE_AND_WALLET = booleanPreferencesKey("ignore_balance_and_wallet")
        val IGNORE_OUTGOING_PAYMENTS = booleanPreferencesKey("ignore_outgoing_payments")
        val MINIMUM_AMOUNT_RUPEES = intPreferencesKey("minimum_amount_rupees")
        val CUSTOM_IGNORED_KEYWORDS = stringPreferencesKey("custom_ignored_keywords")
    }

    val settingsFlow: Flow<SoundboxSettings> = context.soundboxDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs -> mapPreferences(prefs) }

    suspend fun getCurrentSettings(): SoundboxSettings {
        return settingsFlow.first()
    }

    suspend fun setServiceActive(active: Boolean) {
        context.soundboxDataStore.edit { it[Keys.SERVICE_ACTIVE] = active }
    }

    suspend fun setVoiceEnabled(enabled: Boolean) {
        context.soundboxDataStore.edit { it[Keys.VOICE_ENABLED] = enabled }
    }

    suspend fun setLanguage(language: SoundboxLanguage) {
        context.soundboxDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setSpeechSpeed(speed: Float) {
        context.soundboxDataStore.edit { it[Keys.SPEECH_SPEED] = speed.coerceIn(0.5f, 1.6f) }
    }

    suspend fun setVolume(volume: Float) {
        context.soundboxDataStore.edit { it[Keys.VOLUME] = volume.coerceIn(0.1f, 1.0f) }
    }

    suspend fun setPlayChime(enabled: Boolean) {
        context.soundboxDataStore.edit { it[Keys.PLAY_CHIME] = enabled }
    }

    suspend fun setAnnouncePayerName(enabled: Boolean) {
        context.soundboxDataStore.edit { it[Keys.ANNOUNCE_PAYER_NAME] = enabled }
    }

    suspend fun setCustomMessageEnabled(enabled: Boolean) {
        context.soundboxDataStore.edit { it[Keys.CUSTOM_MESSAGE_ENABLED] = enabled }
    }

    suspend fun setCustomMessageText(message: String) {
        context.soundboxDataStore.edit { it[Keys.CUSTOM_MESSAGE_TEXT] = message.take(150) }
    }

    suspend fun setDuplicateFilterEnabled(enabled: Boolean) {
        context.soundboxDataStore.edit { it[Keys.DUPLICATE_FILTER_ENABLED] = enabled }
    }

    suspend fun setDuplicateWindowSeconds(seconds: Int) {
        context.soundboxDataStore.edit { it[Keys.DUPLICATE_WINDOW_SECONDS] = seconds.coerceIn(5, 120) }
    }

    suspend fun setDetectPhonePeConsumer(enabled: Boolean) {
        context.soundboxDataStore.edit { it[Keys.DETECT_PHONEPE_CONSUMER] = enabled }
    }

    suspend fun setDetectPhonePeBusiness(enabled: Boolean) {
        context.soundboxDataStore.edit { it[Keys.DETECT_PHONEPE_BUSINESS] = enabled }
    }

    suspend fun setRequireIncomingKeywords(enabled: Boolean) {
        context.soundboxDataStore.edit { it[Keys.REQUIRE_INCOMING_KEYWORDS] = enabled }
    }

    suspend fun setIgnoreBalanceAndWallet(enabled: Boolean) {
        context.soundboxDataStore.edit { it[Keys.IGNORE_BALANCE_AND_WALLET] = enabled }
    }

    suspend fun setIgnoreOutgoingPayments(enabled: Boolean) {
        context.soundboxDataStore.edit { it[Keys.IGNORE_OUTGOING_PAYMENTS] = enabled }
    }

    suspend fun setMinimumAmountRupees(amount: Int) {
        context.soundboxDataStore.edit { it[Keys.MINIMUM_AMOUNT_RUPEES] = amount.coerceIn(0, 100000) }
    }

    suspend fun setCustomIgnoredKeywords(keywords: String) {
        context.soundboxDataStore.edit { it[Keys.CUSTOM_IGNORED_KEYWORDS] = keywords.take(300) }
    }

    private fun mapPreferences(prefs: Preferences): SoundboxSettings {
        return SoundboxSettings(
            isServiceActive = prefs[Keys.SERVICE_ACTIVE] ?: true,
            voiceEnabled = prefs[Keys.VOICE_ENABLED] ?: true,
            language = SoundboxLanguage.fromCode(prefs[Keys.LANGUAGE]),
            speechSpeed = prefs[Keys.SPEECH_SPEED] ?: 0.95f,
            volume = prefs[Keys.VOLUME] ?: 1.0f,
            playChimeBeforeSpeech = prefs[Keys.PLAY_CHIME] ?: true,
            announcePayerName = prefs[Keys.ANNOUNCE_PAYER_NAME] ?: false,
            customMessageEnabled = prefs[Keys.CUSTOM_MESSAGE_ENABLED] ?: false,
            customMessageText = prefs[Keys.CUSTOM_MESSAGE_TEXT] ?: "",
            duplicateFilterEnabled = prefs[Keys.DUPLICATE_FILTER_ENABLED] ?: true,
            duplicateWindowSeconds = prefs[Keys.DUPLICATE_WINDOW_SECONDS] ?: 15,
            detectPhonePeConsumer = prefs[Keys.DETECT_PHONEPE_CONSUMER] ?: true,
            detectPhonePeBusiness = prefs[Keys.DETECT_PHONEPE_BUSINESS] ?: false,
            requireIncomingKeywords = prefs[Keys.REQUIRE_INCOMING_KEYWORDS] ?: true,
            ignoreBalanceAndWallet = prefs[Keys.IGNORE_BALANCE_AND_WALLET] ?: true,
            ignoreOutgoingPayments = prefs[Keys.IGNORE_OUTGOING_PAYMENTS] ?: true,
            minimumAmountRupees = prefs[Keys.MINIMUM_AMOUNT_RUPEES] ?: 1,
            customIgnoredKeywords = prefs[Keys.CUSTOM_IGNORED_KEYWORDS] ?: "",
        )
    }
}
