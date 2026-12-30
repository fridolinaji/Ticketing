package id.mdd.ticketing.shared.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * ⭐ DTO request/response prepaid/loket.
 *
 * ⚠️ NAMA FIELD DI SINI ADALAH NAMA WIRE (snake_case) — diambil dari
 * `@SerializedName` pada model Kotlin APK `com.mdd.dolan_tablet` v2.0.54.
 * JANGAN memakai nama property Kotlin (camelCase) di sini.
 *
 * Catatan penting:
 *  - `topup_amount` (top-up) BEDA dari `deduct_amount` (deduct)
 *  - `card_expirity_epoch` berisi epoch detik, bukan tanggal
 *  - semua angka dikirim sebagai **String**; hanya `amounts` yang Integer
 */

// ── request ────────────────────────────────────────────────────────────────

@Serializable
data class TopupAmountListRequest(
    @SerialName("mid") val mid: String,
)

@Serializable
data class TopupInquiryRequest(
    @SerialName("amount") val amount: String,
    @SerialName("bid") val bid: String = "",
    @SerialName("card_number") val cardNumber: String,
    @SerialName("device_timestamp") val deviceTimestamp: String = "",
    @SerialName("outlet_id") val outletId: String = "",
    @SerialName("perso_reff") val persoReff: String = "",
    @SerialName("prev_balance") val prevBalance: String = "",
    @SerialName("reff_no") val reffNo: String = "",
    @SerialName("request_timestamp") val requestTimestamp: String = "",
    @SerialName("tid") val tid: String = "",
    @SerialName("username") val username: String = "",
    // ⭐ WAJIB — `kode_gate` eksplisit (fix 22 Des 2026).
    //
    // Server (`GateScopeResolver::resolve`) auto-pilih gate HANYA kalau
    // terminal punya **tepat 1** gate mapping. Kalau admin memetakan wahana
    // kedua ke terminal ini ⇒ server TOLAK dengan code 1025
    // ("kode_gate wajib diisi — terminal ini memetakan N wahana").
    //
    // Mengirim eksplisit ⇒ tidak bergantung pada auto-resolve. Sumber nilai:
    // `dolan/v1/gate/sync` → `kode_gate` milik terminal ini.
    @SerialName("kode_gate") val kodeGate: Int = 0,
)

@Serializable
data class TopupConfirmRequest(
    @SerialName("approval_code") val approvalCode: String,
    @SerialName("card_number") val cardNumber: String,
    @SerialName("last_balance") val lastBalance: String = "",
    @SerialName("payment_method") val paymentMethod: String = "cash",
    @SerialName("payment_notes") val paymentNotes: String = "",
    @SerialName("payment_provider") val paymentProvider: String = "",
    @SerialName("reff_no") val reffNo: String = "",
    @SerialName("sam_report") val samReport: String = "",
    @SerialName("tid") val tid: String = "",
    // ⭐⭐⭐ WAJIB — `username` (fix 22 Des 2026).
    //
    // Endpoint `POST /api/v1/topup-confirm` dilindungi middleware
    // `vendor.device` (`AuthenticateVendorDevice`) yang mewajibkan `username`
    // (jejak audit). TANPA field ini server balas **HTTP 401**
    // "Perangkat tidak dikenali atau tidak aktif" ⇒ top-up mustahil sukses.
    //
    // Bukti: `PrepaidDtos.kt` versi lama tidak punya field ini; uji in-process
    // 22 Des 2026 → tanpa `username` = 401, dengan `username` = 200.
    @SerialName("username") val username: String = "",
)

@Serializable
data class DeductPrepaidRequest(
    @SerialName("amount") val amount: String,
    @SerialName("bid") val bid: String = "",
    @SerialName("card_number") val cardNumber: String,
    @SerialName("device_timestamp") val deviceTimestamp: String = "",
    @SerialName("last_balance") val lastBalance: String = "",
    @SerialName("mid") val mid: String = "",
    @SerialName("prev_balance") val prevBalance: String = "",
    @SerialName("reff_no") val reffNo: String = "",
    @SerialName("request_timestamp") val requestTimestamp: String = "",
    @SerialName("sam_report") val samReport: String = "",
    @SerialName("tid") val tid: String = "",
    // ⭐⭐⭐ WAJIB — `username` (fix 22 Des 2026).
    //
    // Endpoint `POST /api/v1/deduct` juga dilindungi `vendor.device` ⇒ tanpa
    // `username` server balas **HTTP 401** ⇒ potong saldo mustahil sukses.
    @SerialName("username") val username: String = "",
)

