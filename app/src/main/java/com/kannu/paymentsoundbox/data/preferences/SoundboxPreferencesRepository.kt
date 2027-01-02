package com.kannu.paymentsoundbox.data.preferences

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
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
import com.kannu.paymentsoundbox.domain.model.CustomEndMessageMode
import com.kannu.paymentsoundbox.domain.model.NotificationFormatTemplate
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.UUID

private val Context.soundboxDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "kannu_soundbox_preferences",
)

data class SavedCustomAudio(
    val fileName: String,
    val displayName: String,
)

object CustomAudioStorage {
    private const val DIR_NAME = "custom_audio"
    const val SLOT_CHIME = "chime_audio"
    const val SLOT_END_MESSAGE = "end_audio"
    const val MAX_AUDIO_BYTES = 2 * 1024 * 1024 // 2 MB per clip

    private val ALLOWED_EXTENSIONS = setOf("mp3", "wav", "ogg", "m4a", "aac", "flac", "opus")
    private val SAFE_FILENAME_REGEX = Regex("""^[A-Za-z0-9._-]+$""")

    private fun getAudioDir(context: Context): File {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun saveFromUri(
        context: Context,
        uri: Uri,
        slotPrefix: String,
    ): SavedCustomAudio {
        val appContext = context.applicationContext
        val displayName = queryDisplayName(appContext, uri)
            ?.take(80)
            ?.ifBlank { null }
            ?: "$slotPrefix.mp3"

        val ext = extractExtension(displayName, appContext.contentResolver.getType(uri))
        val inputStream = appContext.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Unable to open selected audio file.")

        val bytes = inputStream.use { stream ->
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var total = 0
            while (true) {
                val read = stream.read(chunk)
                if (read == -1) break
                total += read
                if (total > MAX_AUDIO_BYTES) {
                    throw IllegalArgumentException("Audio clip is too large (max 2 MB).")
                }
                out.write(chunk, 0, read)
            }
            out.toByteArray()
        }

        if (bytes.isEmpty()) {
            throw IllegalArgumentException("Selected audio file is empty.")
        }

        val savedFileName = writeSlotBytes(appContext, bytes, slotPrefix, ext)
        return SavedCustomAudio(fileName = savedFileName, displayName = displayName)
    }

    fun saveFromBytes(
        context: Context,
        bytes: ByteArray,
        preferredFileName: String?,
        slotPrefix: String,
    ): String {
        if (bytes.isEmpty() || bytes.size > MAX_AUDIO_BYTES) {
            throw IllegalArgumentException("Restored audio clip is invalid or exceeds 2 MB.")
        }
        val ext = extractExtension(preferredFileName.orEmpty(), null)
        return writeSlotBytes(context.applicationContext, bytes, slotPrefix, ext)
    }

    private fun writeSlotBytes(
        context: Context,
        bytes: ByteArray,
        slotPrefix: String,
        ext: String,
    ): String {
        val dir = getAudioDir(context)
        // Clear older files for this slot so storage stays minimal and MediaPlayer never plays stale cache.
        dir.listFiles { file -> file.name.startsWith("${slotPrefix}_") }?.forEach { file ->
            try {
                file.delete()
            } catch (_: Exception) {
            }
        }
        val fileName = "${slotPrefix}_${System.currentTimeMillis()}.$ext"
        val targetFile = File(dir, fileName)
        FileOutputStream(targetFile).use { fos ->
            fos.write(bytes)
            fos.flush()
        }
        return fileName
    }

    fun getFile(context: Context, fileName: String?): File? {
        if (fileName.isNullOrBlank()) return null
        if (!SAFE_FILENAME_REGEX.matches(fileName) || fileName.contains("..")) return null
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        val file = File(dir, fileName)
        return if (file.exists() && file.isFile && file.length() > 0L) file else null
    }

    fun readBytes(context: Context, fileName: String?): ByteArray? {
        val file = getFile(context, fileName) ?: return null
        if (file.length() > MAX_AUDIO_BYTES) return null
        return try {
            file.readBytes()
        } catch (_: Exception) {
            null
        }
    }

    fun deleteSlotFiles(context: Context, slotPrefix: String) {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) return
        dir.listFiles { file -> file.name.startsWith("${slotPrefix}_") }?.forEach { file ->
            try {
                file.delete()
            } catch (_: Exception) {
            }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else {
                        null
                    }
                }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractExtension(fileName: String, mimeType: String?): String {
        val fromName = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (fromName in ALLOWED_EXTENSIONS) return fromName
        return when (mimeType?.lowercase(Locale.ROOT)) {
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/mp4", "audio/x-m4a", "audio/m4a" -> "m4a"
            "audio/aac" -> "aac"
            "audio/flac" -> "flac"
            "audio/opus" -> "opus"
            else -> "audio"
        }
    }
}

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
        val USE_CUSTOM_CHIME_AUDIO = booleanPreferencesKey("use_custom_chime_audio")
        val CUSTOM_CHIME_AUDIO_PATH = stringPreferencesKey("custom_chime_audio_path")
        val CUSTOM_CHIME_AUDIO_NAME = stringPreferencesKey("custom_chime_audio_name")
        val ANNOUNCE_PAYER_NAME = booleanPreferencesKey("announce_payer_name")
        val CUSTOM_MESSAGE_ENABLED = booleanPreferencesKey("custom_message_enabled")
        val CUSTOM_MESSAGE_MODE = stringPreferencesKey("custom_message_mode")
        val CUSTOM_MESSAGE_TEXT = stringPreferencesKey("custom_message_text")
        val CUSTOM_END_AUDIO_PATH = stringPreferencesKey("custom_end_audio_path")
        val CUSTOM_END_AUDIO_NAME = stringPreferencesKey("custom_end_audio_name")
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
        // Custom apps & format templates (JSON stored in Preferences DataStore)
        val CUSTOM_APPS_JSON = stringPreferencesKey("custom_apps_json")
        val FORMAT_TEMPLATES_JSON = stringPreferencesKey("format_templates_json")
        val TEMPLATE_ONLY_PACKAGES_JSON = stringPreferencesKey("template_only_packages_json")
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

