package com.kannu.paymentsoundbox.domain.parser

import com.kannu.paymentsoundbox.domain.model.IgnoreReason
import com.kannu.paymentsoundbox.domain.model.NotificationFormatRule
import com.kannu.paymentsoundbox.domain.model.NotificationParseResult
import com.kannu.paymentsoundbox.domain.model.NotificationTemplateField
import com.kannu.paymentsoundbox.domain.model.ParsedPayment
import com.kannu.paymentsoundbox.domain.model.SmsAppOption
import com.kannu.paymentsoundbox.domain.model.SoundboxSettings
import com.kannu.paymentsoundbox.domain.model.UpiAppOption
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

data class TemplateMatchResult(
    val amountPaise: Long,
    val payerName: String?,
    val ruleId: String,
    val ruleLabel: String,
)

/**
 * Pure, in-memory parser for Multi-UPI apps, custom apps, per-app exact format templates,
 * and Bank SMS notifications.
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
        private val INVISIBLE_CHARS_REGEX = Regex("""[\u200B-\u200F\u202A-\u202E\u2060\u2066-\u2069\uFEFF]""")
        private val MULTI_SPACE_REGEX = Regex("""\s+""")
        private val PAREN_UPI_ID_REGEX = Regex("""\s*\([^)]*[@\d][^)]*\)\s*$""")
        private val TITLE_SEGMENT_SPLIT_REGEX = Regex("""\s*[·•|—–]\s*""")

        // Template tokenizer supporting {amount}, {payer}, wildcard *, and whitespace runs
        private val TEMPLATE_TOKEN_REGEX = Regex(
            pattern = """\{amount\}|\{payer\}|\*|\s+""",
            options = setOf(RegexOption.IGNORE_CASE),
        )
        private val CURRENCY_TAIL_REGEX = Regex(
            pattern = """(?:₹|rs\.?|inr)$""",
            options = setOf(RegexOption.IGNORE_CASE),
        )
        private val PAYMENT_MARKER_REGEX = Regex(
            pattern = """(?:₹|\brs\.?\s*[0-9]|\binr\s*[0-9]|[0-9]\s*(?:/-|rupees?|रुपये|रुपए))""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        // Removes trailing/inline balance clauses so "Avl Bal: Rs 12,450" doesn't hijack amount extraction.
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

        private val OUTGOING_PAYMENT_OF_REGEX = Regex(
            pattern = """payment\s+of\s+(?:₹|rs\.?|inr)\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?\s+(?:sent|paid|debited|deducted|successful\s+to|to\s+(?!your\b))""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        private val INCOMING_PAYMENT_PATTERNS = listOf(
            "money received",
            "payment received",
            "received a payment",
            "received ₹",
            "received rs",
            "received inr",
            "has sent you",
            "sent you a payment",
            "sent you money",
            "sent you ₹",
            "sent you rs",
            "sent you inr",
            "has paid you",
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

        private val AMOUNT_BEFORE_CREDIT_REGEX = Regex(
            pattern = """(?:₹|rs\.?|inr)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s+(?:has\s+been\s+|is\s+|was\s+)?(?:credited|deposited|received)""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        private val AMOUNT_AFTER_CREDIT_REGEX = Regex(
            pattern = """(?:credited|deposited|received)(?:\s+(?:with|by|for|of|amount|amt))?[:\s\-]*(?:₹|rs\.?|inr)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        private val CURRENCY_PREFIX_REGEX = Regex(
            pattern = """(?:₹|rs\.?|inr)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        private val CURRENCY_SUFFIX_REGEX = Regex(
            pattern = """([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:/-|inr|rupees?|रुपये|रुपए)""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        // Matches: "received ₹500 from Rahul Kumar", "from A. K. Sharma (ak@okaxis)", "from R & K Store via UPI"
        private val PAYER_FROM_REGEX = Regex(
            pattern = """\bfrom\s+([A-Za-z\u0900-\u097F][A-Za-z0-9 .&'\-\u0900-\u097F]{0,42}?)(?=\s+(?:via|on|using|to|for|at|in|into|upi|imps|neft|rtgs|bank|account|a/c|acct|ref|utr|info|phonepe|gpay|google\s+pay|paytm|famapp|fampay|bharatpe|bhim|amazon|whatsapp)\b|\s*[(\[,;!|\n·•—–]|\.\s|$)""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        // Matches anywhere in text (with or without app prefix): "Google Pay • Rahul Kumar paid you ₹500"
        private val PAYER_SENT_YOU_REGEX = Regex(
            pattern = """(?:^|[·•|:—–\-]\s*|\bpayment\s*:\s*)([A-Za-z\u0900-\u097F][A-Za-z0-9 .&'\-\u0900-\u097F]{1,40}?)\s+(?:has\s+sent\s+you|sent\s+you(?:\s+a\s+payment|\s+money)?|has\s+paid\s+you|paid\s+you|ने\s+आपको|ने\s+भेजे)""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        // Matches Hindi: "राहुल कुमार से ₹500 प्राप्त हुए"
        private val PAYER_HINDI_FROM_REGEX = Regex(
            pattern = """(?:^|[·•|:—–\-]\s*)([A-Za-z\u0900-\u097F][A-Za-z0-9 .&'\-\u0900-\u097F]{1,40}?)\s+से\s+(?:₹|rs\.?|inr|[0-9])""",
            options = setOf(RegexOption.IGNORE_CASE),
        )

        private val GENERIC_NON_PAYER_WORDS = setOf(
            "money received",
            "payment received",
            "payment alert",
            "credit alert",
            "transaction alert",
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
            "bhim upi",
            "amazon",
            "amazon pay",
            "whatsapp",
            "whatsapp pay",
            "whatsapp business",
            "navi",
            "super.money",
            "slice",
            "cred",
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
            "alert",
            "notification",
            "new message",
            "received",
            "paid",
            "credited",
            "txn",
            "transaction",
        )

        private data class CompiledTemplate(
            val regex: Regex,
            val amountGroupIndex: Int,
            val payerGroupIndex: Int?,
        )

        private data class ParsedSenderHeader(
            val rawUpper: String,
            val coreCode: String,
            val suffix: Char?,
            val isAutoBankHeader: Boolean,
            val isBlockedPhoneNumber: Boolean,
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

            val collapsed = MULTI_SPACE_REGEX.replace(upper, " ")
            if (collapsed.length < 3) return null
            return collapsed.take(20)
        }

        fun isValidAutoBankHeader(rawHeader: String?): Boolean {
            val parsed = parseSenderHeader(rawHeader) ?: return false
            return parsed.isAutoBankHeader
        }

        fun sanitizeForMatching(raw: String?): String {
            if (raw.isNullOrEmpty()) return ""
            return INVISIBLE_CHARS_REGEX
                .replace(raw, "")
                .replace('\u00A0', ' ')
                .replace(MULTI_SPACE_REGEX, " ")
                .trim()
        }

        fun looksLikePaymentNotification(title: String?, text: String?): Boolean {
            val combined = "${sanitizeForMatching(title)} ${sanitizeForMatching(text)}"
            if (combined.isBlank()) return false
            return PAYMENT_MARKER_REGEX.containsMatchIn(combined)
        }

        /**
         * Generates an editable starter template from a captured notification sample
         * by replacing the first detected amount with {amount}.
         */
        fun suggestTemplateFromSample(
            title: String,
            text: String,
        ): Pair<String, NotificationTemplateField> {
            val cleanTitle = sanitizeForMatching(title)
            val cleanText = sanitizeForMatching(text)

            val titleHasAmount = PAYMENT_MARKER_REGEX.containsMatchIn(cleanTitle)
            val textHasAmount = PAYMENT_MARKER_REGEX.containsMatchIn(cleanText)

            val (rawSource, field) = when {
                titleHasAmount && textHasAmount -> {
                    val merged = listOf(cleanTitle, cleanText).filter { it.isNotEmpty() }.joinToString(" ")
                    merged to NotificationTemplateField.COMBINED
                }
                textHasAmount && cleanTitle.isNotEmpty() -> {
                    "$cleanTitle $cleanText" to NotificationTemplateField.COMBINED
                }
                textHasAmount -> cleanText to NotificationTemplateField.TEXT
                titleHasAmount -> cleanTitle to NotificationTemplateField.TITLE
                else -> {
                    val merged = listOf(cleanTitle, cleanText).filter { it.isNotEmpty() }.joinToString(" ")
                    merged to NotificationTemplateField.COMBINED
                }
            }

            val templated = replaceFirstAmountWithPlaceholder(rawSource)
            return templated.take(240) to field
        }

        private fun replaceFirstAmountWithPlaceholder(input: String): String {
            CURRENCY_PREFIX_REGEX.find(input)?.let { match ->
                val amountGroup = match.groups[1] ?: return input
                return input.replaceRange(amountGroup.range, "{amount}")
            }
            CURRENCY_SUFFIX_REGEX.find(input)?.let { match ->
                val amountGroup = match.groups[1] ?: return input
                return input.replaceRange(amountGroup.range, "{amount}")
            }
            return input
        }

        fun testTemplateRule(
            pattern: String,
            matchField: NotificationTemplateField,
            title: String?,
            text: String?,
            bigText: String? = null,
        ): TemplateMatchResult? {
            val dummyRule = NotificationFormatRule(
                id = "preview",
                packageName = "com.preview.app",
                label = "Preview",
                pattern = pattern,
                matchField = matchField,
                enabled = true,
            )
            return matchSingleTemplateRule(
                rule = dummyRule,
                title = title,
                text = text,
                bigText = bigText,
                strictSmsMode = false,
            )
        }

        private fun compileTemplate(pattern: String): CompiledTemplate? {
            val normalizedPattern = sanitizeForMatching(pattern)
            if (normalizedPattern.isEmpty() || !normalizedPattern.contains("{amount}", ignoreCase = true)) {
                return null
            }

            val tokens = TEMPLATE_TOKEN_REGEX.findAll(normalizedPattern).toList()
            val regexBuilder = StringBuilder("^")
            var cursor = 0
            var groupIndex = 0
            var amountGroupIndex: Int? = null
            var payerGroupIndex: Int? = null
            var lastLiteral = ""

            for (i in tokens.indices) {
                val match = tokens[i]
                val literal = normalizedPattern.substring(cursor, match.range.first)
                if (literal.isNotEmpty()) {
                    regexBuilder.append(Regex.escape(literal))
                    lastLiteral = literal
                }

                val token = match.value
                when {
                    token.equals("{amount}", ignoreCase = true) -> {
                        if (literal.isEmpty() && lastLiteral.isNotEmpty() && CURRENCY_TAIL_REGEX.containsMatchIn(lastLiteral)) {
                            regexBuilder.append("""\s*""")
                        }
                        if (amountGroupIndex == null) {
                            groupIndex++
                            amountGroupIndex = groupIndex
                            regexBuilder.append("""([0-9][0-9,]*(?:\.[0-9]{1,2})?)""")
                        } else {
                            regexBuilder.append("""(?:[0-9][0-9,]*(?:\.[0-9]{1,2})?)""")
                        }
                        lastLiteral = ""
                    }
                    token.equals("{payer}", ignoreCase = true) -> {
                        if (payerGroupIndex == null) {
                            groupIndex++
                            payerGroupIndex = groupIndex
                            regexBuilder.append("""(.+?)""")
                        } else {
                            regexBuilder.append("""(?:.+?)""")
                        }
                        lastLiteral = ""
                    }
                    token == "*" -> {
                        regexBuilder.append(""".*?""")
                        lastLiteral = ""
                    }
                    else -> {
                        val nextToken = tokens.getOrNull(i + 1)?.value
                        val nextIsAmount = nextToken != null && nextToken.equals("{amount}", ignoreCase = true)
                        if (nextIsAmount && CURRENCY_TAIL_REGEX.containsMatchIn(lastLiteral)) {
                            regexBuilder.append("""\s*""")
                        } else {
                            regexBuilder.append("""\s+""")
                        }
                    }
                }
                cursor = match.range.last + 1
            }

            if (cursor < normalizedPattern.length) {
                regexBuilder.append(Regex.escape(normalizedPattern.substring(cursor)))
            }
            // Allow optional trailing punctuation/spaces so "Rahul." matches "from {payer}".
            regexBuilder.append("""[.!\s]*$""")

            val finalAmountGroup = amountGroupIndex ?: return null
            return try {
                CompiledTemplate(
                    regex = Regex(
                        pattern = regexBuilder.toString(),
                        options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
                    ),
                    amountGroupIndex = finalAmountGroup,
                    payerGroupIndex = payerGroupIndex,
                )
            } catch (_: Exception) {
                null
            }
        }

        private fun matchSingleTemplateRule(
            rule: NotificationFormatRule,
            title: String?,
            text: String?,
            bigText: String?,
            strictSmsMode: Boolean,
        ): TemplateMatchResult? {
            val compiled = compileTemplate(rule.pattern) ?: return null
            val cleanTitle = sanitizeForMatching(title)
            val cleanBody = sanitizeForMatching(bigText).ifEmpty { sanitizeForMatching(text) }
            val altBody = sanitizeForMatching(text)

            val candidates = when (rule.matchField) {
                NotificationTemplateField.TITLE -> listOf(cleanTitle)
                NotificationTemplateField.TEXT -> listOf(cleanBody, altBody)
                NotificationTemplateField.COMBINED -> buildList {
                    val primary = listOf(cleanTitle, cleanBody).filter { it.isNotEmpty() }.joinToString(" ")
                    if (primary.isNotEmpty()) add(primary)
                    if (altBody.isNotEmpty() && altBody != cleanBody) {
                        val secondary = listOf(cleanTitle, altBody).filter { it.isNotEmpty() }.joinToString(" ")
                        if (secondary.isNotEmpty()) add(secondary)
                    }
                    if (cleanBody.isNotEmpty()) add(cleanBody)
                }
            }.filter { it.isNotEmpty() }.distinct()

            for (candidate in candidates) {
                val match = compiled.regex.matchEntire(candidate) ?: continue
                val rawAmount = match.groupValues.getOrNull(compiled.amountGroupIndex) ?: continue
                val amountPaise = parseIndianDecimalToPaiseStatic(rawAmount) ?: continue

                val rawPayer = compiled.payerGroupIndex?.let { idx ->
                    match.groupValues.getOrNull(idx)
                }
                val cleanPayer = if (rawPayer != null) {
                    cleanPayerNameStatic(rawPayer, strictSmsMode = strictSmsMode, fromTemplate = true)
                } else {
                    null
                }

                return TemplateMatchResult(
                    amountPaise = amountPaise,
                    payerName = cleanPayer,
                    ruleId = rule.id,
                    ruleLabel = rule.label,
                )
            }
            return null
        }

        private fun parseIndianDecimalToPaiseStatic(rawNumber: String): Long? {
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

        private fun cleanPayerNameStatic(
            raw: String,
            strictSmsMode: Boolean,
            fromTemplate: Boolean,
        ): String? {
            var cleaned = sanitizeForMatching(raw)
            cleaned = PAREN_UPI_ID_REGEX.replace(cleaned, "")
            cleaned = cleaned.trim(' ', '.', ',', '-', '–', '—', ':', ';', '!', '"', '\'', '·', '•', '|')
            if (cleaned.length < 2) return null

            val lower = cleaned.lowercase(Locale.ROOT)
            if (lower in GENERIC_NON_PAYER_WORDS) return null
            if (lower.startsWith("rs ") || lower.startsWith("rs.") || lower.startsWith("inr ")) return null
            if (!fromTemplate && lower.contains("received")) return null

            if (strictSmsMode) {
                if (cleaned.any { it.isDigit() } || cleaned.contains('@') || cleaned.contains('/') || cleaned.contains('*')) {
                    return null
                }
                if (lower.contains("a/c") || lower.contains("acct") || lower.contains("xx") || lower.contains("info")) {
                    return null
                }
            } else if (cleaned.all { it.isDigit() }) {
                return null
            }
            return cleaned.take(50)
        }

        private fun parseSenderHeader(rawHeader: String?): ParsedSenderHeader? {
            val trimmed = sanitizeForMatching(rawHeader)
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
            val traiMatch = TRAI_HEADER_REGEX.matchEntire(trimmed)
            if (traiMatch != null) {
                val core = traiMatch.groupValues[2]
                val suffix = traiMatch.groupValues[3].firstOrNull()
                val hasEnoughLetters = core.count { it.isLetter() } >= 2
                val autoAllowed = hasEnoughLetters && (suffix == null || suffix == 'T' || suffix == 'S')
                return ParsedSenderHeader(
                    rawUpper = upper,
                    coreCode = core,
                    suffix = suffix,
                    isAutoBankHeader = autoAllowed,
                    isBlockedPhoneNumber = false,
                )
            }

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
                coreCode = MULTI_SPACE_REGEX.replace(upper, " "),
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

        val isSmsPkg = isEnabledSmsPackage(packageName, settings)
        if (isSmsPkg && !isBankSenderAllowed(title, settings)) {
            return NotificationParseResult.Ignored(IgnoreReason.PACKAGE_NOT_ALLOWED)
        }

        // If user added 1+ enabled exact format rules for this app, those rules act as strict matcher.
        val appRules = settings.enabledFormatRulesFor(packageName)
        if (appRules.isNotEmpty()) {
            return parseWithFormatRules(
                packageName = packageName,
                rules = appRules,
                title = title,
                text = text,
                bigText = bigText,
                settings = settings,
                isSmsPkg = isSmsPkg,
            )
        }

        return if (isSmsPkg) {
            parseBankSmsNotification(
                packageName = packageName,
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

    private fun parseWithFormatRules(
        packageName: String,
        rules: List<NotificationFormatRule>,
        title: String?,
        text: String?,
        bigText: String?,
        settings: SoundboxSettings,
        isSmsPkg: Boolean,
    ): NotificationParseResult {
        val cleanTitle = sanitizeForMatching(title)
        val cleanBody = sanitizeForMatching(bigText).ifEmpty { sanitizeForMatching(text) }
        if (cleanTitle.isEmpty() && cleanBody.isEmpty()) {
            return NotificationParseResult.Ignored(IgnoreReason.EMPTY_CONTENT)
        }

        val combinedNormalized = normalizeText(
            listOf(cleanTitle, cleanBody).filter { it.isNotEmpty() }.joinToString(" "),
        )
        if (matchesCustomIgnoredKeywords(combinedNormalized, settings.customIgnoredKeywords)) {
            return NotificationParseResult.Ignored(IgnoreReason.CUSTOM_KEYWORD)
        }

        for (rule in rules) {
            val matched = matchSingleTemplateRule(
                rule = rule,
                title = title,
                text = text,
                bigText = bigText,
                strictSmsMode = isSmsPkg,
            ) ?: continue

            // Guard against overly broad user templates accidentally speaking debit messages.
            if (settings.ignoreOutgoingPayments &&
                isUnexpectedOutgoingPayment(combinedNormalized, rule.pattern)
            ) {
                return NotificationParseResult.Ignored(IgnoreReason.OUTGOING_PAYMENT)
            }

            val minPaise = settings.minimumAmountRupees.coerceAtLeast(0) * 100L
            if (matched.amountPaise < minPaise) {
                return NotificationParseResult.Ignored(IgnoreReason.BELOW_MINIMUM_AMOUNT)
            }

            return NotificationParseResult.Accepted(
                ParsedPayment(
                    amountPaise = matched.amountPaise,
                    sourcePackage = packageName,
                    payerName = matched.payerName,
                ),
            )
        }

        return NotificationParseResult.Ignored(IgnoreReason.TEMPLATE_NOT_MATCHED)
    }

    private fun parseBankSmsNotification(
        packageName: String,
        text: String?,
        bigText: String?,
        settings: SoundboxSettings,
    ): NotificationParseResult {
        val rawBodyCandidates = listOfNotNull(
            sanitizeForMatching(bigText).takeIf { it.isNotEmpty() },
            sanitizeForMatching(text).takeIf { it.isNotEmpty() },
        )
        if (rawBodyCandidates.isEmpty()) {
            return NotificationParseResult.Ignored(IgnoreReason.EMPTY_CONTENT)
        }

        val strippedCandidates = rawBodyCandidates.map { stripBalanceClauses(it) }
        val normalizedBody = normalizeText(strippedCandidates.first())

        if (matchesCustomIgnoredKeywords(normalizedBody, settings.customIgnoredKeywords)) {
            return NotificationParseResult.Ignored(IgnoreReason.CUSTOM_KEYWORD)
        }

        if (SMS_ALWAYS_IGNORED_PATTERNS.any { normalizedBody.contains(it) }) {
            return NotificationParseResult.Ignored(IgnoreReason.IGNORED_WALLET_OR_BALANCE)
        }

        if (isOutgoingPayment(normalizedBody)) {
            return NotificationParseResult.Ignored(IgnoreReason.OUTGOING_PAYMENT)
        }

        if (BANK_SMS_INCOMING_PATTERNS.none { normalizedBody.contains(it) }) {
            return NotificationParseResult.Ignored(IgnoreReason.MISSING_INCOMING_KEYWORD)
        }

        val amountPaise = extractAmountPaise(strippedCandidates)
            ?: return NotificationParseResult.Ignored(IgnoreReason.NO_AMOUNT_FOUND)

        val minPaise = settings.minimumAmountRupees.coerceAtLeast(0) * 100L
        if (amountPaise < minPaise) {
            return NotificationParseResult.Ignored(IgnoreReason.BELOW_MINIMUM_AMOUNT)
        }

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
        val cleanTitle = sanitizeForMatching(title)
        val cleanBig = sanitizeForMatching(bigText)
        val cleanText = sanitizeForMatching(text)

        val combinedParts = listOfNotNull(
            cleanTitle.takeIf { it.isNotEmpty() },
            cleanBig.ifEmpty { cleanText }.takeIf { it.isNotEmpty() },
        )

        if (combinedParts.isEmpty()) {
            return NotificationParseResult.Ignored(IgnoreReason.EMPTY_CONTENT)
        }

        val combined = combinedParts.joinToString(separator = " ")
        val normalizedRaw = normalizeText(combined)
        val strippedCombined = stripBalanceClauses(combined)
        val normalized = normalizeText(strippedCombined)

        if (matchesCustomIgnoredKeywords(normalizedRaw, settings.customIgnoredKeywords)) {
            return NotificationParseResult.Ignored(IgnoreReason.CUSTOM_KEYWORD)
        }

        if (settings.ignoreBalanceAndWallet) {
            if (WALLET_AND_BALANCE_PATTERNS.any { normalized.contains(it) }) {
                return NotificationParseResult.Ignored(IgnoreReason.IGNORED_WALLET_OR_BALANCE)
            }
        }

        if (settings.ignoreOutgoingPayments) {
            if (isOutgoingPayment(normalized)) {
                return NotificationParseResult.Ignored(IgnoreReason.OUTGOING_PAYMENT)
            }
        }

        val hasIncomingPhrase = INCOMING_PAYMENT_PATTERNS.any { normalized.contains(it) } ||
            containsReceivedWithAmount(normalized)

        if (settings.requireIncomingKeywords && !hasIncomingPhrase) {
            return NotificationParseResult.Ignored(IgnoreReason.MISSING_INCOMING_KEYWORD)
        }

        val amountCandidates = listOf(cleanBig, cleanText, cleanTitle)
            .map { stripBalanceClauses(it) }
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

        val payerName = extractPayerName(
            title = cleanTitle.ifEmpty { null },
            text = cleanText.ifEmpty { null },
            bigText = cleanBig.ifEmpty { null },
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
        val bodyCandidates = listOfNotNull(bigText, text, title)
            .map { sanitizeForMatching(it) }
            .filter { it.isNotEmpty() }

        for (candidate in bodyCandidates) {
            PAYER_FROM_REGEX.find(candidate)?.groupValues?.getOrNull(1)?.let { raw ->
                cleanPayerNameStatic(raw, strictSmsMode, fromTemplate = false)?.let { return it }
            }
            if (!strictSmsMode) {
                PAYER_SENT_YOU_REGEX.find(candidate)?.groupValues?.getOrNull(1)?.let { raw ->
                    cleanPayerNameStatic(raw, strictSmsMode = false, fromTemplate = false)?.let { return it }
                }
                PAYER_HINDI_FROM_REGEX.find(candidate)?.groupValues?.getOrNull(1)?.let { raw ->
                    cleanPayerNameStatic(raw, strictSmsMode = false, fromTemplate = false)?.let { return it }
                }
            }
        }

        if (!strictSmsMode) {
            val cleanTitle = sanitizeForMatching(title)
            if (cleanTitle.isNotEmpty()) {
                val segments = TITLE_SEGMENT_SPLIT_REGEX.split(cleanTitle)
                for (segment in segments) {
                    if (!segment.any { it.isDigit() } && !segment.contains("₹")) {
                        cleanPayerNameStatic(segment, strictSmsMode = false, fromTemplate = false)
                            ?.let { return it }
                    }
                }
            }
        }

        return null
    }

    private fun isUnexpectedOutgoingPayment(
        normalizedText: String,
        templatePattern: String,
    ): Boolean {
        val withoutIncomingPhrases = stripIncomingPhrases(normalizedText)
        val normalizedTemplate = normalizeText(templatePattern)

        if (OUTGOING_PAYMENT_OF_REGEX.containsMatchIn(withoutIncomingPhrases) &&
            !normalizedTemplate.contains("payment of")
        ) {
            return true
        }

        return OUTGOING_PAYMENT_PATTERNS.any { pattern ->
            withoutIncomingPhrases.contains(pattern) && !normalizedTemplate.contains(pattern)
        }
    }

    private fun isOutgoingPayment(normalized: String): Boolean {
        val withoutIncomingPhrases = stripIncomingPhrases(normalized)
        if (OUTGOING_PAYMENT_OF_REGEX.containsMatchIn(withoutIncomingPhrases)) {
            return true
        }
        return OUTGOING_PAYMENT_PATTERNS.any { withoutIncomingPhrases.contains(it) }
    }

    private fun stripIncomingPhrases(normalized: String): String {
        return normalized
            .replace("has sent you", " ")
            .replace("sent you", " ")
            .replace("has paid you", " ")
            .replace("paid you", " ")
            .replace("paid to your", " ")
            .replace("sent to your", " ")
            .replace("transferred to your", " ")
            .replace("credited to your", " ")
            .replace("deposited in your", " ")
            .replace("deposited into your", " ")
    }

    private fun containsReceivedWithAmount(normalized: String): Boolean {
        return normalized.contains("received") &&
            (CURRENCY_PREFIX_REGEX.containsMatchIn(normalized) || CURRENCY_SUFFIX_REGEX.containsMatchIn(normalized))
    }

    private fun extractAmountPaise(candidates: List<String>): Long? {
        for (candidate in candidates) {
            AMOUNT_BEFORE_CREDIT_REGEX.find(candidate)?.let { match ->
                parseIndianDecimalToPaiseStatic(match.groupValues[1])?.let { return it }
            }
            AMOUNT_AFTER_CREDIT_REGEX.find(candidate)?.let { match ->
                parseIndianDecimalToPaiseStatic(match.groupValues[1])?.let { return it }
            }
        }
        for (candidate in candidates) {
            CURRENCY_PREFIX_REGEX.find(candidate)?.let { match ->
                parseIndianDecimalToPaiseStatic(match.groupValues[1])?.let { return it }
            }
            CURRENCY_SUFFIX_REGEX.find(candidate)?.let { match ->
                parseIndianDecimalToPaiseStatic(match.groupValues[1])?.let { return it }
            }
        }
        return null
    }

    private fun normalizeText(value: String): String {
        return sanitizeForMatching(value)
            .lowercase(Locale.ROOT)
    }
}
