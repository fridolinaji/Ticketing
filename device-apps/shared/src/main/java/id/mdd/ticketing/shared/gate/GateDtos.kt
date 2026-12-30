package id.mdd.ticketing.shared.gate

import id.mdd.ticketing.gate.hardware.IoProfileDto

import kotlinx.serialization.SerialName
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.Serializable

/**
 * ⭐ DTO API Gate — padanan persis `backend/routes/gate.php`.
 *
 * ⚠️ Path TIDAK memakai prefix `/api` (device Retrofit memakai baseUrl
 * `http://IP:PORT/` lalu path relatif `dolan/v1/ticket/inquiry`).
 *
 * Envelope gate: `{ data, response:{ code, message, host_timestamp, ip, latency } }`
 * — sama seperti prepaid, TIDAK ada array `errors`.
 *
 * Kode bisnis gate (BEDA dari `TicketingCode` prepaid):
 *   200 OK · 401 Unauthorized · 404 Not Found · 600 Error umum
 *   601 Ticket Expired · 602 Ticket Already Used
 */
object GateCode {
    const val OK = 200
    const val UNAUTHORIZED = 401
    const val NOT_FOUND = 404
    const val GENERAL_ERROR = 600
    const val TICKET_EXPIRED = 601
    const val TICKET_ALREADY_USED = 602
}

// ── request ────────────────────────────────────────────────────────────────

@Serializable
data class TicketRequest(
    @SerialName("ticket_no") val ticketNo: String,
    @SerialName("terminal") val terminal: String,
)

@Serializable
data class GateSyncRequest(
    @SerialName("terminal") val terminal: String,
)

// ── JEJAK AUDIT PALANG (P3.4 — 28 Des 2026) ──────────────────────────────

/**
 * ⭐⭐⭐ Permintaan catat peristiwa palang.
 *
 * ⭐ `terminal` **diabaikan server** — terminal asli dari kredensial
 *   device (anti cross-tenant).
 */
@Serializable
data class GateBarrierEventRequest(
    @SerialName("terminal") val terminal: String,
    /** `gate.barrier.manual_open` (operator) atau `gate.barrier.test` (teknisi). */
    @SerialName("event") val event: String,
    /** true = palang benar-benar terbuka. */
    @SerialName("ok") val ok: Boolean = false,
)

@Serializable
data class GateBarrierEventData(
    @SerialName("recorded") val recorded: Boolean = false,
    @SerialName("event") val event: String = "",
)

/**
 * ⭐⭐⭐ LAPORAN DIAGNOSIS PERANGKAT (30 Des 2026).
 *
 * ⭐ Gate asli Decard P18Q tidak bisa dipakai ADB via USB (port tertutup)
 * ⇒ laporan diagnosa **dikirim dari dalam app** lewat server (WiFi).
 *
 * Isi `report` = hasil mentah `GateDiagnosticsCollector`: daftar node device,
 * alasan gagal buka port, jumlah byte tertulis, dan respons mentah board.
 */
@Serializable
data class GateDiagnosticsRequest(
    /**
     * ⭐ Sengaja dikosongkan — server ambil dari kredensial device.
     * Kalau diisi dan berbeda ⇒ 401 (fail-closed, anti cross-tenant).
     */
    @SerialName("terminal") val terminal: String = "",
    /** ⭐ Sengaja dikosongkan — server ambil dari kredensial device. */
    @SerialName("sn") val sn: String = "",
    @SerialName("report") val report: String,
    /**
     * ⭐ Jenis laporan — supaya server bisa menyaring.
     * `diagnostics` · `adb_tcp` · `reader` · dll.
     */
    @SerialName("kind") val kind: String = "diagnostics",
)

@Serializable
data class GateDiagnosticsData(
    @SerialName("recorded") val recorded: Boolean = false,
    @SerialName("id") val id: Long = 0,
)

@Serializable
data class KeyCeremonyRequest(
    @SerialName("debug_token") val debugToken: String,
    @SerialName("sn") val sn: String,
    @SerialName("enable_mdd_card") val enableMddCard: Int = 0,
)

@Serializable
data class GateTransactionRequest(
    @SerialName("transaction_type") val transactionType: String = "card",
    @SerialName("amount") val amount: Int = 0,
    @SerialName("card_number") val cardNumber: String = "",
    @SerialName("perso_reff") val persoReff: String = "",
    @SerialName("reff_no") val reffNo: String = "",
    @SerialName("kode_gate") val kodeGate: Int? = null,
    @SerialName("prev_balance") val prevBalance: Int = 0,
    @SerialName("last_balance") val lastBalance: Int = 0,
)

