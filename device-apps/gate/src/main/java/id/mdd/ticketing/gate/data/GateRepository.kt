package id.mdd.ticketing.gate.data

import id.mdd.ticketing.shared.gate.GateApi
import id.mdd.ticketing.shared.api.ApiErrorMapper
import id.mdd.ticketing.shared.gate.GateBarrierEventData
import id.mdd.ticketing.shared.gate.GateBarrierEventRequest
import id.mdd.ticketing.shared.gate.GateDiagnosticsData
import id.mdd.ticketing.shared.gate.GateDiagnosticsRequest
import id.mdd.ticketing.shared.gate.GateCode
import id.mdd.ticketing.shared.gate.GateSyncData
import id.mdd.ticketing.shared.gate.GateSyncRequest
import id.mdd.ticketing.shared.gate.TicketRequest
import id.mdd.ticketing.shared.gate.TicketData

/**
 * ⭐ Hasil pemanggilan API gerbang.
 */
sealed interface GateResult<out T> {
    data class Success<T>(val data: T) : GateResult<T>
    data class Failure(val code: Int, val message: String) : GateResult<Nothing>
}

/**
 * ⭐ Repository gerbang — membungkus [GateApi] jadi hasil domain.
 *
 * ⭐ Semua error bisnis (601 expired, 602 used, 404 not found) DATANG dari
 * server sebagai HTTP 200 + `response.code`; kegagalan jaringan/exception
 * dikembalikan sebagai kode 600.
 */
class GateRepository(private val api: GateApi) {

    /** Validasi tiket (WAJIB sebelum redeem). */
    suspend fun inquiry(ticketNo: String, terminal: String): GateResult<TicketData> =
        call { api.inquiry(TicketRequest(ticketNo = ticketNo, terminal = terminal)) }

    /** Tukar tiket jadi akses. */
    suspend fun redeem(ticketNo: String, terminal: String): GateResult<TicketData> =
        call { api.redeem(TicketRequest(ticketNo = ticketNo, terminal = terminal)) }

    /** Catat keluar gerbang. */
    suspend fun exit(ticketNo: String, terminal: String): GateResult<TicketData> =
        call { api.exit(TicketRequest(ticketNo = ticketNo, terminal = terminal)) }

    /**
     * ⭐⭐ Master data gerbang + **harga produk** (`product_price`).
     *
     * Dipakai untuk memperbarui cache harga gate ⇒ jalur tap-kartu tetap
     * bisa jalan saat offline (palang tidak boleh menunggu server).
     */
    suspend fun sync(request: GateSyncRequest): GateResult<GateSyncData> =
        call { api.sync(request) }

    /**
     * ⭐⭐⭐ Catat peristiwa palang di server (P3.4 — 28 Des 2026).
     *
     * Dipakai untuk **buka manual** (operator) & **tes palang** (teknisi) —
     * dua-duanya membuka palang tanpa potong saldo, jadi harus ada jejak
     * di server (siapa, gerbang mana, jam berapa, berhasil atau tidak).
     *
     * ⭐ Endpoint ini **tidak pernah** menjadi izin buka palang — palang
     *   tetap hanya boleh terbuka karena `dolan/v1/card/deduct`.
     */
    suspend fun barrierEvent(
        terminal: String,
        event: String,
        ok: Boolean,
    ): GateResult<GateBarrierEventData> =
        call {
            api.barrierEvent(
                GateBarrierEventRequest(terminal = terminal, event = event, ok = ok),
            )
        }

    /**
     * ⭐⭐⭐ Kirim laporan diagnosa perangkat ke server (30 Des 2026).
     *
     * ⭐ Kanal ini menggantikan kebutuhan ADB/USB pada Gate asli: laporan
     *   apa yang terjadi di port serial dikirim langsung dari app.
     */
    suspend fun sendDiagnostics(
        report: String,
        kind: String = "diagnostics",
    ): GateResult<GateDiagnosticsData> =
        call {
            // ⭐⭐⭐ `terminal` & `sn` SENGAJA DIKOSONGKAN.
            //
            // Middleware `device.auth` memvalidasi: kalau payload `sn` atau
            // `terminal` diisi dan TIDAK sama dengan kredensial device ⇒ 401
            // (fail-closed). Kalau dikosongkan ⇒ server ambil keduanya dari
            // kredensial yang sudah terautentikasi ⇒ paling aman anti
            // cross-tenant, dan tidak pernah 401 karena alasan identitas.
            api.diagnostics(
                GateDiagnosticsRequest(report = report, kind = kind),
            )
        }

    private suspend fun <T> call(
        block: suspend () -> id.mdd.ticketing.shared.api.ApiEnvelope<T>,
    ): GateResult<T> {
        val envelope = try {
            block()
        } catch (e: Exception) {
            // ⭐ F8.3 — HTTP error (mis. 403 lisensi) menampilkan pesan dari
            //   server, BUKAN "Tidak bisa menghubungi server" (menyesatkan:
            //   server-nya hidup, masalahnya lisensi kedaluwarsa).
            return GateResult.Failure(
                GateCode.GENERAL_ERROR,
                ApiErrorMapper.messageFor(e),
            )
        }

        val code = envelope.response?.code ?: GateCode.GENERAL_ERROR
        val message = envelope.response?.message.orEmpty()

        if (code != GateCode.OK) {
            return GateResult.Failure(code, message)
        }

        val data = envelope.data
            ?: return GateResult.Failure(GateCode.GENERAL_ERROR, "Respons server tidak memuat data")

        return GateResult.Success(data)
    }
}
