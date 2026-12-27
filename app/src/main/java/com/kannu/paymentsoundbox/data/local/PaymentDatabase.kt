package com.kannu.paymentsoundbox.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [PaymentEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class PaymentDatabase : RoomDatabase() {
    abstract fun paymentDao(): PaymentDao

    companion object {
        private const val DB_NAME = "kannu_soundbox_local.db"

        @Volatile
        private var INSTANCE: PaymentDatabase? = null

        fun getInstance(context: Context): PaymentDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PaymentDatabase::class.java,
                    DB_NAME,
                ).build().also { INSTANCE = it }
            }
        }
    }
}
