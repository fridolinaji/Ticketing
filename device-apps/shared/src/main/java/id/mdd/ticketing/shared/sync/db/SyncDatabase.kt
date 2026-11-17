package id.mdd.ticketing.shared.sync.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * ⭐ Database lokal device: antrean offline + cache master data.
 *
 * Gate & loket WAJIB tetap berfungsi tanpa koneksi server ⇒ semua data
 * yang dibutuhkan untuk melayani pelanggan harus tersimpan di sini.
 */
@Database(
    entities = [
        OfflineQueueItem::class,
        MasterGateEntity::class,
        MasterProductEntity::class,
        MasterTerminalEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class SyncDatabase : RoomDatabase() {

    abstract fun syncDao(): SyncDao

    companion object {
        private const val DB_NAME = "ticketing_sync.db"

        @Volatile
        private var instance: SyncDatabase? = null

        fun get(context: Context): SyncDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SyncDatabase::class.java,
                    DB_NAME,
                )
                    // ⭐ device bisa kehilangan data master saat versi DB naik;
                    //   data antrean tetap dijaga lewat backup file sebelum upgrade.
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
    }
}