// ── response ───────────────────────────────────────────────────────────────

@Serializable
data class TicketData(
    @SerialName("ticket_no") val ticketNo: String = "",
    @SerialName("terminal") val terminal: String = "",
    @SerialName("expired_at") val expiredAt: String = "",
    @SerialName("redeemed_at") val redeemedAt: String = "",
    @SerialName("exited_at") val exitedAt: String = "",
)

/**
 * ⭐⭐⭐ FASE 7 — Fee SATU wahana (per `kode_gate`).
 *
 * 1 terminal bisa melayani BEBERAPA wahana ⇒ tiap wahana punya `kode_gate`
 * sendiri (bucket sendiri) dan harganya bisa BEDA.
 *
 * Dulu server kirim `product_price` = harga produk PERTAMA ⇒ device cuma
 * punya 1 harga untuk semua wahana ⇒ potong bisa salah bucket.
 */
@Serializable
data class GateFee(
    @SerialName("kode_gate") val kodeGate: Int = 0,
    @SerialName("product_code") val productCode: String = "",
    @SerialName("product_name") val productName: String = "",
    @SerialName("price") val price: Int = 0,
)

@Serializable
data class GateSyncData(
    @SerialName("terminal") val terminal: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("type") val type: String = "",
    @SerialName("sn") val sn: String = "",
    @SerialName("merchant") val merchant: String = "",
    @SerialName("product") val product: List<String> = emptyList(),
    @SerialName("product_code") val productCode: List<String> = emptyList(),
    @SerialName("default_product_code") val defaultProductCode: String = "",
    @SerialName("product_price") val productPrice: Int = 0,
    @SerialName("status") val status: String = "",
    @SerialName("last_sync") val lastSync: String = "",
    @SerialName("qris_mid") val qrisMid: String = "",
    @SerialName("qris_tid") val qrisTid: String = "",
    @SerialName("qris_provider") val qrisProvider: String = "",
    @SerialName("qris_token") val qrisToken: String = "",
    @SerialName("debug_token") val debugToken: String = "",
    @SerialName("enable_mdd_card") val enableMddCard: Int = 0,
    // ⭐ FASE 7 — fee per `kode_gate` (field baru, di akhir ⇒ device lama aman).
    @SerialName("gate_fees") val gateFees: List<GateFee> = emptyList(),
    /**
     * ⭐ FASE 7 — gate milik terminal ini (0 = ambigu/tak ada mapping).
     *
     * Device memakai ini untuk memilih fee saat potong saldo.
     */
    @SerialName("kode_gate") val kodeGate: Int = 0,
    /**
     * ⭐⭐⭐ PROFIL I/O per terminal (28 Des 2026) — konfigurasi reader & palang.
     *
     * ⚠️ Profil BUKAN izin buka palang — palang hanya boleh terbuka bila
     * transaksi server mengizinkan (K-A1, fail-closed total).
     */
    @SerialName("io_profile") val ioProfile: IoProfileDto? = null,
) {
    /**
     * Fee untuk 1 `kode_gate`.
     *
     * ⭐ Gate tak dikenal ⇒ **0** (fail-closed: "harga belum diketahui"),
     * bukan tebakan. Caller wajib menolak potong saat 0.
     */
    fun feeFor(kodeGate: Int): Int =
        gateFees.firstOrNull { it.kodeGate == kodeGate }?.price ?: 0
}

/**
 * ⭐ Key ceremony.
 *
 * ⚠️ Nama field **snake_case** (`created_at`, `debug_response`, `expired_at`)
 *   — konsisten dengan endpoint lain (tiket, prepaid) dan dikunci test
 *   `GateApiTest` + `KeyCeremonyE2ETest`.
 *
 * ⭐ `debug_iv` SENGAJA TIDAK ADA di kontrak: IV diturunkan device sendiri
 *   dari shared key-nya (`SHA-256(key || "ticketing-debug-iv-v1")[0..8]`) ⇒
 *   kontrak wire tetap PERSIS 5 field.
 *
 * `@JsonNames` dipakai sebagai alias camelCase supaya device lama/alat
 * diagnosa yang mengirim camelCase tetap terbaca.
 */
@Serializable
data class KeyCeremonyData(
    @SerialName("created_at")
    @JsonNames("createdAt")
    val createdAt: String = "",

    @SerialName("debug_response")
    @JsonNames("debugResponse")
    val debugResponse: String = "",

    @SerialName("expired_at")
    @JsonNames("expiredAt")
    val expiredAt: String = "",

    @SerialName("imei") val imei: String = "",
    @SerialName("state") val state: String = "",
)
