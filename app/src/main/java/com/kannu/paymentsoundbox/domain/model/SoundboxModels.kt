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

enum class CustomEndMessageMode(val storageKey: String) {
    TTS("tts"),
    AUDIO("audio"),
    ;

    companion object {
        fun fromKey(key: String?): CustomEndMessageMode {
            return entries.firstOrNull { it.storageKey == key } ?: TTS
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

data class NotificationFormatTemplate(
    val id: String,
    val packageName: String,
    val label: String = "",
    val titlePattern: String = "",
    val bodyPattern: String,
    val enabled: Boolean = true,
)

data class CapturedNotificationSample(
    val packageName: String,
    val title: String,
    val text: String,
    val timestamp: Long,
)

data class SoundboxSettings(
    val isServiceActive: Boolean = true,
    val voiceEnabled: Boolean = true,
    val language: SoundboxLanguage = SoundboxLanguage.HINDI,
    val speechSpeed: Float = 0.95f,
    val volume: Float = 1.0f,
    val playChimeBeforeSpeech: Boolean = true,
    val useCustomChimeAudio: Boolean = false,
    val customChimeAudioPath: String = "",
    val customChimeAudioName: String = "",
    val announcePayerName: Boolean = false,
    val customMessageEnabled: Boolean = false,
    val customMessageMode: CustomEndMessageMode = CustomEndMessageMode.TTS,
    val customMessageText: String = "",
    val customEndAudioPath: String = "",
    val customEndAudioName: String = "",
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
    // Per-app notification format templates & strict-only package set
    val formatTemplates: List<NotificationFormatTemplate> = emptyList(),
    val templateOnlyPackages: Set<String> = emptySet(),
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
    NO_AMOUNT_FOUND,
    BELOW_MINIMUM_AMOUNT,
    DUPLICATE,
}

enum class ListenerConnectionState {
    ACCESS_NOT_GRANTED,
    CONNECTING,
    CONNECTED,
}
