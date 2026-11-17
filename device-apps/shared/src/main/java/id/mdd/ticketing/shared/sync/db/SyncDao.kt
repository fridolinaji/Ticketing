package id.mdd.ticketing.shared.sync.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

/**
 * ⭐ DAO antrean offline + cache master data.
 */
@Dao
interface SyncDao {

    // ── antrean ───────────────────────────────────────────────────────────

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: OfflineQueueItem): Long

    @Query("SELECT * FROM offline_queue WHERE state = :state ORDER BY id ASC LIMIT :limit")
    suspend fun pending(state: String = OfflineQueueItem.STATE_PENDING, limit: Int = 100): List<OfflineQueueItem>

    @Query("SELECT COUNT(*) FROM offline_queue WHERE state = :state")
    suspend fun countByState(state: String = OfflineQueueItem.STATE_PENDING): Int

    @Query("UPDATE offline_queue SET state = :state, error_message = :message, attempt = attempt + 1 WHERE id IN (:ids)")
    suspend fun markState(ids: List<Long>, state: String, message: String = "")

    @Query("DELETE FROM offline_queue WHERE state = :state")
    suspend fun deleteByState(state: String = OfflineQueueItem.STATE_SENT)

    // ── master data ───────────────────────────────────────────────────────

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGates(items: List<MasterGateEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProducts(items: List<MasterProductEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTerminals(items: List<MasterTerminalEntity>)

    @Query("DELETE FROM master_gate")
    suspend fun clearGates()

    @Query("DELETE FROM master_product")
    suspend fun clearProducts()

    @Query("DELETE FROM master_terminal")
    suspend fun clearTerminals()

    @Query("SELECT * FROM master_gate ORDER BY kode_gate")
    suspend fun gates(): List<MasterGateEntity>

    @Query("SELECT * FROM master_product ORDER BY code")
    suspend fun products(): List<MasterProductEntity>

    @Query("SELECT * FROM master_terminal ORDER BY terminal")
    suspend fun terminals(): List<MasterTerminalEntity>

    /**
     * ⭐ Ganti seluruh cache master data dalam satu transaksi — supaya
     * tidak pernah ada kondisi "half-synced" (mis. gate baru ada tapi
     * produknya belum).
     */
    @Transaction
    suspend fun replaceMasterData(
        gates: List<MasterGateEntity>,
        products: List<MasterProductEntity>,
        terminals: List<MasterTerminalEntity>,
    ) {
        clearGates()
        clearProducts()
        clearTerminals()
        insertGates(gates)
        insertProducts(products)
        insertTerminals(terminals)
    }
}
