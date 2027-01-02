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
import com.kannu.paymentsoundbox.data.audio.AudioImportResult
import com.kannu.paymentsoundbox.domain.model.ChimeMode
import com.kannu.paymentsoundbox.domain.model.CustomAppEntry
import com.kannu.paymentsoundbox.domain.model.CustomBankSenderEntry
import com.kannu.paymentsoundbox.domain.model.CustomEndMessageMode
import com.kannu.paymentsoundbox.domain.model.NotificationFormatRule
import com.kannu.paymentsoundbox.domain.model.NotificationTemplateField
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
import java.util.Locale
import java.util.UUID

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
        val CHIME_MODE = stringPreferencesKey("chime_mode")
        val CUSTOM_CHIME_FILE_NAME = stringPreferencesKey("custom_chime_file_name")
        val CUSTOM_CHIME_DISPLAY_NAME = stringPreferencesKey("custom_chime_display_name")
        val ANNOUNCE_PAYER_NAME = booleanPreferencesKey("announce_payer_name")
        val CUSTOM_MESSAGE_ENABLED = booleanPreferencesKey("custom_message_enabled")
        val CUSTOM_MESSAGE_TEXT = stringPreferencesKey("custom_message_text")
        val CUSTOM_END_MESSAGE_MODE = stringPreferencesKey("custom_end_message_mode")
        val CUSTOM_END_AUDIO_FILE_NAME = stringPreferencesKey("custom_end_audio_file_name")
        val CUSTOM_END_AUDIO_DISPLAY_NAME = stringPreferencesKey("custom_end_audio_display_name")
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
        // Custom apps and exact notification format templates
        val CUSTOM_APPS_JSON = stringPreferencesKey("custom_apps_json")
        val NOTIFICATION_FORMAT_RULES_JSON = stringPreferencesKey("notification_format_rules_json")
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
        context.soundboxDataStore.edit { prefs ->
            prefs[Keys.PLAY_CHIME] = enabled
            prefs[Keys.CHIME_MODE] = if (enabled) {
                if (!prefs[Keys.CUSTOM_CHIME_FILE_NAME].isNullOrBlank()) {
                    ChimeMode.CUSTOM_AUDIO.code
                } else {
                    ChimeMode.DEFAULT_BEEP.code
                }
            } else {
                ChimeMode.OFF.code
            }
        }
    }

    suspend fun setChimeMode(mode: ChimeMode) {
        context.soundboxDataStore.edit { prefs ->
            prefs[Keys.CHIME_MODE] = mode.code
            prefs[Keys.PLAY_CHIME] = mode != ChimeMode.OFF
        }
    }

    suspend fun setCustomChimeAudio(fileName: String, displayName: String) {
        context.soundboxDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_CHIME_FILE_NAME] = fileName
            prefs[Keys.CUSTOM_CHIME_DISPLAY_NAME] = displayName.take(60)
            prefs[Keys.CHIME_MODE] = ChimeMode.CUSTOM_AUDIO.code
            prefs[Keys.PLAY_CHIME] = true
        }
    }

    suspend fun clearCustomChimeAudio() {
        context.soundboxDataStore.edit { prefs ->
            prefs.remove(Keys.CUSTOM_CHIME_FILE_NAME)
            prefs.remove(Keys.CUSTOM_CHIME_DISPLAY_NAME)
            if (prefs[Keys.CHIME_MODE] == ChimeMode.CUSTOM_AUDIO.code) {
                prefs[Keys.CHIME_MODE] = ChimeMode.DEFAULT_BEEP.code
                prefs[Keys.PLAY_CHIME] = true
            }
        }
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

    suspend fun setCustomEndMessageMode(mode: CustomEndMessageMode) {
        context.soundboxDataStore.edit { it[Keys.CUSTOM_END_MESSAGE_MODE] = mode.code }
    }

    suspend fun setCustomEndAudio(fileName: String, displayName: String) {
        context.soundboxDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_END_AUDIO_FILE_NAME] = fileName
            prefs[Keys.CUSTOM_END_AUDIO_DISPLAY_NAME] = displayName.take(60)
            prefs[Keys.CUSTOM_MESSAGE_ENABLED] = true
            if (prefs[Keys.CUSTOM_END_MESSAGE_MODE] == CustomEndMessageMode.TEXT.code ||
                prefs[Keys.CUSTOM_END_MESSAGE_MODE].isNullOrBlank()
            ) {
                prefs[Keys.CUSTOM_END_MESSAGE_MODE] = CustomEndMessageMode.AUDIO.code
            }
        }
    }

    suspend fun clearCustomEndAudio() {
        context.soundboxDataStore.edit { prefs ->
            prefs.remove(Keys.CUSTOM_END_AUDIO_FILE_NAME)
            prefs.remove(Keys.CUSTOM_END_AUDIO_DISPLAY_NAME)
            val currentMode = CustomEndMessageMode.fromCode(prefs[Keys.CUSTOM_END_MESSAGE_MODE])
            if (currentMode == CustomEndMessageMode.AUDIO || currentMode == CustomEndMessageMode.BOTH) {
                prefs[Keys.CUSTOM_END_MESSAGE_MODE] = CustomEndMessageMode.TEXT.code
            }
        }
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
            val currentApps = decodeCustomApps(prefs[Keys.CUSTOM_APPS_JSON])
            val updatedApps = currentApps.filterNot { it.packageName == packageName }
            prefs[Keys.CUSTOM_APPS_JSON] = encodeCustomApps(updatedApps)

            // Remove format rules belonging to the deleted custom app so DataStore stays tidy.
            val currentRules = decodeFormatRules(prefs[Keys.NOTIFICATION_FORMAT_RULES_JSON])
            val updatedRules = currentRules.filterNot { it.packageName == packageName }
            prefs[Keys.NOTIFICATION_FORMAT_RULES_JSON] = encodeFormatRules(updatedRules)
        }
    }

    suspend fun addOrUpdateNotificationFormatRule(
        id: String? = null,
        rawPackageName: String,
        label: String,
        pattern: String,
        matchField: NotificationTemplateField = NotificationTemplateField.COMBINED,
        enabled: Boolean = true,
    ): Boolean {
        val normalizedPackage = PaymentNotificationParser.normalizePackageName(rawPackageName)
            ?: return false
        val cleanPattern = pattern.trim().take(240)
        if (cleanPattern.isEmpty() || !cleanPattern.contains("{amount}", ignoreCase = true)) {
            return false
        }

        val ruleId = id?.trim()?.takeIf { it.isNotEmpty() } ?: UUID.randomUUID().toString().take(8)
        val cleanLabel = label.trim().take(40).ifEmpty {
            UpiAppOption.fromPackage(normalizedPackage)?.displayName
                ?: normalizedPackage.substringAfterLast('.').ifEmpty { normalizedPackage }
        }

        context.soundboxDataStore.edit { prefs ->
            val current = decodeFormatRules(prefs[Keys.NOTIFICATION_FORMAT_RULES_JSON]).toMutableList()
            val existingIndex = current.indexOfFirst { it.id == ruleId }
            val updatedRule = NotificationFormatRule(
                id = ruleId,
                packageName = normalizedPackage,
                label = cleanLabel,
                pattern = cleanPattern,
                matchField = matchField,
                enabled = enabled,
            )
            if (existingIndex >= 0) {
                current[existingIndex] = updatedRule
            } else {
                if (current.size >= MAX_FORMAT_RULES) return@edit
                current.add(updatedRule)
            }
            prefs[Keys.NOTIFICATION_FORMAT_RULES_JSON] = encodeFormatRules(current)
        }
        return true
    }

    suspend fun setNotificationFormatRuleEnabled(ruleId: String, enabled: Boolean) {
        context.soundboxDataStore.edit { prefs ->
            val current = decodeFormatRules(prefs[Keys.NOTIFICATION_FORMAT_RULES_JSON])
            val updated = current.map { entry ->
                if (entry.id == ruleId) entry.copy(enabled = enabled) else entry
            }
            prefs[Keys.NOTIFICATION_FORMAT_RULES_JSON] = encodeFormatRules(updated)
        }
    }

    suspend fun removeNotificationFormatRule(ruleId: String) {
        context.soundboxDataStore.edit { prefs ->
            val current = decodeFormatRules(prefs[Keys.NOTIFICATION_FORMAT_RULES_JSON])
            val updated = current.filterNot { it.id == ruleId }
            prefs[Keys.NOTIFICATION_FORMAT_RULES_JSON] = encodeFormatRules(updated)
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
            ?: senderCode.trim().uppercase(Locale.ROOT)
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
            ?: senderCode.trim().uppercase(Locale.ROOT)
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

    fun settingsToBackupJson(settings: SoundboxSettings): JSONObject {
        return JSONObject().apply {
            put("isServiceActive", settings.isServiceActive)
            put("voiceEnabled", settings.voiceEnabled)
            put("language", settings.language.code)
            put("speechSpeed", settings.speechSpeed.toDouble())
            put("volume", settings.volume.toDouble())
            put("playChimeBeforeSpeech", settings.chimeMode != ChimeMode.OFF)
            put("chimeMode", settings.chimeMode.code)
            put("announcePayerName", settings.announcePayerName)
            put("customMessageEnabled", settings.customMessageEnabled)
            put("customMessageText", settings.customMessageText)
            put("customEndMessageMode", settings.customEndMessageMode.code)
            put("duplicateFilterEnabled", settings.duplicateFilterEnabled)
            put("duplicateWindowSeconds", settings.duplicateWindowSeconds)
            put("detectPhonePeConsumer", settings.detectPhonePeConsumer)
            put("detectPhonePeBusiness", settings.detectPhonePeBusiness)
            put("detectGPay", settings.detectGPay)
            put("detectGPayBusiness", settings.detectGPayBusiness)
            put("detectPaytm", settings.detectPaytm)
            put("detectPaytmBusiness", settings.detectPaytmBusiness)
            put("detectFamApp", settings.detectFamApp)
            put("detectBharatPeBusiness", settings.detectBharatPeBusiness)
            put("detectBharatPe", settings.detectBharatPe)
            put("detectBhim", settings.detectBhim)
            put("detectAmazonPay", settings.detectAmazonPay)
            put("customApps", JSONArray(encodeCustomApps(settings.customApps)))
            put("notificationFormatRules", JSONArray(encodeFormatRules(settings.notificationFormatRules)))
            put("detectBankSms", settings.detectBankSms)
            put("detectGoogleMessages", settings.detectGoogleMessages)
            put("detectSystemMessages", settings.detectSystemMessages)
            put("detectSamsungMessages", settings.detectSamsungMessages)
            put("bankSmsAllowAllHeaders", settings.bankSmsAllowAllHeaders)
            put("customBankSenders", JSONArray(encodeCustomBankSenders(settings.customBankSenders)))
            put("requireIncomingKeywords", settings.requireIncomingKeywords)
            put("ignoreBalanceAndWallet", settings.ignoreBalanceAndWallet)
            put("ignoreOutgoingPayments", settings.ignoreOutgoingPayments)
            put("minimumAmountRupees", settings.minimumAmountRupees)
            put("customIgnoredKeywords", settings.customIgnoredKeywords)
        }
    }

    suspend fun restoreSettingsFromBackupJson(
        settingsJson: JSONObject?,
        restoredChimeAudio: AudioImportResult?,
        restoredEndAudio: AudioImportResult?,
    ): Boolean {
        if (settingsJson == null && restoredChimeAudio == null && restoredEndAudio == null) {
            return false
        }

        context.soundboxDataStore.edit { prefs ->
            if (settingsJson != null) {
                fun optBool(key: String): Boolean? =
                    if (settingsJson.has(key) && !settingsJson.isNull(key)) settingsJson.optBoolean(key) else null

                fun optInt(key: String): Int? =
                    if (settingsJson.has(key) && !settingsJson.isNull(key)) settingsJson.optInt(key) else null

                fun optFloat(key: String): Float? =
                    if (settingsJson.has(key) && !settingsJson.isNull(key)) settingsJson.optDouble(key).toFloat() else null

                fun optStr(key: String): String? =
                    if (settingsJson.has(key) && !settingsJson.isNull(key)) settingsJson.optString(key) else null

                optBool("isServiceActive")?.let { prefs[Keys.SERVICE_ACTIVE] = it }
                optBool("voiceEnabled")?.let { prefs[Keys.VOICE_ENABLED] = it }
                optStr("language")?.let { prefs[Keys.LANGUAGE] = SoundboxLanguage.fromCode(it).code }
                optFloat("speechSpeed")?.takeIf { it.isFinite() }?.let {
                    prefs[Keys.SPEECH_SPEED] = it.coerceIn(0.5f, 1.6f)
                }
                optFloat("volume")?.takeIf { it.isFinite() }?.let {
                    prefs[Keys.VOLUME] = it.coerceIn(0.1f, 1.0f)
                }
                optBool("announcePayerName")?.let { prefs[Keys.ANNOUNCE_PAYER_NAME] = it }
                optBool("customMessageEnabled")?.let { prefs[Keys.CUSTOM_MESSAGE_ENABLED] = it }
                optStr("customMessageText")?.let { prefs[Keys.CUSTOM_MESSAGE_TEXT] = it.take(150) }
                optBool("duplicateFilterEnabled")?.let { prefs[Keys.DUPLICATE_FILTER_ENABLED] = it }
                optInt("duplicateWindowSeconds")?.let {
                    prefs[Keys.DUPLICATE_WINDOW_SECONDS] = it.coerceIn(5, 120)
                }
                optBool("detectPhonePeConsumer")?.let { prefs[Keys.DETECT_PHONEPE_CONSUMER] = it }
                optBool("detectPhonePeBusiness")?.let { prefs[Keys.DETECT_PHONEPE_BUSINESS] = it }
                optBool("detectGPay")?.let { prefs[Keys.DETECT_GPAY] = it }
                optBool("detectGPayBusiness")?.let { prefs[Keys.DETECT_GPAY_BUSINESS] = it }
                optBool("detectPaytm")?.let { prefs[Keys.DETECT_PAYTM] = it }
                optBool("detectPaytmBusiness")?.let { prefs[Keys.DETECT_PAYTM_BUSINESS] = it }
                optBool("detectFamApp")?.let { prefs[Keys.DETECT_FAMAPP] = it }
                optBool("detectBharatPeBusiness")?.let { prefs[Keys.DETECT_BHARATPE_BUSINESS] = it }
                optBool("detectBharatPe")?.let { prefs[Keys.DETECT_BHARATPE] = it }
                optBool("detectBhim")?.let { prefs[Keys.DETECT_BHIM] = it }
                optBool("detectAmazonPay")?.let { prefs[Keys.DETECT_AMAZON_PAY] = it }
                optBool("detectBankSms")?.let { prefs[Keys.DETECT_BANK_SMS] = it }
                optBool("detectGoogleMessages")?.let { prefs[Keys.DETECT_GOOGLE_MESSAGES] = it }
                optBool("detectSystemMessages")?.let { prefs[Keys.DETECT_SYSTEM_MESSAGES] = it }
                optBool("detectSamsungMessages")?.let { prefs[Keys.DETECT_SAMSUNG_MESSAGES] = it }
                optBool("bankSmsAllowAllHeaders")?.let { prefs[Keys.BANK_SMS_ALLOW_ALL_HEADERS] = it }
                optBool("requireIncomingKeywords")?.let { prefs[Keys.REQUIRE_INCOMING_KEYWORDS] = it }
                optBool("ignoreBalanceAndWallet")?.let { prefs[Keys.IGNORE_BALANCE_AND_WALLET] = it }
                optBool("ignoreOutgoingPayments")?.let { prefs[Keys.IGNORE_OUTGOING_PAYMENTS] = it }
                optInt("minimumAmountRupees")?.let {
                    prefs[Keys.MINIMUM_AMOUNT_RUPEES] = it.coerceIn(0, 100000)
                }
                optStr("customIgnoredKeywords")?.let { prefs[Keys.CUSTOM_IGNORED_KEYWORDS] = it.take(300) }

                settingsJson.optJSONArray("customApps")?.let { arr ->
                    prefs[Keys.CUSTOM_APPS_JSON] = encodeCustomApps(
                        decodeCustomApps(arr.toString()).take(MAX_CUSTOM_APPS),
                    )
                }
                settingsJson.optJSONArray("notificationFormatRules")?.let { arr ->
                    prefs[Keys.NOTIFICATION_FORMAT_RULES_JSON] = encodeFormatRules(
                        decodeFormatRules(arr.toString()).take(MAX_FORMAT_RULES),
                    )
                }
                settingsJson.optJSONArray("customBankSenders")?.let { arr ->
                    prefs[Keys.CUSTOM_BANK_SENDERS_JSON] = encodeCustomBankSenders(
                        decodeCustomBankSenders(arr.toString()).take(MAX_CUSTOM_BANK_SENDERS),
                    )
                }

                // Restore chime mode (fallback safely if custom audio wasn't included or present).
                val hasChimeFileAfterRestore =
                    restoredChimeAudio != null || !prefs[Keys.CUSTOM_CHIME_FILE_NAME].isNullOrBlank()
                val rawChimeMode = optStr("chimeMode")
                val playChimeFlag = optBool("playChimeBeforeSpeech")
                val resolvedChimeMode = when {
                    rawChimeMode != null -> {
                        val parsed = ChimeMode.fromCode(rawChimeMode)
                        if (parsed == ChimeMode.CUSTOM_AUDIO && !hasChimeFileAfterRestore) {
                            ChimeMode.DEFAULT_BEEP
                        } else {
                            parsed
                        }
                    }
                    playChimeFlag == false -> ChimeMode.OFF
                    playChimeFlag == true -> ChimeMode.DEFAULT_BEEP
                    else -> null
                }
                if (resolvedChimeMode != null) {
                    prefs[Keys.CHIME_MODE] = resolvedChimeMode.code
                    prefs[Keys.PLAY_CHIME] = resolvedChimeMode != ChimeMode.OFF
                }

                // Restore custom end message mode (fallback to TEXT if no end audio file exists).
                val hasEndAudioAfterRestore =
                    restoredEndAudio != null || !prefs[Keys.CUSTOM_END_AUDIO_FILE_NAME].isNullOrBlank()
                optStr("customEndMessageMode")?.let { rawEndMode ->
                    val parsed = CustomEndMessageMode.fromCode(rawEndMode)
                    val safeMode = if (
                        (parsed == CustomEndMessageMode.AUDIO || parsed == CustomEndMessageMode.BOTH) &&
                        !hasEndAudioAfterRestore
                    ) {
                        CustomEndMessageMode.TEXT
                    } else {
                        parsed
                    }
                    prefs[Keys.CUSTOM_END_MESSAGE_MODE] = safeMode.code
                }
            }

            if (restoredChimeAudio != null) {
                prefs[Keys.CUSTOM_CHIME_FILE_NAME] = restoredChimeAudio.fileName
                prefs[Keys.CUSTOM_CHIME_DISPLAY_NAME] = restoredChimeAudio.displayName.take(60)
                if (settingsJson == null) {
                    prefs[Keys.CHIME_MODE] = ChimeMode.CUSTOM_AUDIO.code
                    prefs[Keys.PLAY_CHIME] = true
                }
            }

            if (restoredEndAudio != null) {
                prefs[Keys.CUSTOM_END_AUDIO_FILE_NAME] = restoredEndAudio.fileName
                prefs[Keys.CUSTOM_END_AUDIO_DISPLAY_NAME] = restoredEndAudio.displayName.take(60)
            }
        }
        return true
    }

    private fun mapPreferences(prefs: Preferences): SoundboxSettings {
        val legacyPlayChime = prefs[Keys.PLAY_CHIME] ?: true
        val rawChimeMode = prefs[Keys.CHIME_MODE]
        val chimeMode = if (!rawChimeMode.isNullOrBlank()) {
            ChimeMode.fromCode(rawChimeMode)
        } else if (legacyPlayChime) {
            ChimeMode.DEFAULT_BEEP
        } else {
            ChimeMode.OFF
        }

        return SoundboxSettings(
            isServiceActive = prefs[Keys.SERVICE_ACTIVE] ?: true,
            voiceEnabled = prefs[Keys.VOICE_ENABLED] ?: true,
            language = SoundboxLanguage.fromCode(prefs[Keys.LANGUAGE]),
            speechSpeed = prefs[Keys.SPEECH_SPEED] ?: 0.95f,
            volume = prefs[Keys.VOLUME] ?: 1.0f,
            playChimeBeforeSpeech = chimeMode != ChimeMode.OFF,
            chimeMode = chimeMode,
            customChimeFileName = prefs[Keys.CUSTOM_CHIME_FILE_NAME]?.takeIf { it.isNotBlank() },
            customChimeDisplayName = prefs[Keys.CUSTOM_CHIME_DISPLAY_NAME]?.takeIf { it.isNotBlank() },
            announcePayerName = prefs[Keys.ANNOUNCE_PAYER_NAME] ?: false,
            customMessageEnabled = prefs[Keys.CUSTOM_MESSAGE_ENABLED] ?: false,
            customMessageText = prefs[Keys.CUSTOM_MESSAGE_TEXT] ?: "",
            customEndMessageMode = CustomEndMessageMode.fromCode(prefs[Keys.CUSTOM_END_MESSAGE_MODE]),
            customEndAudioFileName = prefs[Keys.CUSTOM_END_AUDIO_FILE_NAME]?.takeIf { it.isNotBlank() },
            customEndAudioDisplayName = prefs[Keys.CUSTOM_END_AUDIO_DISPLAY_NAME]?.takeIf { it.isNotBlank() },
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
            notificationFormatRules = decodeFormatRules(prefs[Keys.NOTIFICATION_FORMAT_RULES_JSON]),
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
                    val pkg = PaymentNotificationParser.normalizePackageName(obj.optString("packageName"))
                        ?: continue
                    val name = obj.optString("displayName").trim().take(40).ifEmpty { pkg }
                    val enabled = obj.optBoolean("enabled", true)
                    val isSms = obj.optBoolean("isSmsApp", false)
                    add(CustomAppEntry(pkg, name, enabled, isSms))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeFormatRules(entries: List<NotificationFormatRule>): String {
        val array = JSONArray()
        for (entry in entries) {
            val obj = JSONObject()
                .put("id", entry.id)
                .put("packageName", entry.packageName)
                .put("label", entry.label)
                .put("pattern", entry.pattern)
                .put("matchField", entry.matchField.code)
                .put("enabled", entry.enabled)
            array.put(obj)
        }
        return array.toString()
    }

    private fun decodeFormatRules(raw: String?): List<NotificationFormatRule> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val pkg = PaymentNotificationParser.normalizePackageName(obj.optString("packageName"))
                        ?: continue
                    val pattern = obj.optString("pattern").trim().take(240)
                    if (pattern.isEmpty() || !pattern.contains("{amount}", ignoreCase = true)) {
                        continue
                    }
                    val id = obj.optString("id").trim().ifEmpty { UUID.randomUUID().toString().take(8) }
                    val label = obj.optString("label").trim().take(40).ifEmpty { pkg }
                    val field = NotificationTemplateField.fromCode(obj.optString("matchField"))
                    val enabled = obj.optBoolean("enabled", true)
                    add(
                        NotificationFormatRule(
                            id = id,
                            packageName = pkg,
                            label = label,
                            pattern = pattern,
                            matchField = field,
                            enabled = enabled,
                        ),
                    )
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
                    val code = PaymentNotificationParser.normalizeBankSenderCode(obj.optString("senderCode"))
                        ?: continue
                    val name = obj.optString("displayName").trim().take(40).ifEmpty { code }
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
        private const val MAX_FORMAT_RULES = 50
        private const val MAX_CUSTOM_BANK_SENDERS = 100
    }
}
