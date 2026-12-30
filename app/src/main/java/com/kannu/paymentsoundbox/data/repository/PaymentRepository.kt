package com.kannu.paymentsoundbox.data.repository

import com.kannu.paymentsoundbox.data.local.PaymentDao
import com.kannu.paymentsoundbox.data.local.PaymentEntity
import com.kannu.paymentsoundbox.domain.model.PaymentRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class BackupImportResult(
    val importedCount: Int,
    val skippedDuplicates: Int,
    val skippedInvalid: Int,
)

class PaymentRepository(
    private val paymentDao: PaymentDao,
) {
    val allPayments: Flow<List<PaymentRecord>> = paymentDao.observeAll().map { entities ->
        entities.map {
            PaymentRecord(
                id = it.id,
                amountPaise = it.amountPaise,
                timestamp = it.timestamp,
                payerName = it.payerName,
            )
        }
    }

    fun observeTodayTotalPaise(startOfDayMillis: Long): Flow<Long> =
        paymentDao.observeTodayTotalPaise(startOfDayMillis)

    fun observeTodayCount(startOfDayMillis: Long): Flow<Int> =
        paymentDao.observeTodayCount(startOfDayMillis)

    val latestPayment: Flow<PaymentRecord?> = paymentDao.observeLatest().map { entity ->
        entity?.let {
            PaymentRecord(
                id = it.id,
                amountPaise = it.amountPaise,
                timestamp = it.timestamp,
                payerName = it.payerName,
            )
        }
    }

    suspend fun recordPayment(
        amountPaise: Long,
        timestamp: Long = System.currentTimeMillis(),
        payerName: String? = null,
    ): Long {
        return paymentDao.insert(
            PaymentEntity(
                amountPaise = amountPaise,
                timestamp = timestamp,
                payerName = payerName?.trim()?.takeIf { it.isNotEmpty() },
            ),
        )
    }

    suspend fun deletePayment(id: Long): Int {
        return paymentDao.deleteById(id)
    }

    suspend fun clearHistory() {
        paymentDao.clearAll()
    }

    suspend fun exportBackupJson(): String {
        val records = paymentDao.getAllSnapshot()
        val paymentsArray = JSONArray()
        records.forEach { entity ->
            val obj = JSONObject().apply {
                put("amountPaise", entity.amountPaise)
                put("timestamp", entity.timestamp)
                val cleanName = entity.payerName?.trim()?.takeIf { it.isNotEmpty() }
                if (cleanName != null) {
                    put("payerName", cleanName)
                }
            }
            paymentsArray.put(obj)
        }

        val root = JSONObject().apply {
            put("app", BACKUP_APP_ID)
            put("version", BACKUP_FORMAT_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("payments", paymentsArray)
        }
        return root.toString(2)
    }

    suspend fun importBackupJson(rawJson: String): BackupImportResult {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            throw IllegalArgumentException("Backup file is empty.")
        }

        val paymentsArray = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> {
                val root = JSONObject(trimmed)
                root.optJSONArray("payments")
                    ?: throw IllegalArgumentException("Backup JSON is missing the 'payments' list.")
            }
            else -> throw IllegalArgumentException("Unsupported backup JSON format.")
        }

        // Track existing entries so restoring the same backup twice does not create duplicates.
        val existingKeys = paymentDao.getAllSnapshot()
            .mapTo(HashSet()) { dedupeKey(it.amountPaise, it.timestamp, it.payerName) }

        val toInsert = mutableListOf<PaymentEntity>()
        var skippedDuplicates = 0
        var skippedInvalid = 0

        for (i in 0 until paymentsArray.length()) {
            val item = paymentsArray.optJSONObject(i)
            if (item == null) {
                skippedInvalid++
                continue
            }

            val amountPaise = if (item.has("amountPaise") && !item.isNull("amountPaise")) {
                item.optLong("amountPaise", -1L)
            } else {
                -1L
            }
            val timestamp = if (item.has("timestamp") && !item.isNull("timestamp")) {
                item.optLong("timestamp", -1L)
            } else {
                -1L
            }
            if (amountPaise <= 0L || timestamp <= 0L) {
                skippedInvalid++
                continue
            }

            val payerName = if (item.isNull("payerName")) {
                null
            } else {
                item.optString("payerName", "").trim().takeIf { it.isNotEmpty() }
            }

            val key = dedupeKey(amountPaise, timestamp, payerName)
            if (!existingKeys.add(key)) {
                skippedDuplicates++
                continue
            }

            // Use id = 0L so Room auto-generates fresh IDs without overwriting existing rows.
            toInsert.add(
                PaymentEntity(
                    id = 0L,
                    amountPaise = amountPaise,
                    timestamp = timestamp,
                    payerName = payerName,
                ),
            )
        }

        if (toInsert.isNotEmpty()) {
            paymentDao.insertAll(toInsert)
        }

        return BackupImportResult(
            importedCount = toInsert.size,
            skippedDuplicates = skippedDuplicates,
            skippedInvalid = skippedInvalid,
        )
    }

    private fun dedupeKey(
        amountPaise: Long,
        timestamp: Long,
        payerName: String?,
    ): Triple<Long, Long, String> {
        return Triple(
            amountPaise,
            timestamp,
            payerName?.trim()?.lowercase(Locale.ROOT).orEmpty(),
        )
    }

    companion object {
        private const val BACKUP_APP_ID = "KannuPaymentSoundbox"
        private const val BACKUP_FORMAT_VERSION = 1
    }
}
