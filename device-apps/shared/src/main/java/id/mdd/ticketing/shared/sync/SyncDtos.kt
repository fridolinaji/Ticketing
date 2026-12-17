package id.mdd.ticketing.shared.sync

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * ⭐ DTO sinkronisasi device (F3) — cermin kontrak server
 * (`backend/app/Http/Controllers/Api/Sync/SyncController.php`).
 *
 * ⚠️ PERHATIKAN — dua gaya penamaan dalam satu API:
 *  - `sync/master` memakai **camelCase** (`kodeGate`, `nameGate`, `productCode`)
 *    karena model wire `GateName` di APK **tidak** memakai `@SerializedName`.
 *  - `sync/batch` & `sync/status` memakai **snake_case**
 *    (`batch_ref`, `card_number`, `reff_no`, `device_id`).
 *
 * Ini bukan inkonsistensi sepele — berasal dari model wire asli yang berbeda.
 */

// ── request ────────────────────────────────────────────────────────────────

@Serializable
data class SyncMasterRequest(
    @SerialName("mid") val mid: String,
    @SerialName("tid") val tid: String = "",
)

@Serializable
data class SyncBatchRequest(
    @SerialName("mid") val mid: String,
    @SerialName("tid") val tid: String = "",
    @SerialName("device_id") val deviceId: String,
    @SerialName("batch_ref") val batchRef: String,
    @SerialName("items") val items: List<SyncBatchItem>,
)

@Serializable
data class SyncBatchItem(
    @SerialName("type") val type: String,
    @SerialName("card_number") val cardNumber: String = "",
    @SerialName("amount") val amount: Int = 0,
    @SerialName("reff_no") val reffNo: String,
    /**
     * ⭐⭐⭐ FASE 7 — `kode_gate` item sync.
     *
     * Server (D4) **menolak** item mutasi tanpa `kode_gate` — saldo masuk
     * bucket salah = uang hilang. Default `null` ⇒ device TIDAK menebak;
     * server yang menolak (fail-closed).
     */
    @SerialName("kode_gate") val kodeGate: Int? = null,
)

@Serializable
data class SyncStatusRequest(
    @SerialName("mid") val mid: String,
    @SerialName("device_id") val deviceId: String,
)

// ── response ───────────────────────────────────────────────────────────────

@Serializable
data class MasterDataResponse(
    @SerialName("gates") val gates: List<MasterGate> = emptyList(),
    @SerialName("products") val products: List<MasterProduct> = emptyList(),
    @SerialName("terminals") val terminals: List<MasterTerminal> = emptyList(),
)

/** ⭐ camelCase — model `GateName` di APK tidak memakai `@SerializedName`. */
@Serializable
data class MasterGate(
    @SerialName("kodeGate") val kodeGate: Int = 0,
    @SerialName("nameGate") val nameGate: String = "",
    @SerialName("quantity") val quantity: Int = 0,
    @SerialName("price") val price: Int = 0,
    @SerialName("productCode") val productCode: String = "",
)

@Serializable
data class MasterProduct(
    @SerialName("code") val code: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("price") val price: Int = 0,
    @SerialName("deposit") val deposit: Int = 0,
    @SerialName("duration") val duration: Int = 0,
)

@Serializable
data class MasterTerminal(
    @SerialName("terminal") val terminal: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("type") val type: String = "",
    @SerialName("online") val online: Boolean = false,
)

@Serializable
data class SyncBatchResponse(
    @SerialName("batch_ref") val batchRef: String = "",
    @SerialName("status") val status: String = "",
    @SerialName("accepted") val accepted: Int = 0,
    @SerialName("rejected") val rejected: Int = 0,
    @SerialName("results") val results: List<SyncItemResult> = emptyList(),
    @SerialName("received_at") val receivedAt: String = "",
    @SerialName("applied_at") val appliedAt: String = "",
)

@Serializable
data class SyncItemResult(
    @SerialName("reff_no") val reffNo: String = "",
    @SerialName("code") val code: Int = 0,
    @SerialName("message") val message: String = "",
    @SerialName("type") val type: String = "",
    @SerialName("amount") val amount: Int = 0,
    @SerialName("ledger") val ledger: String? = null,
)

@Serializable
data class SyncStatusResponse(
    @SerialName("device_id") val deviceId: String = "",
    @SerialName("batches") val batches: List<SyncBatchSummary> = emptyList(),
)

@Serializable
data class SyncBatchSummary(
    @SerialName("batch_ref") val batchRef: String = "",
    @SerialName("status") val status: String = "",
    @SerialName("item_count") val itemCount: Int = 0,
    @SerialName("received_at") val receivedAt: String = "",
    @SerialName("applied_at") val appliedAt: String = "",
)
