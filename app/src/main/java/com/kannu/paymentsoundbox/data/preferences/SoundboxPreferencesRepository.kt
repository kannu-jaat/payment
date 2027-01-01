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
import com.kannu.paymentsoundbox.domain.model.CustomAppEntry
import com.kannu.paymentsoundbox.domain.model.CustomBankSenderEntry
import com.kannu.paymentsoundbox.domain.model.SmsAppOption
import com.kannu.paymentsoundbox.domain.model.SoundboxLanguage
import com.kannu.paymentsoundbox.domain.model.SoundboxSettings
import com.kannu.paymentsoundbox.domain.model.UpiAppOption
import com.kannu.paymentsoundbox.domain.parser.PaymentNotificationParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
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
        // Existing PhonePe keys kept intact
        val DETECT_PHONEPE_CONSUMER = booleanPreferencesKey("detect_phonepe_consumer")
        val DETECT_PHONEPE_BUSINESS = booleanPreferencesKey("detect_phonepe_business")
        // Multi-UPI keys
        val DETECT_GPAY = booleanPreferencesKey("detect_gpay")
        val DETECT_GPAY_BUSINESS = booleanPreferencesKey("detect_gpay_business")
        val DETECT_PAYTM = booleanPreferencesKey("detect_paytm")
        val DETECT_PAYTM_BUSINESS = booleanPreferencesKey("detect_paytm_business")
        val DETECT_FAMAPP = booleanPreferencesKey("detect_famapp")
        val DETECT_BHARATPE_BUSINESS = booleanPreferencesKey("detect_bharatpe_business")
        val DETECT_BHARATPE = booleanPreferencesKey("detect_bharatpe")
        val DETECT_BHIM = booleanPreferencesKey("detect_bhim")
        val DETECT_AMAZON_PAY = booleanPreferencesKey("detect_amazon_pay")
        // Custom apps (JSON array stored in Preferences DataStore)
        val CUSTOM_APPS_JSON = stringPreferencesKey("custom_apps_json")
        // Bank SMS keys
        val DETECT_BANK_SMS = booleanPreferencesKey("detect_bank_sms")
        val DETECT_GOOGLE_MESSAGES = booleanPreferencesKey("detect_google_messages")
        val DETECT_SYSTEM_MESSAGES = booleanPreferencesKey("detect_system_messages")
        val DETECT_SAMSUNG_MESSAGES = booleanPreferencesKey("detect_samsung_messages")
        val BANK_SMS_ALLOW_ALL_HEADERS = booleanPreferencesKey("bank_sms_allow_all_headers")
        val CUSTOM_BANK_SENDERS_JSON = stringPreferencesKey("custom_bank_senders_json")
        // Content filters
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

    suspend fun setUpiAppEnabled(option: UpiAppOption, enabled: Boolean) {
        val key = when (option) {
            UpiAppOption.PHONEPE -> Keys.DETECT_PHONEPE_CONSUMER
            UpiAppOption.PHONEPE_BUSINESS -> Keys.DETECT_PHONEPE_BUSINESS
            UpiAppOption.GPAY -> Keys.DETECT_GPAY
            UpiAppOption.GPAY_BUSINESS -> Keys.DETECT_GPAY_BUSINESS
            UpiAppOption.PAYTM -> Keys.DETECT_PAYTM
            UpiAppOption.PAYTM_BUSINESS -> Keys.DETECT_PAYTM_BUSINESS
            UpiAppOption.FAMAPP -> Keys.DETECT_FAMAPP
            UpiAppOption.BHARATPE_BUSINESS -> Keys.DETECT_BHARATPE_BUSINESS
            UpiAppOption.BHARATPE -> Keys.DETECT_BHARATPE
            UpiAppOption.BHIM -> Keys.DETECT_BHIM
            UpiAppOption.AMAZON_PAY -> Keys.DETECT_AMAZON_PAY
        }
        context.soundboxDataStore.edit { it[key] = enabled }
    }

    suspend fun setDetectBankSms(enabled: Boolean) {
        context.soundboxDataStore.edit { it[Keys.DETECT_BANK_SMS] = enabled }
    }

    suspend fun setSmsAppEnabled(option: SmsAppOption, enabled: Boolean) {
        val key = when (option) {
            SmsAppOption.GOOGLE_MESSAGES -> Keys.DETECT_GOOGLE_MESSAGES
            SmsAppOption.SYSTEM_MESSAGES -> Keys.DETECT_SYSTEM_MESSAGES
            SmsAppOption.SAMSUNG_MESSAGES -> Keys.DETECT_SAMSUNG_MESSAGES
        }
        context.soundboxDataStore.edit { it[key] = enabled }
    }

    suspend fun setBankSmsAllowAllHeaders(allowAll: Boolean) {
        context.soundboxDataStore.edit { it[Keys.BANK_SMS_ALLOW_ALL_HEADERS] = allowAll }
    }

    suspend fun addOrUpdateCustomApp(
        rawPackageName: String,
        displayName: String,
        isSmsApp: Boolean = false,
    ): Boolean {
        val normalizedPackage = PaymentNotificationParser.normalizePackageName(rawPackageName)
            ?: return false
        val cleanName = displayName.trim().take(40).ifEmpty {
            normalizedPackage.substringAfterLast('.').ifEmpty { normalizedPackage }
        }

        context.soundboxDataStore.edit { prefs ->
            val current = decodeCustomApps(prefs[Keys.CUSTOM_APPS_JSON]).toMutableList()
            val existingIndex = current.indexOfFirst { it.packageName == normalizedPackage }
            val updatedEntry = CustomAppEntry(
                packageName = normalizedPackage,
                displayName = cleanName,
                enabled = true,
                isSmsApp = isSmsApp,
            )
            if (existingIndex >= 0) {
                current[existingIndex] = updatedEntry
            } else {
                if (current.size >= MAX_CUSTOM_APPS) return@edit
                current.add(updatedEntry)
            }
            prefs[Keys.CUSTOM_APPS_JSON] = encodeCustomApps(current)
        }
        return true
    }

    suspend fun setCustomAppEnabled(packageName: String, enabled: Boolean) {
        context.soundboxDataStore.edit { prefs ->
            val current = decodeCustomApps(prefs[Keys.CUSTOM_APPS_JSON])
            val updated = current.map { entry ->
                if (entry.packageName == packageName) entry.copy(enabled = enabled) else entry
            }
            prefs[Keys.CUSTOM_APPS_JSON] = encodeCustomApps(updated)
        }
    }

    suspend fun removeCustomApp(packageName: String) {
        context.soundboxDataStore.edit { prefs ->
            val current = decodeCustomApps(prefs[Keys.CUSTOM_APPS_JSON])
            val updated = current.filterNot { it.packageName == packageName }
            prefs[Keys.CUSTOM_APPS_JSON] = encodeCustomApps(updated)
        }
    }

    suspend fun addOrUpdateCustomBankSender(
        rawSenderCode: String,
        displayName: String,
    ): Boolean {
        val normalizedCode = PaymentNotificationParser.normalizeBankSenderCode(rawSenderCode)
            ?: return false
        val cleanName = displayName.trim().take(40).ifEmpty { normalizedCode }

        context.soundboxDataStore.edit { prefs ->
            val current = decodeCustomBankSenders(prefs[Keys.CUSTOM_BANK_SENDERS_JSON]).toMutableList()
            val existingIndex = current.indexOfFirst { it.senderCode == normalizedCode }
            val updatedEntry = CustomBankSenderEntry(
                senderCode = normalizedCode,
                displayName = cleanName,
                enabled = true,
            )
            if (existingIndex >= 0) {
                current[existingIndex] = updatedEntry
            } else {
                if (current.size >= MAX_CUSTOM_BANK_SENDERS) return@edit
                current.add(updatedEntry)
            }
            prefs[Keys.CUSTOM_BANK_SENDERS_JSON] = encodeCustomBankSenders(current)
        }
        return true
    }

    suspend fun setCustomBankSenderEnabled(senderCode: String, enabled: Boolean) {
        val normalizedCode = PaymentNotificationParser.normalizeBankSenderCode(senderCode)
            ?: senderCode.trim().uppercase()
        context.soundboxDataStore.edit { prefs ->
            val current = decodeCustomBankSenders(prefs[Keys.CUSTOM_BANK_SENDERS_JSON])
            val updated = current.map { entry ->
                if (entry.senderCode == normalizedCode) entry.copy(enabled = enabled) else entry
            }
            prefs[Keys.CUSTOM_BANK_SENDERS_JSON] = encodeCustomBankSenders(updated)
        }
    }

    suspend fun removeCustomBankSender(senderCode: String) {
        val normalizedCode = PaymentNotificationParser.normalizeBankSenderCode(senderCode)
            ?: senderCode.trim().uppercase()
        context.soundboxDataStore.edit { prefs ->
            val current = decodeCustomBankSenders(prefs[Keys.CUSTOM_BANK_SENDERS_JSON])
            val updated = current.filterNot { it.senderCode == normalizedCode }
            prefs[Keys.CUSTOM_BANK_SENDERS_JSON] = encodeCustomBankSenders(updated)
        }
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
            detectGPay = prefs[Keys.DETECT_GPAY] ?: false,
            detectGPayBusiness = prefs[Keys.DETECT_GPAY_BUSINESS] ?: false,
            detectPaytm = prefs[Keys.DETECT_PAYTM] ?: false,
            detectPaytmBusiness = prefs[Keys.DETECT_PAYTM_BUSINESS] ?: false,
            detectFamApp = prefs[Keys.DETECT_FAMAPP] ?: false,
            detectBharatPeBusiness = prefs[Keys.DETECT_BHARATPE_BUSINESS] ?: false,
            detectBharatPe = prefs[Keys.DETECT_BHARATPE] ?: false,
            detectBhim = prefs[Keys.DETECT_BHIM] ?: false,
            detectAmazonPay = prefs[Keys.DETECT_AMAZON_PAY] ?: false,
            customApps = decodeCustomApps(prefs[Keys.CUSTOM_APPS_JSON]),
            detectBankSms = prefs[Keys.DETECT_BANK_SMS] ?: false,
            detectGoogleMessages = prefs[Keys.DETECT_GOOGLE_MESSAGES] ?: true,
            detectSystemMessages = prefs[Keys.DETECT_SYSTEM_MESSAGES] ?: true,
            detectSamsungMessages = prefs[Keys.DETECT_SAMSUNG_MESSAGES] ?: true,
            bankSmsAllowAllHeaders = prefs[Keys.BANK_SMS_ALLOW_ALL_HEADERS] ?: true,
            customBankSenders = decodeCustomBankSenders(prefs[Keys.CUSTOM_BANK_SENDERS_JSON]),
            requireIncomingKeywords = prefs[Keys.REQUIRE_INCOMING_KEYWORDS] ?: true,
            ignoreBalanceAndWallet = prefs[Keys.IGNORE_BALANCE_AND_WALLET] ?: true,
            ignoreOutgoingPayments = prefs[Keys.IGNORE_OUTGOING_PAYMENTS] ?: true,
            minimumAmountRupees = prefs[Keys.MINIMUM_AMOUNT_RUPEES] ?: 1,
            customIgnoredKeywords = prefs[Keys.CUSTOM_IGNORED_KEYWORDS] ?: "",
        )
    }

    private fun encodeCustomApps(entries: List<CustomAppEntry>): String {
        val array = JSONArray()
        for (entry in entries) {
            val obj = JSONObject()
                .put("packageName", entry.packageName)
                .put("displayName", entry.displayName)
                .put("enabled", entry.enabled)
                .put("isSmsApp", entry.isSmsApp)
            array.put(obj)
        }
        return array.toString()
    }

    private fun decodeCustomApps(raw: String?): List<CustomAppEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val pkg = obj.optString("packageName").trim()
                    if (pkg.isEmpty()) continue
                    val name = obj.optString("displayName").trim().ifEmpty { pkg }
                    val enabled = obj.optBoolean("enabled", true)
                    val isSms = obj.optBoolean("isSmsApp", false)
                    add(CustomAppEntry(pkg, name, enabled, isSms))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeCustomBankSenders(entries: List<CustomBankSenderEntry>): String {
        val array = JSONArray()
        for (entry in entries) {
            val obj = JSONObject()
                .put("senderCode", entry.senderCode)
                .put("displayName", entry.displayName)
                .put("enabled", entry.enabled)
            array.put(obj)
        }
        return array.toString()
    }

    private fun decodeCustomBankSenders(raw: String?): List<CustomBankSenderEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val code = obj.optString("senderCode").trim().uppercase()
                    if (code.isEmpty()) continue
                    val name = obj.optString("displayName").trim().ifEmpty { code }
                    val enabled = obj.optBoolean("enabled", true)
                    add(CustomBankSenderEntry(code, name, enabled))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    companion object {
        private const val MAX_CUSTOM_APPS = 50
        private const val MAX_CUSTOM_BANK_SENDERS = 100
    }
}