@Serializable
data class RefundPrepaidRequest(
    @SerialName("amount") val amount: String,
    @SerialName("bid") val bid: String = "",
    @SerialName("card_number") val cardNumber: String,
    @SerialName("device_timestamp") val deviceTimestamp: String = "",
    @SerialName("last_balance") val lastBalance: String = "",
    @SerialName("mid") val mid: String = "",
    @SerialName("prev_balance") val prevBalance: String = "",
    @SerialName("reader_date") val readerDate: String = "",
    @SerialName("reff_no") val reffNo: String = "",
    @SerialName("request_timestamp") val requestTimestamp: String = "",
    @SerialName("sam_report") val samReport: String = "",
    @SerialName("tid") val tid: String = "",
)

@Serializable
data class ValidationRequest(
    @SerialName("bin") val bin: String = "",
    @SerialName("card_number") val cardNumber: String = "",
    @SerialName("card_uid") val cardUid: String = "",
    // ── ⭐⭐⭐ IDENTITAS PERANGKAT (WAJIB — bug 401, 19 Des 2026) ────────
    //
    // ⭐ Endpoint `POST /api/v1/card-validation` dilindungi middleware
    // `vendor.device` (`AuthenticateVendorDevice`) yang MEWAJIBKAN:
    //   1. `tid` — kode terminal; terminal harus terdaftar + AKTIF;
    //   2. `username` — login vendor (jejak audit).
    //
    // ⭐⭐⭐ Bukti kegagalan di tablet T2mini (19 Des 2026): reader membaca
    // UID `DBA7FD9F` dengan sukses, request terkirim, tapi server menjawab
    // **HTTP 401 Unauthorized** ⇒ kasir tidak bisa validate kartu sama
    // sekali. Akar masalahnya field di sini tidak pernah ada.
    //
    // ⭐ Bukti probe middleware di server:
    //   `{"card_number":"DBA7FD9F"}`                          -> HTTP 401
    //   `{"card_number":"DBA7FD9F","tid":"pos-...-0051"}`     -> HTTP 401
    //   `{"card_number":..,"tid":"pos-...-0051","username":"kasir01"}` -> HTTP 200
    //
    // ⭐ `TopupInquiryRequest` (top-up) sudah membawa `tid` + `username`
    // ⇒ pola yang benar sudah ada di file yang sama.
    //
    // ⚠️ `mid`/`bid` SENGAJA TIDAK ada di sini: merchant ditentukan server
    // dari mapping terminal (`prepaid_merchant`), bukan dari payload ⇒
    // device tidak bisa memilih merchant tujuan (anti cross-tenant).
    @SerialName("tid") val tid: String = "",
    @SerialName("username") val username: String = "",
)

@Serializable
data class PrepaidBlockListRequest(
    @SerialName("mid") val mid: String,
)

/**
 * ⭐ Registrasi kartu dari device LOKET.
 *
 * ⚠️ `mid` SENGAJA TIDAK ADA di sini: merchant diambil server dari
 *    terminal device (`device.auth`), bukan dari payload ⇒ device tidak
 *    bisa mendaftarkan kartu ke merchant lain (cross-tenant).
 */
@Serializable
data class RegisterCardRequest(
    @SerialName("tid") val tid: String = "",
    @SerialName("card_uid") val cardUid: String = "",
    @SerialName("card_number") val cardNumber: String = "",
    // ⭐⭐⭐ Profil persona kartu (read-back dari kartu fisik).
    //
    // Kenapa wajib dikirim: backend `CardRegistrationService::register()`
    // menyimpan kolom ini, dan `TopupService::assertUsable()` **hanya**
    // memproteksi expiry kalau `card_expirity` terisi ⇒ tanpa tiga field ini
    // proteksi expiry di server **tidak aktif**.
    //
    // ⚠️ Semua field opsional & default kosong ⇒ request lama tetap kompatibel.
    @SerialName("reg_db") val regDb: String = "",
    @SerialName("card_type") val cardType: Int? = null,
    // Format `Y-m-d` (backend mem-parse dengan Carbon::parse → format Y-m-d).
    @SerialName("card_expirity") val cardExpirity: String = "",
)

