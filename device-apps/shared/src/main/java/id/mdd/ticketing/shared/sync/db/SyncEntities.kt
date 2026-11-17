package id.mdd.ticketing.shared.sync.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * ⭐ Antrean offline device.
 *
 * ⭐ PRINSIP: device yang offline **sudah menulis kartunya**. Antrean ini
 * hanya untuk **merekonsiliasi ledger server** — bukan untuk mengulang
 * operasi pada kartu.
 *
 * 4 tipe antrean (sesuai `DiagnosticModel.unsynced*` server):
 *  `topup` · `sale` · `refund` · `close_cashier`
 */
@Entity(
    tableName = "offline_queue",
    indices = [Index(value = ["batch_ref"]), Index(value = ["state"])],
)
data class OfflineQueueItem(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    @ColumnInfo(name = "batch_ref")
    val batchRef: String,

    /** topup | sale | refund | close_cashier */
    @ColumnInfo(name = "type")
    val type: String,

    @ColumnInfo(name = "card_number")
    val cardNumber: String = "",

    @ColumnInfo(name = "amount")
    val amount: Int = 0,

    @ColumnInfo(name = "reff_no")
    val reffNo: String,

    @ColumnInfo(name = "created_at")
    val createdAt: Long = 0,

    /** pending | sent | failed */
    @ColumnInfo(name = "state")
    val state: String = STATE_PENDING,

    @ColumnInfo(name = "error_message")
    val errorMessage: String = "",

    /** ⭐ jumlah percobaan kirim — untuk batas retry & deteksi item macet. */
    @ColumnInfo(name = "attempt")
    val attempt: Int = 0,
) {
    companion object {
        const val STATE_PENDING = "pending"
        const val STATE_SENT = "sent"
        const val STATE_FAILED = "failed"

        const val TYPE_TOPUP = "topup"
        const val TYPE_SALE = "sale"
        const val TYPE_REFUND = "refund"
        const val TYPE_CLOSE_CASHIER = "close_cashier"
    }
}

/** ⭐ Cache master data gate — gate 100% offline wajib punya data ini. */
@Entity(tableName = "master_gate")
data class MasterGateEntity(
    @PrimaryKey
    @ColumnInfo(name = "kode_gate")
    val kodeGate: Int,

    @ColumnInfo(name = "name_gate")
    val nameGate: String = "",

    @ColumnInfo(name = "quantity")
    val quantity: Int = 0,

    @ColumnInfo(name = "price")
    val price: Int = 0,

    @ColumnInfo(name = "product_code")
    val productCode: String = "",
)

/** Cache master data produk. */
@Entity(tableName = "master_product")
data class MasterProductEntity(
    @PrimaryKey
    @ColumnInfo(name = "code")
    val code: String,

    @ColumnInfo(name = "name")
    val name: String = "",

    @ColumnInfo(name = "price")
    val price: Int = 0,

    @ColumnInfo(name = "deposit")
    val deposit: Int = 0,

    @ColumnInfo(name = "duration")
    val duration: Int = 0,
)

/** Cache master data terminal. */
@Entity(tableName = "master_terminal")
data class MasterTerminalEntity(
    @PrimaryKey
    @ColumnInfo(name = "terminal")
    val terminal: String,

    @ColumnInfo(name = "name")
    val name: String = "",

    @ColumnInfo(name = "type")
    val type: String = "",

    @ColumnInfo(name = "online")
    val online: Boolean = false,
)
