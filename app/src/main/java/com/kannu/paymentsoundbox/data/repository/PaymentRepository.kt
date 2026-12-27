package com.kannu.paymentsoundbox.data.repository

import com.kannu.paymentsoundbox.data.local.PaymentDao
import com.kannu.paymentsoundbox.data.local.PaymentEntity
import com.kannu.paymentsoundbox.domain.model.PaymentRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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

    suspend fun clearHistory() {
        paymentDao.clearAll()
    }
}
