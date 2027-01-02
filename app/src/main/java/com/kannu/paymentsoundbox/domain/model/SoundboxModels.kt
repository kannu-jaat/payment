package com.kannu.paymentsoundbox.domain.model

enum class SoundboxLanguage(
    val code: String,
    val displayLabel: String,
    val shortLabel: String,
) {
    HINDI(code = "hi-IN", displayLabel = "हिंदी (Hindi)", shortLabel = "हिंदी"),
    ENGLISH(code = "en-IN", displayLabel = "English (India)", shortLabel = "English"),
    ;

    companion object {
        fun fromCode(code: String?): SoundboxLanguage {
            return entries.firstOrNull { it.code == code } ?: HINDI
        }
    }
}

enum class UpiAppOption(
    val packageName: String,
    val displayName: String,
) {
    PHONEPE(packageName = "com.phonepe.app", displayName = "PhonePe"),
    PHONEPE_BUSINESS(packageName = "com.phonepe.app.business", displayName = "PhonePe Business"),
    GPAY(packageName = "com.google.android.apps.nbu.paisa.user", displayName = "Google Pay (GPay)"),
    GPAY_BUSINESS(packageName = "com.google.android.apps.nbu.paisa.merchant", displayName = "GPay Business"),
    PAYTM(packageName = "net.one97.paytm", displayName = "Paytm"),
    PAYTM_BUSINESS(packageName = "com.paytm.business", displayName = "Paytm Business"),
    FAMAPP(packageName = "com.fampay.in", displayName = "FamApp (FamPay)"),
    BHARATPE_BUSINESS(packageName = "com.bharatpe.app", displayName = "BharatPe Business"),
    BHARATPE(packageName = "com.postpe.app", displayName = "BharatPe"),
    BHIM(packageName = "in.org.npci.upiapp", displayName = "BHIM"),
    AMAZON_PAY(packageName = "in.amazon.mShop.android.shopping", displayName = "Amazon Pay"),
    ;

    companion object {
        fun fromPackage(packageName: String): UpiAppOption? {
            return entries.firstOrNull { it.packageName == packageName }
        }
    }
}

enum class SmsAppOption(
    val packageName: String,
    val displayName: String,
) {
    GOOGLE_MESSAGES(packageName = "com.google.android.apps.messaging", displayName = "Google Messages"),
    SYSTEM_MESSAGES(packageName = "com.android.mms", displayName = "Vivo / Default Messages"),
    SAMSUNG_MESSAGES(packageName = "com.samsung.android.messaging", displayName = "Samsung Messages"),
    ;

    companion object {
        fun fromPackage(packageName: String): SmsAppOption? {
            return entries.firstOrNull { it.packageName == packageName }
        }
    }
}

enum class ChimeMode(
    val code: String,
    val displayLabel: String,
) {
    DEFAULT_BEEP(code = "default_beep", displayLabel = "Default Beep"),
    CUSTOM_AUDIO(code = "custom_audio", displayLabel = "Custom Audio"),
    OFF(code = "off", displayLabel = "Off"),
    ;

    companion object {
        fun fromCode(code: String?): ChimeMode {
            return entries.firstOrNull { it.code == code } ?: DEFAULT_BEEP
        }
    }
}

enum class CustomEndMessageMode(
    val code: String,
    val displayLabel: String,
) {
    TEXT(code = "text", displayLabel = "Text (TTS)"),
    AUDIO(code = "audio", displayLabel = "Audio"),
    BOTH(code = "both", displayLabel = "Both"),
    ;

    companion object {
        fun fromCode(code: String?): CustomEndMessageMode {
            return entries.firstOrNull { it.code == code } ?: TEXT
        }
    }
}

enum class NotificationTemplateField(
    val code: String,
    val displayLabel: String,
) {
    COMBINED(code = "combined", displayLabel = "Title + Text"),
    TEXT(code = "text", displayLabel = "Text Only"),
    TITLE(code = "title", displayLabel = "Title Only"),
    ;

    companion object {
        fun fromCode(code: String?): NotificationTemplateField {
            return entries.firstOrNull { it.code == code } ?: COMBINED
        }
    }
}

data class CustomAppEntry(
    val packageName: String,
    val displayName: String,
    val enabled: Boolean = true,
    val isSmsApp: Boolean = false,
)

data class CustomBankSenderEntry(
    val senderCode: String,
    val displayName: String,
    val enabled: Boolean = true,
)

data class NotificationFormatRule(
    val id: String,
    val packageName: String,
    val label: String,
    val pattern: String,
    val matchField: NotificationTemplateField = NotificationTemplateField.COMBINED,
    val enabled: Boolean = true,
)

data class CapturedNotificationSample(
    val packageName: String,
    val title: String,
    val text: String,
    val capturedAtMillis: Long,
)

