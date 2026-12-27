package com.kannu.paymentsoundbox.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Privacy-first local payment record.
 * Strictly stores ONLY amount (in exact integer paise) and epoch timestamp.
 * No payer name, UPI ID, or raw notification text is stored.
 */
@Entity(tableName = "payment_records")
data class PaymentEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val amountPaise: Long,
    val timestamp: Long,
)
