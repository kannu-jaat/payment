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

data class SoundboxSettings(
    val isServiceActive: Boolean = true,
    val voiceEnabled: Boolean = true,
    val language: SoundboxLanguage = SoundboxLanguage.HINDI,
    val speechSpeed: Float = 0.95f,
    val volume: Float = 1.0f,
    val playChimeBeforeSpeech: Boolean = true,
    val announcePayerName: Boolean = false,
    val customMessageEnabled: Boolean = false,
    val customMessageText: String = "",
    val duplicateFilterEnabled: Boolean = true,
    val duplicateWindowSeconds: Int = 15,
    val detectPhonePeConsumer: Boolean = true,
    val detectPhonePeBusiness: Boolean = false,
    val requireIncomingKeywords: Boolean = true,
    val ignoreBalanceAndWallet: Boolean = true,
    val ignoreOutgoingPayments: Boolean = true,
    val minimumAmountRupees: Int = 1,
    val customIgnoredKeywords: String = "",
)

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