data class SoundboxSettings(
    val isServiceActive: Boolean = true,
    val voiceEnabled: Boolean = true,
    val language: SoundboxLanguage = SoundboxLanguage.HINDI,
    val speechSpeed: Float = 0.95f,
    val volume: Float = 1.0f,
    // Kept synced with chimeMode for backward compatibility
    val playChimeBeforeSpeech: Boolean = true,
    val chimeMode: ChimeMode = ChimeMode.DEFAULT_BEEP,
    val customChimeFileName: String? = null,
    val customChimeDisplayName: String? = null,
    val announcePayerName: Boolean = false,
    val customMessageEnabled: Boolean = false,
    val customMessageText: String = "",
    val customEndMessageMode: CustomEndMessageMode = CustomEndMessageMode.TEXT,
    val customEndAudioFileName: String? = null,
    val customEndAudioDisplayName: String? = null,
    val duplicateFilterEnabled: Boolean = true,
    val duplicateWindowSeconds: Int = 15,
    // Existing PhonePe flags kept intact for compatibility
    val detectPhonePeConsumer: Boolean = true,
    val detectPhonePeBusiness: Boolean = false,
    // Built-in Multi-UPI flags
    val detectGPay: Boolean = false,
    val detectGPayBusiness: Boolean = false,
    val detectPaytm: Boolean = false,
    val detectPaytmBusiness: Boolean = false,
    val detectFamApp: Boolean = false,
    val detectBharatPeBusiness: Boolean = false,
    val detectBharatPe: Boolean = false,
    val detectBhim: Boolean = false,
    val detectAmazonPay: Boolean = false,
    // Manually added payment or SMS apps
    val customApps: List<CustomAppEntry> = emptyList(),
    // Per-app exact notification text templates ({amount}, {payer}, *)
    val notificationFormatRules: List<NotificationFormatRule> = emptyList(),
    // Bank SMS via SMS app notifications (no SMS runtime permission required)
    val detectBankSms: Boolean = false,
    val detectGoogleMessages: Boolean = true,
    val detectSystemMessages: Boolean = true,
    val detectSamsungMessages: Boolean = true,
    val bankSmsAllowAllHeaders: Boolean = true,
    val customBankSenders: List<CustomBankSenderEntry> = emptyList(),
    // Content filters
    val requireIncomingKeywords: Boolean = true,
    val ignoreBalanceAndWallet: Boolean = true,
    val ignoreOutgoingPayments: Boolean = true,
    val minimumAmountRupees: Int = 1,
    val customIgnoredKeywords: String = "",
) {
    fun isUpiAppEnabled(option: UpiAppOption): Boolean {
        return when (option) {
            UpiAppOption.PHONEPE -> detectPhonePeConsumer
            UpiAppOption.PHONEPE_BUSINESS -> detectPhonePeBusiness
            UpiAppOption.GPAY -> detectGPay
            UpiAppOption.GPAY_BUSINESS -> detectGPayBusiness
            UpiAppOption.PAYTM -> detectPaytm
            UpiAppOption.PAYTM_BUSINESS -> detectPaytmBusiness
            UpiAppOption.FAMAPP -> detectFamApp
            UpiAppOption.BHARATPE_BUSINESS -> detectBharatPeBusiness
            UpiAppOption.BHARATPE -> detectBharatPe
            UpiAppOption.BHIM -> detectBhim
            UpiAppOption.AMAZON_PAY -> detectAmazonPay
        }
    }

    fun isSmsAppEnabled(option: SmsAppOption): Boolean {
        return when (option) {
            SmsAppOption.GOOGLE_MESSAGES -> detectGoogleMessages
            SmsAppOption.SYSTEM_MESSAGES -> detectSystemMessages
            SmsAppOption.SAMSUNG_MESSAGES -> detectSamsungMessages
        }
    }

    fun enabledFormatRulesFor(packageName: String): List<NotificationFormatRule> {
        return notificationFormatRules.filter { it.enabled && it.packageName == packageName }
    }
}

data class PaymentRecord(
    val id: Long,
    val amountPaise: Long,
    val timestamp: Long,
    val payerName: String? = null,
)

data class DashboardStats(
    val todayTotalPaise: Long = 0L,
    val todayCount: Int = 0,
    val totalStoredCount: Int = 0,
    val lastPayment: PaymentRecord? = null,
)

sealed interface TtsVoiceStatus {
    data object Initializing : TtsVoiceStatus
    data class Ready(
        val language: SoundboxLanguage,
        val isOfflineVoice: Boolean,
        val usedFallbackEnglish: Boolean = false,
    ) : TtsVoiceStatus
    data class HindiVoiceMissing(
        val englishFallbackAvailable: Boolean,
    ) : TtsVoiceStatus
    data class Unavailable(val reason: String) : TtsVoiceStatus
}

data class ParsedPayment(
    val amountPaise: Long,
    val sourcePackage: String,
    val payerName: String? = null,
)

sealed interface NotificationParseResult {
    data class Accepted(val payment: ParsedPayment) : NotificationParseResult
    data class Ignored(val reason: IgnoreReason) : NotificationParseResult
}

enum class IgnoreReason {
    PACKAGE_NOT_ALLOWED,
    EMPTY_CONTENT,
    IGNORED_WALLET_OR_BALANCE,
    OUTGOING_PAYMENT,
    CUSTOM_KEYWORD,
    MISSING_INCOMING_KEYWORD,
    TEMPLATE_NOT_MATCHED,
    NO_AMOUNT_FOUND,
    BELOW_MINIMUM_AMOUNT,
    DUPLICATE,
}

enum class ListenerConnectionState {
    ACCESS_NOT_GRANTED,
    CONNECTING,
    CONNECTED,
}
