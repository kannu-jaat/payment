package com.kannu.paymentsoundbox.domain.parser

import com.kannu.paymentsoundbox.domain.model.IgnoreReason
import com.kannu.paymentsoundbox.domain.model.NotificationParseResult
import com.kannu.paymentsoundbox.domain.model.ParsedPayment
import com.kannu.paymentsoundbox.domain.model.SmsAppOption
import com.kannu.paymentsoundbox.domain.model.SoundboxSettings
import com.kannu.paymentsoundbox.domain.model.UpiAppOption
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/**
 * Pure, in-memory parser for Multi-UPI app notifications and Bank SMS notifications.
 *
 * Extracts payment amount in integer paise, allowed source package, and optional payer name
 * (used only for live voice announcement if enabled in settings; never stored as raw message text).
 */
class PaymentNotificationParser {

    companion object {
        const val PACKAGE_PHONEPE = "com.phonepe.app"
        const val PACKAGE_PHONEPE_BUSINESS = "com.phonepe.app.business"

        private val PACKAGE_NAME_REGEX = Regex(
            pattern = """^[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+$""",
        )

        private val PLAY_STORE_ID_REGEX = Regex(
            pattern = """[?&]id=([A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)""",
        )

        // TRAI Indian commercial SMS headers (uppercase), e.g. VM-HDFCBK-S, AX-SBIUPI-T, JD-ICICIB
        private val TRAI_HEADER_REGEX = Regex(
            pattern = """^([A-Z]{2})-([A-Z0-9]{3,11})(?:-([TSGP]))?$""",
        )

        // Bare uppercase header without operator prefix, e.g. HDFCBK, SBIUPI, ICICIB
        private val BARE_HEADER_REGEX = Regex(
            pattern = """^[A-Z0-9]{5,11}$""",
        )

        private val PHONE_CHARS_STRIP_REGEX = Regex("""[\s+\-().]""")

        // Removes trailing/inline balance clauses so "Avl Bal: Rs 12,450" never blocks or hijacks amount extraction.
        private val BALANCE_CLAUSE_REGEX = Regex(
            pattern = """\b(?:(?:avl\.?|avbl\.?|available|total|clr\.?|clear|cur(?:rent)?|updated|closing|ledger|net|a/c|acct\.?)\s+)?bal(?:ance)?\.?(?:\s+(?:is|now))?\s*[:\-]?\s*(?:rs\.?|inr|₹)?\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?(?:\s*(?:cr|dr)\.?)?""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        private val WALLET_AND_BALANCE_PATTERNS = listOf(
            "wallet credited",
            "credited to wallet",
            "credited to your wallet",
            "added to wallet",
            "wallet balance",
            "cashback",
            "scratch card",
            "reward",
            "voucher",
            "offer",
            "discount",
            "points earned",
            "bill reminder",
            "bill due",
            "autopay",
            "mandate",
            "collect request",
            "requested",
            "requesting",
            "payment request",
            "refund",
            "failed",
            "declined",
            "unsuccessful",
            "pending",
            "expired",
            "otp",
            "verification code",
        )

        // Always rejected for Bank SMS alerts regardless of filter switches.
        private val SMS_ALWAYS_IGNORED_PATTERNS = listOf(
            "otp",
            "one time password",
            "do not share",
            "verification code",
            "cvv",
            "upi pin",
            "atm pin",
            "credit limit",
            "credit score",
            "loan offer",
            "loan approved",
            "pre-approved",
            "pre approved",
            "apply now",
            "emi due",
            "minimum due",
            "total due",
            "bill due",
            "payment due",
            "repayment",
            "statement generated",
            "e-statement",
            "auto-debit",
            "auto debit",
            "nach",
            "mandate",
            "collect request",
            "payment request",
            "requested",
            "not credited",
            "could not be credited",
            "reversal",
            "reversed",
            "failed",
            "declined",
            "unsuccessful",
            "pending",
            "expired",
            "refund",
            "cashback",
            "reward",
            "voucher",
            "discount",
            "offer",
        )

        private val OUTGOING_PAYMENT_PATTERNS = listOf(
            "you sent",
            "you paid",
            "paid ₹",
            "paid rs",
            "paid inr",
            "sent ₹",
            "sent rs",
            "sent inr",
            "money sent",
            "payment sent",
            "debited",
            "deducted",
            "withdrawn",
            "spent",
            "purchase of",
            "transfer successful to",
            "transferred to",
            "sent to",
            "paid to",
        )

        // Catches "Payment of ₹50 to Rahul" while allowing "Payment of ₹50 received" or "to your business".
        private val OUTGOING_PAYMENT_OF_REGEX = Regex(
            pattern = """payment\s+of\s+(?:₹|rs\.?|inr)\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?\s+(?:sent|paid|debited|deducted|successful\s+to|to\s+(?!your\b))""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        private val INCOMING_PAYMENT_PATTERNS = listOf(
            "money received",
            "payment received",
            "received ₹",
            "received rs",
            "received inr",
            "has sent you",
            "sent you ₹",
            "sent you rs",
            "sent you inr",
            "paid you ₹",
            "paid you rs",
            "paid you inr",
            "paid to your",
            "sent to your",
            "transferred to your",
            "received from",
            "credited to your bank",
            "credited to your account",
            "credited to your a/c",
            "credited to a/c",
            "credited to ac",
            "credited with",
            "deposited in your",
            "deposited into your",
            "deposited in a/c",
            "you received",
            "आपने प्राप्त",
            "प्राप्त हुए",
            "भेजे हैं",
        )

        private val BANK_SMS_INCOMING_PATTERNS = listOf(
            "credited",
            "deposited",
            "received",
        )

        // Priority 1: Amount immediately before credit verb (e.g. "Rs.500.00 credited to A/c...")
        private val AMOUNT_BEFORE_CREDIT_REGEX = Regex(
            pattern = """(?:₹|rs\.?|inr)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s+(?:has\s+been\s+|is\s+|was\s+)?(?:credited|deposited|received)""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        // Priority 2: Amount immediately after credit verb (e.g. "credited with INR 1,250.50", "received ₹50")
        private val AMOUNT_AFTER_CREDIT_REGEX = Regex(
            pattern = """(?:credited|deposited|received)(?:\s+(?:with|by|for|of|amount|amt))?[:\s\-]*(?:₹|rs\.?|inr)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        // Fallback: Matches amounts with currency prefix: ₹50, ₹ 1,250.50, Rs. 500, INR 100
        private val CURRENCY_PREFIX_REGEX = Regex(
            pattern = """(?:₹|rs\.?|inr)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        // Fallback: Matches amounts with currency suffix: 50/-, 500.00 INR, 100 rupees, 100 रुपये
        private val CURRENCY_SUFFIX_REGEX = Regex(
            pattern = """([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:/-|inr|rupees?|रुपये|रुपए)""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        // Matches: "received ₹500 from Rahul Kumar" / "from Rahul Kumar via UPI"
        private val PAYER_FROM_REGEX = Regex(
            pattern = """\bfrom\s+([A-Za-z\u0900-\u097F][A-Za-z0-9 .'\u0900-\u097F]{1,35}?)(?:\s+(?:via|on|using|to|for|at|in|into|upi|imps|neft|rtgs|bank|account|a/c|ref|info|phonepe|gpay|paytm|famapp|fampay|bharatpe|bhim|amazon)\b|[.,!|\n]|$)""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        // Matches: "Rahul Kumar has sent you ₹500" / "Rahul paid you ₹500"
        private val PAYER_SENT_YOU_REGEX = Regex(
            pattern = """^([A-Za-z\u0900-\u097F][A-Za-z0-9 .'\u0900-\u097F]{1,35}?)\s+(?:has\s+sent\s+you|sent\s+you|paid\s+you|ने\s+आपको|ने\s+भेजे)""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        private val GENERIC_NON_PAYER_WORDS = setOf(
            "money received",
            "payment received",
            "phonepe",
            "phonepe business",
            "gpay",
            "google pay",
            "gpay business",
            "paytm",
            "paytm business",
            "paytm for business",
            "famapp",
            "fampay",
            "famx",
            "bharatpe",
            "bharatpe business",
            "bhim",
            "amazon",
            "amazon pay",
            "upi",
            "bank",
            "account",
            "your bank",
            "your account",
            "someone",
            "customer",
            "you",
            "money",
            "payment",
            "vpa",
            "imps",
            "neft",
            "rtgs",
            "messages",
            "sms",
        )

        fun isBuiltInKnownPackage(packageName: String): Boolean {
            return UpiAppOption.fromPackage(packageName) != null ||
                SmsAppOption.fromPackage(packageName) != null
        }

        fun normalizePackageName(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val fromPlayUrl = PLAY_STORE_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
            val candidate = (fromPlayUrl ?: trimmed).trim()
            if (candidate.length > 150) return null
            return candidate.takeIf { PACKAGE_NAME_REGEX.matches(it) }
        }

        fun normalizeBankSenderCode(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val compactPhone = PHONE_CHARS_STRIP_REGEX.replace(trimmed, "")
            if (compactPhone.length >= 7 && compactPhone.all { it.isDigit() }) {
                return null
            }

            val upper = trimmed.uppercase(Locale.ROOT)
            TRAI_HEADER_REGEX.matchEntire(upper)?.let { match ->
                return match.groupValues[2]
            }

            val collapsed = upper.replace(Regex("""\s+"""), " ")
            if (collapsed.length < 3) return null
            return collapsed.take(20)
        }

        fun isValidAutoBankHeader(rawHeader: String?): Boolean {
            val parsed = parseSenderHeader(rawHeader) ?: return false
            return parsed.isAutoBankHeader
        }

        private data class ParsedSenderHeader(
            val rawUpper: String,
            val coreCode: String,
            val suffix: Char?,
            val isAutoBankHeader: Boolean,
            val isBlockedPhoneNumber: Boolean,
        )

        private fun parseSenderHeader(rawHeader: String?): ParsedSenderHeader? {
            val trimmed = rawHeader?.trim().orEmpty()
            if (trimmed.isEmpty()) return null

            val compact = PHONE_CHARS_STRIP_REGEX.replace(trimmed, "")
            if (compact.length >= 7 && compact.all { it.isDigit() }) {
                return ParsedSenderHeader(
                    rawUpper = trimmed.uppercase(Locale.ROOT),
                    coreCode = compact,
                    suffix = null,
                    isAutoBankHeader = false,
                    isBlockedPhoneNumber = true,
                )
            }

            val upper = trimmed.uppercase(Locale.ROOT)
            // Strict uppercase match avoids treating personal hyphenated contacts like "Mr-Rahul" as TRAI headers.
            val traiMatch = TRAI_HEADER_REGEX.matchEntire(trimmed)
            if (traiMatch != null) {
                val core = traiMatch.groupValues[2]
                val suffix = traiMatch.groupValues[3].firstOrNull()
                val hasEnoughLetters = core.count { it.isLetter() } >= 2
                // Allow Transactional (-T), Service (-S), or legacy suffix-less; block Promotional (-P) & Govt (-G) by default.
                val autoAllowed = hasEnoughLetters && (suffix == null || suffix == 'T' || suffix == 'S')
                return ParsedSenderHeader(
                    rawUpper = upper,
                    coreCode = core,
                    suffix = suffix,
                    isAutoBankHeader = autoAllowed,
                    isBlockedPhoneNumber = false,
                )
            }

            // Bare uppercase header (no prefix/suffix), e.g., HDFCBK, SBIUPI, ICICIB.
            if (BARE_HEADER_REGEX.matches(trimmed) && trimmed.count { it.isLetter() } >= 3) {
                return ParsedSenderHeader(
                    rawUpper = upper,
                    coreCode = upper,
                    suffix = null,
                    isAutoBankHeader = true,
                    isBlockedPhoneNumber = false,
                )
            }

            return ParsedSenderHeader(
                rawUpper = upper,
                coreCode = upper.replace(Regex("""\s+"""), " "),
                suffix = null,
                isAutoBankHeader = false,
                isBlockedPhoneNumber = false,
            )
        }
    }

    fun isEnabledSmsPackage(packageName: String, settings: SoundboxSettings): Boolean {
        if (!settings.detectBankSms) return false
        SmsAppOption.fromPackage(packageName)?.let { option ->
            return settings.isSmsAppEnabled(option)
        }
        return settings.customApps.any { entry ->
            entry.isSmsApp && entry.enabled && entry.packageName == packageName
        }
    }

    fun isPackageAllowed(packageName: String, settings: SoundboxSettings): Boolean {
        UpiAppOption.fromPackage(packageName)?.let { option ->
            return settings.isUpiAppEnabled(option)
        }
        if (isEnabledSmsPackage(packageName, settings)) {
            return true
        }
        return settings.customApps.any { entry ->
            !entry.isSmsApp && entry.enabled && entry.packageName == packageName
        }
    }

    fun parse(
        packageName: String,
        title: String?,
        text: String?,
        bigText: String?,
        settings: SoundboxSettings,
    ): NotificationParseResult {
        if (!isPackageAllowed(packageName, settings)) {
            return NotificationParseResult.Ignored(IgnoreReason.PACKAGE_NOT_ALLOWED)
        }

        return if (isEnabledSmsPackage(packageName, settings)) {
            parseBankSmsNotification(
                packageName = packageName,
                senderTitle = title,
                text = text,
                bigText = bigText,
                settings = settings,
            )
        } else {
            parseUpiAppNotification(
                packageName = packageName,
                title = title,
                text = text,
                bigText = bigText,
                settings = settings,
            )
        }
    }

    private fun parseBankSmsNotification(
        packageName: String,
        senderTitle: String?,
        text: String?,
        bigText: String?,
        settings: SoundboxSettings,
    ): NotificationParseResult {
        if (!isBankSenderAllowed(senderTitle, settings)) {
            return NotificationParseResult.Ignored(IgnoreReason.PACKAGE_NOT_ALLOWED)
        }

        val rawBodyCandidates = listOfNotNull(
            bigText?.trim()?.takeIf { it.isNotEmpty() },
            text?.trim()?.takeIf { it.isNotEmpty() },
        )
        if (rawBodyCandidates.isEmpty()) {
            return NotificationParseResult.Ignored(IgnoreReason.EMPTY_CONTENT)
        }

        val strippedCandidates = rawBodyCandidates.map { stripBalanceClauses(it) }
        val normalizedBody = normalizeText(strippedCandidates.first())

        // 1. User custom ignored keywords
        if (matchesCustomIgnoredKeywords(normalizedBody, settings.customIgnoredKeywords)) {
            return NotificationParseResult.Ignored(IgnoreReason.CUSTOM_KEYWORD)
        }

        // 2. Always reject OTPs, promo offers, loan reminders, failures, refunds, cashback
        if (SMS_ALWAYS_IGNORED_PATTERNS.any { normalizedBody.contains(it) }) {
            return NotificationParseResult.Ignored(IgnoreReason.IGNORED_WALLET_OR_BALANCE)
        }

        // 3. Reject debits / withdrawals / outgoing transfers
        if (isOutgoingPayment(normalizedBody)) {
            return NotificationParseResult.Ignored(IgnoreReason.OUTGOING_PAYMENT)
        }

        // 4. Always require explicit bank credit verb
        if (BANK_SMS_INCOMING_PATTERNS.none { normalizedBody.contains(it) }) {
            return NotificationParseResult.Ignored(IgnoreReason.MISSING_INCOMING_KEYWORD)
        }

        // 5. Extract amount prioritizing credit-verb proximity (Avl Bal already stripped)
        val amountPaise = extractAmountPaise(strippedCandidates)
            ?: return NotificationParseResult.Ignored(IgnoreReason.NO_AMOUNT_FOUND)

        val minPaise = settings.minimumAmountRupees.coerceAtLeast(0) * 100L
        if (amountPaise < minPaise) {
            return NotificationParseResult.Ignored(IgnoreReason.BELOW_MINIMUM_AMOUNT)
        }

        // Avoid announcing masked account numbers or sender headers as payer names.
        val payerName = extractPayerName(
            title = null,
            text = strippedCandidates.getOrNull(1),
            bigText = strippedCandidates.getOrNull(0),
            strictSmsMode = true,
        )

        return NotificationParseResult.Accepted(
            ParsedPayment(
                amountPaise = amountPaise,
                sourcePackage = packageName,
                payerName = payerName,
            ),
        )
    }

    private fun parseUpiAppNotification(
        packageName: String,
        title: String?,
        text: String?,
        bigText: String?,
        settings: SoundboxSettings,
    ): NotificationParseResult {
        val combinedParts = listOfNotNull(
            title?.trim()?.takeIf { it.isNotEmpty() },
            bigText?.trim()?.takeIf { it.isNotEmpty() } ?: text?.trim()?.takeIf { it.isNotEmpty() },
        )

        if (combinedParts.isEmpty()) {
            return NotificationParseResult.Ignored(IgnoreReason.EMPTY_CONTENT)
        }

        val combined = combinedParts.joinToString(separator = " ")
        val normalizedRaw = normalizeText(combined)
        val strippedCombined = stripBalanceClauses(combined)
        val normalized = normalizeText(strippedCombined)

        // 1. User custom ignored keywords (always enforced when provided)
        if (matchesCustomIgnoredKeywords(normalizedRaw, settings.customIgnoredKeywords)) {
            return NotificationParseResult.Ignored(IgnoreReason.CUSTOM_KEYWORD)
        }

        // 2. Ignore wallet credited, cashback, requests, failures, OTPs (trailing balance line already stripped)
        if (settings.ignoreBalanceAndWallet) {
            if (WALLET_AND_BALANCE_PATTERNS.any { normalized.contains(it) }) {
                return NotificationParseResult.Ignored(IgnoreReason.IGNORED_WALLET_OR_BALANCE)
            }
        }

        // 3. Reject outgoing payments (debited, paid to, you sent, etc.)
        if (settings.ignoreOutgoingPayments) {
            if (isOutgoingPayment(normalized)) {
                return NotificationParseResult.Ignored(IgnoreReason.OUTGOING_PAYMENT)
            }
        }

        // 4. Require positive incoming payment phrases
        val hasIncomingPhrase = INCOMING_PAYMENT_PATTERNS.any { normalized.contains(it) } ||
            containsReceivedWithAmount(normalized)

        if (settings.requireIncomingKeywords && !hasIncomingPhrase) {
            return NotificationParseResult.Ignored(IgnoreReason.MISSING_INCOMING_KEYWORD)
        }

        // 5. Extract amount cleanly in integer paise from balance-stripped candidates
        val amountCandidates = listOfNotNull(bigText, text, title)
            .map { stripBalanceClauses(it.trim()) }
            .filter { it.isNotEmpty() }

        val amountPaise = extractAmountPaise(amountCandidates)
            ?: return NotificationParseResult.Ignored(IgnoreReason.NO_AMOUNT_FOUND)

        if (amountPaise <= 0L) {
            return NotificationParseResult.Ignored(IgnoreReason.NO_AMOUNT_FOUND)
        }

        val minPaise = settings.minimumAmountRupees.coerceAtLeast(0) * 100L
        if (amountPaise < minPaise) {
            return NotificationParseResult.Ignored(IgnoreReason.BELOW_MINIMUM_AMOUNT)
        }

        // 6. Extract optional payer name (in-memory only for live speech if enabled)
        val payerName = extractPayerName(
            title = title,
            text = text,
            bigText = bigText,
            strictSmsMode = false,
        )

        return NotificationParseResult.Accepted(
            ParsedPayment(
                amountPaise = amountPaise,
                sourcePackage = packageName,
                payerName = payerName,
            ),
        )
    }

    private fun isBankSenderAllowed(rawHeader: String?, settings: SoundboxSettings): Boolean {
        val parsed = parseSenderHeader(rawHeader) ?: return false
        if (parsed.isBlockedPhoneNumber) return false

        val matchedRule = settings.customBankSenders.firstOrNull { entry ->
            val ruleCode = entry.senderCode.uppercase(Locale.ROOT)
            ruleCode == parsed.coreCode || ruleCode == parsed.rawUpper
        }

        // Explicit user rule always wins (allows muting a sender even in All Bank Headers mode).
        if (matchedRule != null) {
            return matchedRule.enabled
        }

        return settings.bankSmsAllowAllHeaders && parsed.isAutoBankHeader
    }

    private fun matchesCustomIgnoredKeywords(normalized: String, rawKeywords: String): Boolean {
        val customWords = rawKeywords
            .split(',', '\n')
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
        return customWords.any { normalized.contains(it) }
    }

    private fun stripBalanceClauses(input: String): String {
        return BALANCE_CLAUSE_REGEX.replace(input, " ")
    }

    private fun extractPayerName(
        title: String?,
        text: String?,
        bigText: String?,
        strictSmsMode: Boolean,
    ): String? {
        val candidates = listOfNotNull(bigText, text, title)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        for (candidate in candidates) {
            PAYER_FROM_REGEX.find(candidate)?.groupValues?.getOrNull(1)?.let { raw ->
                cleanPayerName(raw, strictSmsMode)?.let { return it }
            }
            if (!strictSmsMode) {
                PAYER_SENT_YOU_REGEX.find(candidate)?.groupValues?.getOrNull(1)?.let { raw ->
                    cleanPayerName(raw, strictSmsMode = false)?.let { return it }
                }
            }
        }

        if (!strictSmsMode) {
            val cleanTitle = title?.trim()
            if (!cleanTitle.isNullOrEmpty() &&
                !cleanTitle.any { it.isDigit() } &&
                !cleanTitle.contains("₹")
            ) {
                cleanPayerName(cleanTitle, strictSmsMode = false)?.let { return it }
            }
        }

        return null
    }

    private fun cleanPayerName(raw: String, strictSmsMode: Boolean): String? {
        val cleaned = raw
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '.', ',', '-', ':', '!', '"', '\'')
        if (cleaned.length < 2) return null
        val lower = cleaned.lowercase(Locale.ROOT)
        if (lower in GENERIC_NON_PAYER_WORDS) return null
        if (lower.startsWith("rs") || lower.startsWith("inr") || lower.contains("received")) return null
        if (strictSmsMode) {
            if (cleaned.any { it.isDigit() } || cleaned.contains('@') || cleaned.contains('/') || cleaned.contains('*')) {
                return null
            }
            if (lower.contains("a/c") || lower.contains("acct") || lower.contains("xx") || lower.contains("info")) {
                return null
            }
        }
        return cleaned
    }

    private fun isOutgoingPayment(normalized: String): Boolean {
        // Explicit incoming phrasing must not trigger outgoing keywords.
        val withoutIncomingPhrases = normalized
            .replace("has sent you", " ")
            .replace("sent you", " ")
            .replace("paid you", " ")
            .replace("paid to your", " ")
            .replace("sent to your", " ")
            .replace("transferred to your", " ")
            .replace("credited to your", " ")
            .replace("deposited in your", " ")
            .replace("deposited into your", " ")

        if (OUTGOING_PAYMENT_OF_REGEX.containsMatchIn(withoutIncomingPhrases)) {
            return true
        }
        return OUTGOING_PAYMENT_PATTERNS.any { withoutIncomingPhrases.contains(it) }
    }

    private fun containsReceivedWithAmount(normalized: String): Boolean {
        return normalized.contains("received") &&
            (CURRENCY_PREFIX_REGEX.containsMatchIn(normalized) || CURRENCY_SUFFIX_REGEX.containsMatchIn(normalized))
    }

    private fun extractAmountPaise(candidates: List<String>): Long? {
        // Pass 1: Amounts directly adjacent to credit/receive verbs.
        for (candidate in candidates) {
            AMOUNT_BEFORE_CREDIT_REGEX.find(candidate)?.let { match ->
                parseIndianDecimalToPaise(match.groupValues[1])?.let { return it }
            }
            AMOUNT_AFTER_CREDIT_REGEX.find(candidate)?.let { match ->
                parseIndianDecimalToPaise(match.groupValues[1])?.let { return it }
            }
        }
        // Pass 2: Standard prefix/suffix currency patterns on balance-stripped text.
        for (candidate in candidates) {
            CURRENCY_PREFIX_REGEX.find(candidate)?.let { match ->
                parseIndianDecimalToPaise(match.groupValues[1])?.let { return it }
            }
            CURRENCY_SUFFIX_REGEX.find(candidate)?.let { match ->
                parseIndianDecimalToPaise(match.groupValues[1])?.let { return it }
            }
        }
        return null
    }

    private fun parseIndianDecimalToPaise(rawNumber: String): Long? {
        val clean = rawNumber.replace(",", "").trim()
        if (clean.isEmpty()) return null
        return try {
            val decimal = BigDecimal(clean).setScale(2, RoundingMode.HALF_UP)
            val paise = decimal.movePointRight(2).longValueExact()
            if (paise > 0L) paise else null
        } catch (_: Exception) {
            null
        }
    }

    private fun normalizeText(value: String): String {
        return value
            .lowercase(Locale.ROOT)
            .replace(Regex("""\s+"""), " ")
            .trim()
    }
}
