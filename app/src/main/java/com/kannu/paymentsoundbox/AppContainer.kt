package com.kannu.paymentsoundbox.data.repository

import com.kannu.paymentsoundbox.data.local.PaymentDao
import com.kannu.paymentsoundbox.data.local.PaymentEntity
import com.kannu.paymentsoundbox.domain.model.PaymentRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class BackupAudioExtras(
    val settingsRestored: Boolean = false,
    val chimeAudioRestored: Boolean = false,
    val customEndAudioRestored: Boolean = false,
)

data class BackupImportResult(
    val importedCount: Int,
    val skippedDuplicates: Int,
    val skippedInvalid: Int,
    val settingsRestored: Boolean = false,
    val chimeAudioRestored: Boolean = false,
    val customEndAudioRestored: Boolean = false,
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

    suspend fun exportBackupJson(
        settingsJson: JSONObject? = null,
        chimeAudioJson: JSONObject? = null,
        customEndAudioJson: JSONObject? = null,
    ): String {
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

        val hasAudioAssets = chimeAudioJson != null || customEndAudioJson != null
        val root = JSONObject().apply {
            put("app", BACKUP_APP_ID)
            put("version", BACKUP_FORMAT_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("payments", paymentsArray)
            if (settingsJson != null) {
                put("settings", settingsJson)
            }
            if (hasAudioAssets) {
                put(
                    "audioAssets",
                    JSONObject().apply {
                        if (chimeAudioJson != null) put("customChime", chimeAudioJson)
                        if (customEndAudioJson != null) put("customEndAudio", customEndAudioJson)
                    },
                )
            }
        }
        // Use compact JSON when Base64 audio is embedded to keep backup size and memory usage smaller.
        return if (hasAudioAssets) root.toString() else root.toString(2)
    }

    suspend fun importBackupJson(
        rawJson: String,
        onRestoreExtras: (
            suspend (
                settingsJson: JSONObject?,
                chimeAudioJson: JSONObject?,
                customEndAudioJson: JSONObject?,
            ) -> BackupAudioExtras
        )? = null,
    ): BackupImportResult {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            throw IllegalArgumentException("Backup file is empty.")
        }

        val paymentsArray: JSONArray?
        var settingsJson: JSONObject? = null
        var chimeAudioJson: JSONObject? = null
        var customEndAudioJson: JSONObject? = null

        when {
            trimmed.startsWith("[") -> {
                paymentsArray = JSONArray(trimmed)
            }
            trimmed.startsWith("{") -> {
                val root = JSONObject(trimmed)
                paymentsArray = root.optJSONArray("payments")
                settingsJson = root.optJSONObject("settings")
                val audioAssets = root.optJSONObject("audioAssets")
                chimeAudioJson = audioAssets?.optJSONObject("customChime")
                customEndAudioJson = audioAssets?.optJSONObject("customEndAudio")

                if (paymentsArray == null &&
                    settingsJson == null &&
                    chimeAudioJson == null &&
                    customEndAudioJson == null
                ) {
                    throw IllegalArgumentException("Backup JSON is missing 'payments' and 'settings' data.")
                }
            }
            else -> throw IllegalArgumentException("Unsupported backup JSON format.")
        }

        var importedCount = 0
        var skippedDuplicates = 0
        var skippedInvalid = 0

        if (paymentsArray != null && paymentsArray.length() > 0) {
            val existingKeys = paymentDao.getAllSnapshot()
                .mapTo(HashSet()) { dedupeKey(it.amountPaise, it.timestamp, it.payerName) }

            val toInsert = mutableListOf<PaymentEntity>()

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
            importedCount = toInsert.size
        }

        val extras = if (
            onRestoreExtras != null &&
            (settingsJson != null || chimeAudioJson != null || customEndAudioJson != null)
        ) {
            onRestoreExtras(settingsJson, chimeAudioJson, customEndAudioJson)
        } else {
            BackupAudioExtras()
        }

        return BackupImportResult(
            importedCount = importedCount,
            skippedDuplicates = skippedDuplicates,
            skippedInvalid = skippedInvalid,
            settingsRestored = extras.settingsRestored,
            chimeAudioRestored = extras.chimeAudioRestored,
            customEndAudioRestored = extras.customEndAudioRestored,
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
        private const val BACKUP_FORMAT_VERSION = 2
    }
}
