package id.mdd.ticketing.shared.api

import kotlinx.serialization.json.Json
import retrofit2.HttpException

/**
 * ⭐ F8.3 — Pemetaan error HTTP menjadi pesan yang bisa dibaca operator.
 *
 * ⭐ Premis: server menolak transaksi monetary dengan HTTP 403 + envelope
 * ```
 * { "data": null, "response": { "code": 403, "message": "Lisensi belum diaktivasi. ..." } }
 * ```
 * ketika lisensi kedaluwarsa / belum di-redeem.
 *
 * ⭐ Tanpa mapper ini, `HttpException` tertangkap sebagai exception umum dan
 *   operator melihat "Tidak bisa menghubungi server" — padahal server hidup
 *   dan masalahnya lisensi. Ini kelas bug yang pernah dikeluhkan user.
 *
 * ⭐ Kontrak:
 *  - [IOException] / masalah koneksi ⇒ "Tidak bisa menghubungi server" (akurat).
 *  - [HttpException] dengan body envelope ⇒ pesan asli dari server ditampilkan.
 *  - [HttpException] tanpa body ⇒ pesan informatif per kode HTTP.
 */
object ApiErrorMapper {

    private val json = Json { ignoreUnknownKeys = true }

    /** Pesan default per HTTP status, dipakai saat server tidak mengirim body. */
    fun fallbackMessage(httpCode: Int): String = when (httpCode) {
        401 -> "Server menolak permintaan perangkat (HTTP 401). Periksa pairing device."
        403 -> "Lisensi ditolak server (HTTP 403). Hubungi vendor untuk kode aktivasi."
        404 -> "Endpoint tidak ditemukan (HTTP 404). Periksa Base URL."
        409 -> "Konflik data (HTTP 409). Muat ulang lalu coba lagi."
        422 -> "Data tidak valid (HTTP 422)."
        429 -> "Terlalu banyak percobaan. Tunggu sebentar lalu coba lagi."
        in 500..599 -> "Server mengalami gangguan (HTTP $httpCode). Coba lagi beberapa saat."
        else -> "Server menolak permintaan (HTTP $httpCode)."
    }

    /**
     * Ambil pesan dari body error server.
     * Mengembalikan null bila body kosong atau tidak bisa diparse.
     */
    fun messageFromBody(rawBody: String?): String? {
        if (rawBody.isNullOrBlank()) return null
        return runCatching {
            json.decodeFromString<ApiEnvelope<Unit>>(rawBody).response?.message
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /**
     * Petakan [Throwable] menjadi pesan untuk ditampilkan ke operator.
     */
    fun messageFor(throwable: Throwable): String = when (throwable) {
        is HttpException -> {
            val raw = runCatching { throwable.response()?.errorBody()?.string() }.getOrNull()
            messageFromBody(raw) ?: fallbackMessage(throwable.code())
        }
        else -> "Tidak bisa menghubungi server: " +
            (throwable.message ?: throwable::class.java.simpleName)
    }
}
