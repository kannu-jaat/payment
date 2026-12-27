package com.kannu.paymentsoundbox.domain.formatter

import com.kannu.paymentsoundbox.domain.model.SoundboxLanguage
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object AmountFormatter {

    private val indianLocale = Locale("en", "IN")

    fun formatRupees(amountPaise: Long, showPlus: Boolean = false): String {
        val safePaise = amountPaise.coerceAtLeast(0L)
        val rupees = safePaise / 100L
        val paise = safePaise % 100L

        val formattedRupees = formatIndianGrouping(rupees)
        val prefix = if (showPlus) "+ ₹" else "₹"
        return if (paise == 0L) {
            "$prefix$formattedRupees"
        } else {
            val paiseStr = paise.toString().padStart(2, '0')
            "$prefix$formattedRupees.$paiseStr"
        }
    }

    /** Formats integers using Indian digit grouping (e.g., 1,25,000 or 1,00,00,000). */
    private fun formatIndianGrouping(value: Long): String {
        val digits = value.toString()
        if (digits.length <= 3) return digits
        val lastThree = digits.takeLast(3)
        val remaining = digits.dropLast(3)
        val groupedRemaining = remaining
            .reversed()
            .chunked(2)
            .joinToString(",")
            .reversed()
        return "$groupedRemaining,$lastThree"
    }

    fun formatSpokenAnnouncement(
        amountPaise: Long,
        language: SoundboxLanguage,
        payerName: String? = null,
        customMessage: String? = null,
    ): String {
        val safePaise = amountPaise.coerceAtLeast(0L)
        val rupees = safePaise / 100L
        val paise = safePaise % 100L

        val cleanPayer = payerName?.trim()?.takeIf { it.isNotEmpty() }
        val cleanCustom = customMessage?.trim()?.takeIf { it.isNotEmpty() }

        val coreMessage = when (language) {
            SoundboxLanguage.HINDI -> {
                val base = if (paise == 0L) {
                    "$rupees रुपये प्राप्त हुए"
                } else {
                    "$rupees रुपये $paise पैसे प्राप्त हुए"
                }
                if (cleanPayer != null) "$cleanPayer से $base" else base
            }
            SoundboxLanguage.ENGLISH -> {
                val rupeeWord = if (rupees == 1L) "rupee" else "rupees"
                val base = if (paise == 0L) {
                    "$rupees $rupeeWord received"
                } else {
                    val paiseWord = if (paise == 1L) "paisa" else "paise"
                    "$rupees $rupeeWord and $paise $paiseWord received"
                }
                if (cleanPayer != null) "$base from $cleanPayer" else base
            }
        }

        return if (cleanCustom != null) {
            val separator = if (language == SoundboxLanguage.HINDI) "। " else ". "
            "$coreMessage$separator$cleanCustom"
        } else {
            coreMessage
        }
    }

    fun formatTime(timestampMillis: Long): String {
        val format = SimpleDateFormat("h:mm a", Locale.getDefault())
        return format.format(Date(timestampMillis))
    }

    fun formatRelativeShort(timestampMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val diffSeconds = ((nowMillis - timestampMillis) / 1000L).coerceAtLeast(0L)
        return when {
            diffSeconds < 60L -> "Just now"
            diffSeconds < 3600L -> "${diffSeconds / 60L}m ago"
            isSameDay(timestampMillis, nowMillis) -> formatTime(timestampMillis)
            isYesterday(timestampMillis, nowMillis) -> "Yesterday"
            else -> SimpleDateFormat("d MMM", indianLocale).format(Date(timestampMillis))
        }
    }

    fun formatDateGroupLabel(timestampMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        return when {
            isSameDay(timestampMillis, nowMillis) -> "Today"
            isYesterday(timestampMillis, nowMillis) -> "Yesterday"
            else -> SimpleDateFormat("d MMMM yyyy", indianLocale).format(Date(timestampMillis))
        }
    }

    fun startOfDayMillis(nowMillis: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = nowMillis
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    fun isSameDay(firstMillis: Long, secondMillis: Long): Boolean {
        val c1 = Calendar.getInstance().apply { timeInMillis = firstMillis }
        val c2 = Calendar.getInstance().apply { timeInMillis = secondMillis }
        return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
            c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
    }

    fun isYesterday(timestampMillis: Long, nowMillis: Long): Boolean {
        val yesterday = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            add(Calendar.DAY_OF_YEAR, -1)
        }
        return isSameDay(timestampMillis, yesterday.timeInMillis)
    }
}
