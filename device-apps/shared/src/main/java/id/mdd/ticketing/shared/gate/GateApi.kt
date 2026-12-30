package id.mdd.ticketing.shared.gate

import id.mdd.ticketing.shared.api.ApiEnvelope
import retrofit2.http.Body
import retrofit2.http.POST

/**
 * ⭐ API Gate — padanan persis `backend/routes/gate.php`.
 *
 * ⭐ Semua endpoint memakai middleware `device.auth` + `throttle:device`.
 * ⭐ Path TIDAK berawalan `/api`.
 */
interface GateApi {

    /** Validasi tiket sebelum redeem. */
    @POST("dolan/v1/ticket/inquiry")
    suspend fun inquiry(@Body body: TicketRequest): ApiEnvelope<TicketData>

    /** Tukar tiket jadi akses wahana. Atomic — scan kedua ditolak (602). */
    @POST("dolan/v1/ticket/redeem")
    suspend fun redeem(@Body body: TicketRequest): ApiEnvelope<TicketData>

    /** Catat keluar gerbang. */
    @POST("dolan/v1/ticket/exit")
    suspend fun exit(@Body body: TicketRequest): ApiEnvelope<TicketData>

    /** Master data gerbang + produk + harga + QRIS + debug token. */
    @POST("dolan/v1/gate/sync")
    suspend fun sync(@Body body: GateSyncRequest): ApiEnvelope<GateSyncData>

    /** Key ceremony: dapat debug certificate untuk device. */
    @POST("dolan/v1/key-ceremony")
    suspend fun keyCeremony(@Body body: KeyCeremonyRequest): ApiEnvelope<KeyCeremonyData>

    /** Catat transaksi kartu di gerbang. */
    @POST("gate/transaction")
    suspend fun transaction(@Body body: GateTransactionRequest): ApiEnvelope<Map<String, String>>

    /**
     * ⭐⭐⭐ Catat peristiwa palang (P3.4 — 28 Des 2026).
     *
     * Endpoint ini **HANYA mencatat** (buka manual / tes palang) — TIDAK
     * memberi izin buka palang. Izin tetap dari `dolan/v1/card/deduct`
     * (`may_open_barrier`).
     */
    @POST("dolan/v1/gate/barrier-event")
    suspend fun barrierEvent(@Body body: GateBarrierEventRequest): ApiEnvelope<GateBarrierEventData>

    /**
     * ⭐⭐⭐ Kirim laporan diagnosa perangkat ke server (30 Des 2026).
     *
     * ⭐ Dipakai saat Gate asli tidak bisa diakses via ADB/USB ⇒ app
     * diagnosa dirinya sendiri lalu melaporkannya lewat kanal ini.
     */
    @POST("dolan/v1/gate/diagnostics")
    suspend fun diagnostics(@Body body: GateDiagnosticsRequest): ApiEnvelope<GateDiagnosticsData>
}
