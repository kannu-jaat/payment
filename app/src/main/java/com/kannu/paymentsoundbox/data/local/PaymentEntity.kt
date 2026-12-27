package com.kannu.paymentsoundbox.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local payment record.
 * Stores amount (in exact integer paise), epoch timestamp, and optional payer name.
 * No UPI ID or raw notification text is stored.
 */
@Entity(tableName = "payment_records")
data class PaymentEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val amountPaise: Long,
    val timestamp: Long,
    val payerName: String? = null,
)