    suspend fun setUseCustomChimeAudio(useCustom: Boolean) {
        context.soundboxDataStore.edit { it[Keys.USE_CUSTOM_CHIME_AUDIO] = useCustom }
    }

    suspend fun saveCustomChimeAudioMeta(fileName: String, displayName: String) {
        context.soundboxDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_CHIME_AUDIO_PATH] = fileName
            prefs[Keys.CUSTOM_CHIME_AUDIO_NAME] = displayName.take(80)
            prefs[Keys.USE_CUSTOM_CHIME_AUDIO] = true
            prefs[Keys.PLAY_CHIME] = true
        }
    }

    suspend fun clearCustomChimeAudioMeta() {
        context.soundboxDataStore.edit { prefs ->
            prefs[Keys.USE_CUSTOM_CHIME_AUDIO] = false
            prefs[Keys.CUSTOM_CHIME_AUDIO_PATH] = ""
            prefs[Keys.CUSTOM_CHIME_AUDIO_NAME] = ""
        }
    }

    suspend fun setAnnouncePayerName(enabled: Boolean) {
        context.soundboxDataStore.edit { it[Keys.ANNOUNCE_PAYER_NAME] = enabled }
    }

    suspend fun setCustomMessageEnabled(enabled: Boolean) {
        context.soundboxDataStore.edit { it[Keys.CUSTOM_MESSAGE_ENABLED] = enabled }
    }

    suspend fun setCustomMessageMode(mode: CustomEndMessageMode) {
        context.soundboxDataStore.edit { it[Keys.CUSTOM_MESSAGE_MODE] = mode.storageKey }
    }

    suspend fun setCustomMessageText(message: String) {
        context.soundboxDataStore.edit { it[Keys.CUSTOM_MESSAGE_TEXT] = message.take(150) }
    }

    suspend fun saveCustomEndAudioMeta(fileName: String, displayName: String) {
        context.soundboxDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_END_AUDIO_PATH] = fileName
            prefs[Keys.CUSTOM_END_AUDIO_NAME] = displayName.take(80)
            prefs[Keys.CUSTOM_MESSAGE_MODE] = CustomEndMessageMode.AUDIO.storageKey
            prefs[Keys.CUSTOM_MESSAGE_ENABLED] = true
        }
    }

    suspend fun clearCustomEndAudioMeta() {
        context.soundboxDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_MESSAGE_MODE] = CustomEndMessageMode.TTS.storageKey
            prefs[Keys.CUSTOM_END_AUDIO_PATH] = ""
            prefs[Keys.CUSTOM_END_AUDIO_NAME] = ""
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
            val current = decodeCustomApps(prefs[Keys.CUSTOM_APPS_JSON])
            val updated = current.filterNot { it.packageName == packageName }
            prefs[Keys.CUSTOM_APPS_JSON] = encodeCustomApps(updated)
        }
    }

    suspend fun addOrUpdateFormatTemplate(
        packageName: String,
        label: String,
        titlePattern: String,
        bodyPattern: String,
        id: String? = null,
    ): Boolean {
        val cleanPkg = packageName.trim()
        val cleanBody = bodyPattern.trim().take(240)
        if (cleanPkg.isEmpty() || cleanBody.isEmpty()) return false

        context.soundboxDataStore.edit { prefs ->
            val current = decodeFormatTemplates(prefs[Keys.FORMAT_TEMPLATES_JSON]).toMutableList()
            val targetId = id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val entry = NotificationFormatTemplate(
                id = targetId,
                packageName = cleanPkg,
                label = label.trim().take(40),
                titlePattern = titlePattern.trim().take(120),
                bodyPattern = cleanBody,
                enabled = true,
            )
            val existingIdx = current.indexOfFirst { it.id == targetId }
            if (existingIdx >= 0) {
                current[existingIdx] = entry
            } else {
                if (current.size >= MAX_FORMAT_TEMPLATES) return@edit
                current.add(0, entry)
            }
            prefs[Keys.FORMAT_TEMPLATES_JSON] = encodeFormatTemplates(current)
        }
        return true
    }

    suspend fun setFormatTemplateEnabled(id: String, enabled: Boolean) {
        context.soundboxDataStore.edit { prefs ->
            val updated = decodeFormatTemplates(prefs[Keys.FORMAT_TEMPLATES_JSON]).map { entry ->
                if (entry.id == id) entry.copy(enabled = enabled) else entry
            }
            prefs[Keys.FORMAT_TEMPLATES_JSON] = encodeFormatTemplates(updated)
        }
    }

    suspend fun removeFormatTemplate(id: String) {
        context.soundboxDataStore.edit { prefs ->
            val updated = decodeFormatTemplates(prefs[Keys.FORMAT_TEMPLATES_JSON])
                .filterNot { it.id == id }
            prefs[Keys.FORMAT_TEMPLATES_JSON] = encodeFormatTemplates(updated)
        }
    }

    suspend fun setTemplateOnlyForPackage(packageName: String, strictOnly: Boolean) {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isEmpty()) return
        context.soundboxDataStore.edit { prefs ->
            val current = decodeStringSet(prefs[Keys.TEMPLATE_ONLY_PACKAGES_JSON]).toMutableSet()
            if (strictOnly) {
                current.add(cleanPkg)
            } else {
                current.remove(cleanPkg)
            }
            prefs[Keys.TEMPLATE_ONLY_PACKAGES_JSON] = encodeStringSet(current)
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

    fun exportSettingsAsJson(settings: SoundboxSettings): JSONObject {
        return JSONObject()
            .put("isServiceActive", settings.isServiceActive)
            .put("voiceEnabled", settings.voiceEnabled)
            .put("language", settings.language.code)
            .put("speechSpeed", settings.speechSpeed.toDouble())
            .put("volume", settings.volume.toDouble())
            .put("playChimeBeforeSpeech", settings.playChimeBeforeSpeech)
            .put("useCustomChimeAudio", settings.useCustomChimeAudio)
            .put("customChimeAudioName", settings.customChimeAudioName)
            .put("announcePayerName", settings.announcePayerName)
            .put("customMessageEnabled", settings.customMessageEnabled)
            .put("customMessageMode", settings.customMessageMode.storageKey)
            .put("customMessageText", settings.customMessageText)
            .put("customEndAudioName", settings.customEndAudioName)
            .put("duplicateFilterEnabled", settings.duplicateFilterEnabled)
            .put("duplicateWindowSeconds", settings.duplicateWindowSeconds)
            .put("detectPhonePeConsumer", settings.detectPhonePeConsumer)
            .put("detectPhonePeBusiness", settings.detectPhonePeBusiness)
            .put("detectGPay", settings.detectGPay)
            .put("detectGPayBusiness", settings.detectGPayBusiness)
            .put("detectPaytm", settings.detectPaytm)
            .put("detectPaytmBusiness", settings.detectPaytmBusiness)
            .put("detectFamApp", settings.detectFamApp)
            .put("detectBharatPeBusiness", settings.detectBharatPeBusiness)
            .put("detectBharatPe", settings.detectBharatPe)
            .put("detectBhim", settings.detectBhim)
            .put("detectAmazonPay", settings.detectAmazonPay)
            .put("customApps", JSONArray(encodeCustomApps(settings.customApps)))
            .put("formatTemplates", JSONArray(encodeFormatTemplates(settings.formatTemplates)))
            .put("templateOnlyPackages", JSONArray(encodeStringSet(settings.templateOnlyPackages)))
            .put("detectBankSms", settings.detectBankSms)
            .put("detectGoogleMessages", settings.detectGoogleMessages)
            .put("detectSystemMessages", settings.detectSystemMessages)
            .put("detectSamsungMessages", settings.detectSamsungMessages)
            .put("bankSmsAllowAllHeaders", settings.bankSmsAllowAllHeaders)
            .put("customBankSenders", JSONArray(encodeCustomBankSenders(settings.customBankSenders)))
            .put("requireIncomingKeywords", settings.requireIncomingKeywords)
            .put("ignoreBalanceAndWallet", settings.ignoreBalanceAndWallet)
            .put("ignoreOutgoingPayments", settings.ignoreOutgoingPayments)
            .put("minimumAmountRupees", settings.minimumAmountRupees)
            .put("customIgnoredKeywords", settings.customIgnoredKeywords)
    }

    suspend fun restoreSettingsFromJson(
        obj: JSONObject,
        restoredChimeFileName: String?,
        restoredChimeDisplayName: String?,
        restoredEndFileName: String?,
        restoredEndDisplayName: String?,
    ): SoundboxSettings {
        val current = getCurrentSettings()
        val hasChimeAudio = !restoredChimeFileName.isNullOrBlank()
        val hasEndAudio = !restoredEndFileName.isNullOrBlank()
        val requestedEndMode = CustomEndMessageMode.fromKey(
            obj.optString("customMessageMode", current.customMessageMode.storageKey),
        )
        val safeEndMode = if (requestedEndMode == CustomEndMessageMode.AUDIO && !hasEndAudio) {
            CustomEndMessageMode.TTS
        } else {
            requestedEndMode
        }

        val restored = SoundboxSettings(
            isServiceActive = obj.optBoolean("isServiceActive", current.isServiceActive),
            voiceEnabled = obj.optBoolean("voiceEnabled", current.voiceEnabled),
            language = SoundboxLanguage.fromCode(obj.optString("language", current.language.code)),
            speechSpeed = obj.optDouble("speechSpeed", current.speechSpeed.toDouble()).toFloat().coerceIn(0.5f, 1.6f),
            volume = obj.optDouble("volume", current.volume.toDouble()).toFloat().coerceIn(0.1f, 1.0f),
            playChimeBeforeSpeech = obj.optBoolean("playChimeBeforeSpeech", current.playChimeBeforeSpeech),
            useCustomChimeAudio = obj.optBoolean("useCustomChimeAudio", false) && hasChimeAudio,
            customChimeAudioPath = restoredChimeFileName.orEmpty(),
            customChimeAudioName = restoredChimeDisplayName.orEmpty().take(80),
            announcePayerName = obj.optBoolean("announcePayerName", current.announcePayerName),
            customMessageEnabled = obj.optBoolean("customMessageEnabled", current.customMessageEnabled),
            customMessageMode = safeEndMode,
            customMessageText = obj.optString("customMessageText", current.customMessageText).take(150),
            customEndAudioPath = restoredEndFileName.orEmpty(),
            customEndAudioName = restoredEndDisplayName.orEmpty().take(80),
            duplicateFilterEnabled = obj.optBoolean("duplicateFilterEnabled", current.duplicateFilterEnabled),
            duplicateWindowSeconds = obj.optInt("duplicateWindowSeconds", current.duplicateWindowSeconds).coerceIn(5, 120),
            detectPhonePeConsumer = obj.optBoolean("detectPhonePeConsumer", current.detectPhonePeConsumer),
            detectPhonePeBusiness = obj.optBoolean("detectPhonePeBusiness", current.detectPhonePeBusiness),
            detectGPay = obj.optBoolean("detectGPay", current.detectGPay),
            detectGPayBusiness = obj.optBoolean("detectGPayBusiness", current.detectGPayBusiness),
            detectPaytm = obj.optBoolean("detectPaytm", current.detectPaytm),
            detectPaytmBusiness = obj.optBoolean("detectPaytmBusiness", current.detectPaytmBusiness),
            detectFamApp = obj.optBoolean("detectFamApp", current.detectFamApp),
            detectBharatPeBusiness = obj.optBoolean("detectBharatPeBusiness", current.detectBharatPeBusiness),
            detectBharatPe = obj.optBoolean("detectBharatPe", current.detectBharatPe),
            detectBhim = obj.optBoolean("detectBhim", current.detectBhim),
            detectAmazonPay = obj.optBoolean("detectAmazonPay", current.detectAmazonPay),
            customApps = decodeCustomApps(obj.optJSONArray("customApps")?.toString()),
            formatTemplates = decodeFormatTemplates(obj.optJSONArray("formatTemplates")?.toString()),
            templateOnlyPackages = decodeStringSet(obj.optJSONArray("templateOnlyPackages")?.toString()),
            detectBankSms = obj.optBoolean("detectBankSms", current.detectBankSms),
            detectGoogleMessages = obj.optBoolean("detectGoogleMessages", current.detectGoogleMessages),
            detectSystemMessages = obj.optBoolean("detectSystemMessages", current.detectSystemMessages),
            detectSamsungMessages = obj.optBoolean("detectSamsungMessages", current.detectSamsungMessages),
            bankSmsAllowAllHeaders = obj.optBoolean("bankSmsAllowAllHeaders", current.bankSmsAllowAllHeaders),
            customBankSenders = decodeCustomBankSenders(obj.optJSONArray("customBankSenders")?.toString()),
            requireIncomingKeywords = obj.optBoolean("requireIncomingKeywords", current.requireIncomingKeywords),
            ignoreBalanceAndWallet = obj.optBoolean("ignoreBalanceAndWallet", current.ignoreBalanceAndWallet),
            ignoreOutgoingPayments = obj.optBoolean("ignoreOutgoingPayments", current.ignoreOutgoingPayments),
            minimumAmountRupees = obj.optInt("minimumAmountRupees", current.minimumAmountRupees).coerceIn(0, 100000),
            customIgnoredKeywords = obj.optString("customIgnoredKeywords", current.customIgnoredKeywords).take(300),
        )

        context.soundboxDataStore.edit { prefs ->
            writeSettings(prefs, restored)
        }
        return restored
    }

    private fun writeSettings(prefs: MutablePreferences, settings: SoundboxSettings) {
        prefs[Keys.SERVICE_ACTIVE] = settings.isServiceActive
        prefs[Keys.VOICE_ENABLED] = settings.voiceEnabled
        prefs[Keys.LANGUAGE] = settings.language.code
        prefs[Keys.SPEECH_SPEED] = settings.speechSpeed
        prefs[Keys.VOLUME] = settings.volume
        prefs[Keys.PLAY_CHIME] = settings.playChimeBeforeSpeech
        prefs[Keys.USE_CUSTOM_CHIME_AUDIO] = settings.useCustomChimeAudio
        prefs[Keys.CUSTOM_CHIME_AUDIO_PATH] = settings.customChimeAudioPath
        prefs[Keys.CUSTOM_CHIME_AUDIO_NAME] = settings.customChimeAudioName
        prefs[Keys.ANNOUNCE_PAYER_NAME] = settings.announcePayerName
        prefs[Keys.CUSTOM_MESSAGE_ENABLED] = settings.customMessageEnabled
        prefs[Keys.CUSTOM_MESSAGE_MODE] = settings.customMessageMode.storageKey
        prefs[Keys.CUSTOM_MESSAGE_TEXT] = settings.customMessageText
        prefs[Keys.CUSTOM_END_AUDIO_PATH] = settings.customEndAudioPath
        prefs[Keys.CUSTOM_END_AUDIO_NAME] = settings.customEndAudioName
        prefs[Keys.DUPLICATE_FILTER_ENABLED] = settings.duplicateFilterEnabled
        prefs[Keys.DUPLICATE_WINDOW_SECONDS] = settings.duplicateWindowSeconds
        prefs[Keys.DETECT_PHONEPE_CONSUMER] = settings.detectPhonePeConsumer
        prefs[Keys.DETECT_PHONEPE_BUSINESS] = settings.detectPhonePeBusiness
        prefs[Keys.DETECT_GPAY] = settings.detectGPay
        prefs[Keys.DETECT_GPAY_BUSINESS] = settings.detectGPayBusiness
        prefs[Keys.DETECT_PAYTM] = settings.detectPaytm
        prefs[Keys.DETECT_PAYTM_BUSINESS] = settings.detectPaytmBusiness
        prefs[Keys.DETECT_FAMAPP] = settings.detectFamApp
        prefs[Keys.DETECT_BHARATPE_BUSINESS] = settings.detectBharatPeBusiness
        prefs[Keys.DETECT_BHARATPE] = settings.detectBharatPe
        prefs[Keys.DETECT_BHIM] = settings.detectBhim
        prefs[Keys.DETECT_AMAZON_PAY] = settings.detectAmazonPay
        prefs[Keys.CUSTOM_APPS_JSON] = encodeCustomApps(settings.customApps)
        prefs[Keys.FORMAT_TEMPLATES_JSON] = encodeFormatTemplates(settings.formatTemplates)
        prefs[Keys.TEMPLATE_ONLY_PACKAGES_JSON] = encodeStringSet(settings.templateOnlyPackages)
        prefs[Keys.DETECT_BANK_SMS] = settings.detectBankSms
        prefs[Keys.DETECT_GOOGLE_MESSAGES] = settings.detectGoogleMessages
        prefs[Keys.DETECT_SYSTEM_MESSAGES] = settings.detectSystemMessages
        prefs[Keys.DETECT_SAMSUNG_MESSAGES] = settings.detectSamsungMessages
        prefs[Keys.BANK_SMS_ALLOW_ALL_HEADERS] = settings.bankSmsAllowAllHeaders
        prefs[Keys.CUSTOM_BANK_SENDERS_JSON] = encodeCustomBankSenders(settings.customBankSenders)
        prefs[Keys.REQUIRE_INCOMING_KEYWORDS] = settings.requireIncomingKeywords
        prefs[Keys.IGNORE_BALANCE_AND_WALLET] = settings.ignoreBalanceAndWallet
        prefs[Keys.IGNORE_OUTGOING_PAYMENTS] = settings.ignoreOutgoingPayments
        prefs[Keys.MINIMUM_AMOUNT_RUPEES] = settings.minimumAmountRupees
        prefs[Keys.CUSTOM_IGNORED_KEYWORDS] = settings.customIgnoredKeywords
    }

    private fun mapPreferences(prefs: Preferences): SoundboxSettings {
        return SoundboxSettings(
            isServiceActive = prefs[Keys.SERVICE_ACTIVE] ?: true,
            voiceEnabled = prefs[Keys.VOICE_ENABLED] ?: true,
            language = SoundboxLanguage.fromCode(prefs[Keys.LANGUAGE]),
            speechSpeed = prefs[Keys.SPEECH_SPEED] ?: 0.95f,
            volume = prefs[Keys.VOLUME] ?: 1.0f,
            playChimeBeforeSpeech = prefs[Keys.PLAY_CHIME] ?: true,
            useCustomChimeAudio = prefs[Keys.USE_CUSTOM_CHIME_AUDIO] ?: false,
            customChimeAudioPath = prefs[Keys.CUSTOM_CHIME_AUDIO_PATH] ?: "",
            customChimeAudioName = prefs[Keys.CUSTOM_CHIME_AUDIO_NAME] ?: "",
            announcePayerName = prefs[Keys.ANNOUNCE_PAYER_NAME] ?: false,
            customMessageEnabled = prefs[Keys.CUSTOM_MESSAGE_ENABLED] ?: false,
            customMessageMode = CustomEndMessageMode.fromKey(prefs[Keys.CUSTOM_MESSAGE_MODE]),
            customMessageText = prefs[Keys.CUSTOM_MESSAGE_TEXT] ?: "",
            customEndAudioPath = prefs[Keys.CUSTOM_END_AUDIO_PATH] ?: "",
            customEndAudioName = prefs[Keys.CUSTOM_END_AUDIO_NAME] ?: "",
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
            formatTemplates = decodeFormatTemplates(prefs[Keys.FORMAT_TEMPLATES_JSON]),
            templateOnlyPackages = decodeStringSet(prefs[Keys.TEMPLATE_ONLY_PACKAGES_JSON]),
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
            array.put(
                JSONObject()
                    .put("packageName", entry.packageName)
                    .put("displayName", entry.displayName)
                    .put("enabled", entry.enabled)
                    .put("isSmsApp", entry.isSmsApp),
            )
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

    private fun encodeFormatTemplates(entries: List<NotificationFormatTemplate>): String {
        val array = JSONArray()
        for (entry in entries) {
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("packageName", entry.packageName)
                    .put("label", entry.label)
                    .put("titlePattern", entry.titlePattern)
                    .put("bodyPattern", entry.bodyPattern)
                    .put("enabled", entry.enabled),
            )
        }
        return array.toString()
    }

    private fun decodeFormatTemplates(raw: String?): List<NotificationFormatTemplate> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val pkg = obj.optString("packageName").trim()
                    val body = obj.optString("bodyPattern").trim()
                    if (pkg.isEmpty() || body.isEmpty()) continue
                    val id = obj.optString("id").trim().ifEmpty { UUID.randomUUID().toString() }
                    add(
                        NotificationFormatTemplate(
                            id = id,
                            packageName = pkg,
                            label = obj.optString("label").trim(),
                            titlePattern = obj.optString("titlePattern").trim(),
                            bodyPattern = body,
                            enabled = obj.optBoolean("enabled", true),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeStringSet(values: Set<String>): String {
        val array = JSONArray()
        values.sorted().forEach { array.put(it) }
        return array.toString()
    }

    private fun decodeStringSet(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        return try {
            val array = JSONArray(raw)
            buildSet {
                for (i in 0 until array.length()) {
                    val value = array.optString(i).trim()
                    if (value.isNotEmpty()) add(value)
                }
            }
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun encodeCustomBankSenders(entries: List<CustomBankSenderEntry>): String {
        val array = JSONArray()
        for (entry in entries) {
            array.put(
                JSONObject()
                    .put("senderCode", entry.senderCode)
                    .put("displayName", entry.displayName)
                    .put("enabled", entry.enabled),
            )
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
                    val code = obj.optString("senderCode").trim().uppercase(Locale.ROOT)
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
        private const val MAX_FORMAT_TEMPLATES = 100
        private const val MAX_CUSTOM_BANK_SENDERS = 100
    }
}