// ── response ───────────────────────────────────────────────────────────────

@Serializable
data class DataTopupAmountList(
    @SerialName("amounts") val amounts: List<Int> = emptyList(),
)

@Serializable
data class DataTopupInquiry(
    @SerialName("approval_code") val approvalCode: String = "",
    @SerialName("card_number") val cardNumber: String = "",
    @SerialName("topup_amount") val topupAmount: String = "",
    @SerialName("prev_balance") val prevBalance: String = "",
    @SerialName("reff_no") val reffNo: String = "",
)

@Serializable
data class DataTopupConfirm(
    @SerialName("approval_code") val approvalCode: String = "",
    @SerialName("card_number") val cardNumber: String = "",
    @SerialName("topup_amount") val topupAmount: String = "",
    @SerialName("last_balance") val lastBalance: String = "",
    @SerialName("prev_balance") val prevBalance: String = "",
    @SerialName("reff_no") val reffNo: String = "",
)

@Serializable
data class DataDeductPrepaid(
    @SerialName("card_number") val cardNumber: String = "",
    @SerialName("deduct_amount") val deductAmount: String = "",
    @SerialName("last_balance") val lastBalance: String = "",
    @SerialName("prev_balance") val prevBalance: String = "",
    @SerialName("reff_no") val reffNo: String = "",
)

@Serializable
data class DataRefundPrepaid(
    @SerialName("amounts") val amounts: List<Int> = emptyList(),
)

@Serializable
data class DataBlockList(
    @SerialName("block_list") val blockList: List<String> = emptyList(),
)

/**
 * ⭐ Hasil registrasi kartu di server.
 *
 * `is_exists` = true ⇒ kartu sudah terdaftar ⇒ validasi berikutnya
 * mengizinkan transaksi.
 */
@Serializable
data class RegisterCardData(
    @SerialName("card_number") val cardNumber: String = "",
    @SerialName("card_uid") val cardUid: String = "",
    @SerialName("is_exists") val isExists: Boolean = false,
    @SerialName("status") val status: String = "",
    @SerialName("balance") val balance: String = "",
    @SerialName("registered_at") val registeredAt: String = "",
)

@Serializable
data class ValidationCardData(
    @SerialName("bin") val bin: String = "",
    @SerialName("card_expirity_epoch") val cardExpirityEpoch: String = "",
    @SerialName("card_extend_expirity") val cardExtendExpirity: String = "",
    @SerialName("card_number") val cardNumber: String = "",
    @SerialName("card_uid") val cardUid: String = "",
    /**
     * ⭐ Saldo prepaid kartu (sumber: `cards.balance_cached`).
     *
     * Dibaca LOKET untuk panel "Saldo:". Field ini eksplisit supaya tidak
     * lagi tercampur dengan "deposit sewa" (kolom DB `cards.deposit_amount`,
     * selalu 0 untuk kartu prepaid).
     */
    @SerialName("card_balance") val cardBalance: String = "",
    /**
     * ⚠️ Field warisan vendor — isinya **saldo prepaid** (bukan deposit sewa).
     *
     * Backend sudah mengisinya dari `balance_cached`. Jangan dipakai untuk
     * "deposit sewa" — itu kolom DB `cards.deposit_amount` (0).
     */
    @SerialName("card_deposit_amount") val cardDepositAmount: String = "",
    @SerialName("is_block") val isBlock: Boolean = false,
    @SerialName("is_exists") val isExists: Boolean = false,
    @SerialName("is_suspect") val isSuspect: Boolean = false,
)

// ── KARTU UNTUK DEVICE GATE (server-authoritative) ─────────────────────────

