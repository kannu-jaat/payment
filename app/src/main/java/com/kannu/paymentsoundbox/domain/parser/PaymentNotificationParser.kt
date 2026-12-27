package com.kannu.paymentsoundbox.domain.parser

import com.kannu.paymentsoundbox.domain.model.IgnoreReason
import com.kannu.paymentsoundbox.domain.model.NotificationParseResult
import com.kannu.paymentsoundbox.domain.model.ParsedPayment
import com.kannu.paymentsoundbox.domain.model.SoundboxSettings
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/**
 * Pure, in-memory PhonePe notification parser.
 *
 * PRIVACY: Never retains payer names, UPI IDs, reference numbers, or raw notification text.
 * Returns only the extracted payment amount in paise and the allowed source package name.
 */
class PaymentNotificationParser {

    companion object {
        const val PACKAGE_PHONEPE = "com.phonepe.app"
        const val PACKAGE_PHONEPE_BUSINESS = "com.phonepe.app.business"

        private val WALLET_AND_BALANCE_PATTERNS = listOf(
            "wallet credited",
            "added to wallet",
            "wallet balance",
            "your current balance is",
            "current balance is",
            "available balance",
            "updated balance",
            "balance update",
            "balance:",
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
            "payment of ₹",
            "payment of rs",
            "payment of inr",
            "debited",
            "deducted",
            "withdrawn",
            "transfer successful to",
            "transferred to",
            "sent to",
            "paid to",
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
            "received from",
            "credited to your bank",
            "credited to your account",
            "deposited in your",
            "you received",
            "आपने प्राप्त",
            "प्राप्त हुए",
            "भेजे हैं",
        )

        // Matches amounts with currency prefix: ₹50, ₹ 1,250.50, Rs. 500, Rs 2,50,000, INR 100
        private val CURRENCY_PREFIX_REGEX = Regex(
            pattern = """(?:₹|rs\.?|inr)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        // Matches amounts with currency suffix: 50/-, 500.00 INR, 100 rupees, 100 रुपये
        private val CURRENCY_SUFFIX_REGEX = Regex(
            pattern = """([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:/-|inr|rupees?|रुपये|रुपए)""",
            options = setOf(RegexOption.IGNORE_CASE),
        )
    }

    fun isPackageAllowed(packageName: String, settings: SoundboxSettings): Boolean {
        return when (packageName) {
            PACKAGE_PHONEPE -> settings.detectPhonePeConsumer
            PACKAGE_PHONEPE_BUSINESS -> settings.detectPhonePeBusiness
            else -> false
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

        val combinedParts = listOfNotNull(
            title?.trim()?.takeIf { it.isNotEmpty() },
            bigText?.trim()?.takeIf { it.isNotEmpty() } ?: text?.trim()?.takeIf { it.isNotEmpty() },
        )

        if (combinedParts.isEmpty()) {
            return NotificationParseResult.Ignored(IgnoreReason.EMPTY_CONTENT)
        }

        val combined = combinedParts.joinToString(separator = " ")
        val normalized = normalizeText(combined)

        // 1. User custom ignored keywords (always enforced when provided)
        val customWords = settings.customIgnoredKeywords
            .split(',', '\n')
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }

        if (customWords.any { normalized.contains(it) }) {
            return NotificationParseResult.Ignored(IgnoreReason.CUSTOM_KEYWORD)
        }

        // 2. Ignore wallet credited, balance updates, cashback, requests, failures, OTPs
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

        // 5. Extract amount cleanly in integer paise
        val amountPaise = extractAmountPaise(title, text, bigText)
            ?: return NotificationParseResult.Ignored(IgnoreReason.NO_AMOUNT_FOUND)

        if (amountPaise <= 0L) {
            return NotificationParseResult.Ignored(IgnoreReason.NO_AMOUNT_FOUND)
        }

        val minPaise = settings.minimumAmountRupees.coerceAtLeast(0) * 100L
        if (amountPaise < minPaise) {
            return NotificationParseResult.Ignored(IgnoreReason.BELOW_MINIMUM_AMOUNT)
        }

        return NotificationParseResult.Accepted(
            ParsedPayment(
                amountPaise = amountPaise,
                sourcePackage = packageName,
            ),
        )
    }

    private fun isOutgoingPayment(normalized: String): Boolean {
        // Explicit "has sent you" / "sent you" is incoming, not outgoing.
        val withoutIncomingSentYou = normalized
            .replace("has sent you", " ")
            .replace("sent you", " ")
            .replace("paid you", " ")

        return OUTGOING_PAYMENT_PATTERNS.any { withoutIncomingSentYou.contains(it) }
    }

    private fun containsReceivedWithAmount(normalized: String): Boolean {
        return normalized.contains("received") &&
            (CURRENCY_PREFIX_REGEX.containsMatchIn(normalized) || CURRENCY_SUFFIX_REGEX.containsMatchIn(normalized))
    }

    private fun extractAmountPaise(title: String?, text: String?, bigText: String?): Long? {
        // Prioritize bigText/text over title if both exist, falling back cleanly.
        val candidates = listOfNotNull(bigText, text, title)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        for (candidate in candidates) {
            val prefixMatch = CURRENCY_PREFIX_REGEX.find(candidate)
            if (prefixMatch != null) {
                parseIndianDecimalToPaise(prefixMatch.groupValues[1])?.let { return it }
            }
            val suffixMatch = CURRENCY_SUFFIX_REGEX.find(candidate)
            if (suffixMatch != null) {
                parseIndianDecimalToPaise(suffixMatch.groupValues[1])?.let { return it }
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
