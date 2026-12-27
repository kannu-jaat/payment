package com.kannu.paymentsoundbox

import com.kannu.paymentsoundbox.domain.formatter.AmountFormatter
import com.kannu.paymentsoundbox.domain.model.IgnoreReason
import com.kannu.paymentsoundbox.domain.model.NotificationParseResult
import com.kannu.paymentsoundbox.domain.model.SoundboxLanguage
import com.kannu.paymentsoundbox.domain.model.SoundboxSettings
import com.kannu.paymentsoundbox.domain.parser.DuplicatePaymentFilter
import com.kannu.paymentsoundbox.domain.parser.PaymentNotificationParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentNotificationParserTest {

    private val parser = PaymentNotificationParser()
    private val defaultSettings = SoundboxSettings()

    @Test
    fun `accepts Money received notification from PhonePe`() {
        val result = parser.parse(
            packageName = PaymentNotificationParser.PACKAGE_PHONEPE,
            title = "Money received",
            text = "Ramesh Kumar has sent you ₹50",
            bigText = null,
            settings = defaultSettings,
        )

        assertTrue(result is NotificationParseResult.Accepted)
        val accepted = result as NotificationParseResult.Accepted
        assertEquals(5000L, accepted.payment.amountPaise)
        assertEquals(PaymentNotificationParser.PACKAGE_PHONEPE, accepted.payment.sourcePackage)
    }

    @Test
    fun `accepts Indian comma formatted amount with paise`() {
        val result = parser.parse(
            packageName = PaymentNotificationParser.PACKAGE_PHONEPE,
            title = "Payment received",
            text = "Anita has sent you ₹1,25,000.50",
            bigText = null,
            settings = defaultSettings,
        )

        assertTrue(result is NotificationParseResult.Accepted)
        assertEquals(12500050L, (result as NotificationParseResult.Accepted).payment.amountPaise)
    }

    @Test
    fun `ignores Wallet Credited notification`() {
        val result = parser.parse(
            packageName = PaymentNotificationParser.PACKAGE_PHONEPE,
            title = "Wallet Credited",
            text = "₹100 credited to your PhonePe wallet",
            bigText = null,
            settings = defaultSettings,
        )

        assertEquals(
            NotificationParseResult.Ignored(IgnoreReason.IGNORED_WALLET_OR_BALANCE),
            result,
        )
    }

    @Test
    fun `ignores Your current balance is update`() {
        val result = parser.parse(
            packageName = PaymentNotificationParser.PACKAGE_PHONEPE,
            title = "PhonePe",
            text = "Your current balance is ₹5,400.00",
            bigText = null,
            settings = defaultSettings,
        )

        assertEquals(
            NotificationParseResult.Ignored(IgnoreReason.IGNORED_WALLET_OR_BALANCE),
            result,
        )
    }

    @Test
    fun `ignores outgoing payments`() {
        val result = parser.parse(
            packageName = PaymentNotificationParser.PACKAGE_PHONEPE,
            title = "Paid ₹250",
            text = "You sent ₹250 to Sharma Store",
            bigText = null,
            settings = defaultSettings,
        )

        assertEquals(
            NotificationParseResult.Ignored(IgnoreReason.OUTGOING_PAYMENT),
            result,
        )
    }

    @Test
    fun `ignores WhatsApp and unrelated packages immediately`() {
        val result = parser.parse(
            packageName = "com.whatsapp",
            title = "Money received",
            text = "Someone has sent you ₹500",
            bigText = null,
            settings = defaultSettings,
        )

        assertEquals(
            NotificationParseResult.Ignored(IgnoreReason.PACKAGE_NOT_ALLOWED),
            result,
        )
    }

    @Test
    fun `ignores PhonePe Business by default and accepts when enabled`() {
        val disabledResult = parser.parse(
            packageName = PaymentNotificationParser.PACKAGE_PHONEPE_BUSINESS,
            title = "Money received",
            text = "Customer has sent you ₹120",
            bigText = null,
            settings = defaultSettings,
        )
        assertEquals(
            NotificationParseResult.Ignored(IgnoreReason.PACKAGE_NOT_ALLOWED),
            disabledResult,
        )

        val enabledResult = parser.parse(
            packageName = PaymentNotificationParser.PACKAGE_PHONEPE_BUSINESS,
            title = "Money received",
            text = "Customer has sent you ₹120",
            bigText = null,
            settings = defaultSettings.copy(detectPhonePeBusiness = true),
        )
        assertTrue(enabledResult is NotificationParseResult.Accepted)
        assertEquals(12000L, (enabledResult as NotificationParseResult.Accepted).payment.amountPaise)
    }

    @Test
    fun `respects custom ignored keywords and minimum amount`() {
        val customIgnored = parser.parse(
            packageName = PaymentNotificationParser.PACKAGE_PHONEPE,
            title = "Money received",
            text = "You received ₹50 festival bonus",
            bigText = null,
            settings = defaultSettings.copy(customIgnoredKeywords = "bonus, gift"),
        )
        assertEquals(NotificationParseResult.Ignored(IgnoreReason.CUSTOM_KEYWORD), customIgnored)

        val belowMin = parser.parse(
            packageName = PaymentNotificationParser.PACKAGE_PHONEPE,
            title = "Money received",
            text = "User has sent you ₹5",
            bigText = null,
            settings = defaultSettings.copy(minimumAmountRupees = 10),
        )
        assertEquals(NotificationParseResult.Ignored(IgnoreReason.BELOW_MINIMUM_AMOUNT), belowMin)
    }

    @Test
    fun `duplicate filter blocks repost within window and allows after window`() {
        var fakeNow = 1_000_000L
        val filter = DuplicatePaymentFilter(clock = { fakeNow })

        val first = filter.isDuplicate("com.phonepe.app", "key1", 5000L, windowSeconds = 15, enabled = true)
        assertFalse(first)

        fakeNow += 5_000L
        val duplicate = filter.isDuplicate("com.phonepe.app", "key1", 5000L, windowSeconds = 15, enabled = true)
        assertTrue(duplicate)

        fakeNow += 16_000L
        val afterWindow = filter.isDuplicate("com.phonepe.app", "key1", 5000L, windowSeconds = 15, enabled = true)
        assertFalse(afterWindow)
    }

    @Test
    fun `formats Hindi and English spoken announcements accurately`() {
        assertEquals(
            "50 रुपये प्राप्त हुए",
            AmountFormatter.formatSpokenAnnouncement(5000L, SoundboxLanguage.HINDI),
        )
        assertEquals(
            "50 रुपये 50 पैसे प्राप्त हुए",
            AmountFormatter.formatSpokenAnnouncement(5050L, SoundboxLanguage.HINDI),
        )
        assertEquals(
            "50 rupees received",
            AmountFormatter.formatSpokenAnnouncement(5000L, SoundboxLanguage.ENGLISH),
        )
        assertEquals(
            "₹1,25,000",
            AmountFormatter.formatRupees(12500000L),
        )
    }
}
