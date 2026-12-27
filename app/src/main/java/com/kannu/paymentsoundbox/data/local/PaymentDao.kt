package com.kannu.paymentsoundbox.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PaymentDao {

    @Query("SELECT * FROM payment_records ORDER BY timestamp DESC, id DESC")
    fun observeAll(): Flow<List<PaymentEntity>>

    @Query("SELECT COALESCE(SUM(amountPaise), 0) FROM payment_records WHERE timestamp >= :startOfDayMillis")
    fun observeTodayTotalPaise(startOfDayMillis: Long): Flow<Long>

    @Query("SELECT COUNT(*) FROM payment_records WHERE timestamp >= :startOfDayMillis")
    fun observeTodayCount(startOfDayMillis: Long): Flow<Int>

    @Query("SELECT * FROM payment_records ORDER BY timestamp DESC, id DESC LIMIT 1")
    fun observeLatest(): Flow<PaymentEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: PaymentEntity): Long

    @Query("DELETE FROM payment_records")
    suspend fun clearAll()
}