/**
 * ⭐⭐⭐ DTO endpoint kartu Gate — arsitektur kartu token UID (K-C).
 *
 * ⭐ Kontrak: prefix `dolan/v1` ⇒ envelope `DolanResponse`
 *   (`response.code`, HTTP 200 untuk error bisnis).
 *
 * ⭐ Device Gate **TIDAK** menulis kartu lagi. Alurnya:
 *   tap → baca UID → POST deduct ke server → palang (kalau `may_open_barrier`).
 */
@Serializable
data class GateCardInquiryRequest(
    @SerialName("card_uid") val cardUid: String,
    @SerialName("tid") val tid: String = "",
    /**
     * ⭐⭐⭐ Kode terminal/gerbang — WAJIB diisi (30 Des 2026).
     *
     * Backend `AuthenticateDevice::resolveTerminalCode()` membaca
     * `terminal` → `gate_id` → `terminal_code` → `tid`. Tanpa field ini
     * (dan `tid` pun kosong) ⇒ terminal code = null ⇒
     * `deviceTokenCandidates()` tidak bisa menyempitkan kredensial ⇒
     * server harus **bcrypt-check semua kredensial** (±11 kandidat, ±17 detik!)
     * dan berisiko resolve ke device lain.
     *
     * Bukti: `ticket/inquiry` (QR) sudah kirim `terminal` ⇒ cepat & tepat;
     * `card/inquiry|deduct|rollback` tidak ⇒ lambat & ambigu.
     */
    @SerialName("terminal") val terminal: String = "",
    /** ⭐⭐⭐ SN device — penyempit kedua (sama dengan `terminal`). */
    @SerialName("sn") val sn: String = "",
)

@Serializable
data class GateCardDeductRequest(
    @SerialName("card_uid") val cardUid: String,
    @SerialName("reff_no") val reffNo: String,
    /** ⭐⭐⭐ Kode terminal — WAJIB (lihat [GateCardInquiryRequest.terminal]). */
    @SerialName("terminal") val terminal: String = "",
    /** ⭐⭐⭐ SN device — WAJIB (lihat [GateCardInquiryRequest.sn]). */
    @SerialName("sn") val sn: String = "",
    /**
     * ⭐ Sesi tap. Device mengirim ulang `session_id` yang SAMA kalau
     * retry ⇒ server memperlakukannya sebagai replay (bukan tap ganda).
     */
    @SerialName("session_id") val sessionId: String = "",
    @SerialName("tid") val tid: String = "",
)

@Serializable
data class GateCardRollbackRequest(
    @SerialName("card_uid") val cardUid: String,
    @SerialName("reff_no") val reffNo: String,
    /** ⭐⭐⭐ Kode terminal — WAJIB (lihat [GateCardInquiryRequest.terminal]). */
    @SerialName("terminal") val terminal: String = "",
    /** ⭐⭐⭐ SN device — WAJIB (lihat [GateCardInquiryRequest.sn]). */
    @SerialName("sn") val sn: String = "",
    @SerialName("session_id") val sessionId: String = "",
    @SerialName("tid") val tid: String = "",
)

@Serializable
data class GateCardData(
    @SerialName("card_id") val cardId: Int = 0,
    @SerialName("card_uid") val cardUid: String = "",
    @SerialName("card_number") val cardNumber: String? = null,
    @SerialName("kode_gate") val kodeGate: Int = 0,
    @SerialName("balance_before") val balanceBefore: Int = 0,
    @SerialName("balance_after") val balanceAfter: Int = 0,
    @SerialName("fee") val fee: Int = 0,
    /** Hanya ada di `inquiry`. */
    @SerialName("sufficient") val sufficient: Boolean = false,
    /** `null` kalau `fee <= 0` atau saldo negatif (backend `GateScope::remainingQuota`). */
    @SerialName("quota_remaining") val quotaRemaining: Int? = null,
    /**
     * ⭐⭐ Izin buka palang. HANYA `true` kalau server SUDAH memotong saldo.
     * `false` ⇒ palang TIDAK boleh dibuka (fail-closed K-A1).
     */
    @SerialName("may_open_barrier") val mayOpenBarrier: Boolean = false,
    @SerialName("session_id") val sessionId: String = "",
    @SerialName("reff_no") val reffNo: String = "",
)
