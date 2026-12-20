package id.mdd.ticketing.shared.api

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.net.UnknownHostException

/**
 * ⭐ F8.3 — Pesan error lisensi harus TERLIHAT di aplikasi.
 *
 * ⭐ Premis: server menolak top-up dengan HTTP 403 + envelope
 *   `{ "response": { "code": 403, "message": "Lisensi belum diaktivasi. ..." } }`
 *   ketika lisensi kedaluwarsa / belum di-redeem.
 *
 * ⭐ SEBELUM perbaikan: `LoketRepository.call{}` menangkap semua exception
 *   ⇒ HttpException jadi "Tidak bisa menghubungi server: HTTP 403" —
 *   PESAN MENYESATTKAN (operator mengira server mati, padahal lisensi habis).
 *
 * ⭐ Test ini menguji kode produksi (`ApiErrorMapper`), bukan replikanya.
 */
class ApiErrorMapperTest {

    private fun httpException(code: Int, body: String?): HttpException {
        val raw = body.orEmpty().toResponseBody("application/json".toMediaType())
        val response = Response.error<Any>(
            raw,
            okhttp3.Response.Builder()
                .code(code)
                .message("HTTP $code")
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .request(okhttp3.Request.Builder().url("http://localhost/").build())
                .build(),
        )
        return HttpException(response)
    }

    @Test
    fun `pesan lisensi dari server ditampilkan utuh`() {
        val body = """
            {"data":null,"response":{"code":403,"message":"Lisensi belum diaktivasi. Hubungi vendor untuk kode aktivasi."}}
        """.trimIndent()

        val msg = ApiErrorMapper.messageFor(httpException(403, body))

        assertEquals("Lisensi belum diaktivasi. Hubungi vendor untuk kode aktivasi.", msg)
        assertTrue("pesan harus menyebut lisensi", msg.contains("Lisensi", ignoreCase = true))
    }

    @Test
    fun `pesan lisensi kedaluwarsa ditampilkan utuh`() {
        val body = """
            {"data":null,"response":{"code":403,"message":"Lisensi kedaluwarsa. Transaksi dan top-up dinonaktifkan."}}
        """.trimIndent()

        val msg = ApiErrorMapper.messageFor(httpException(403, body))

        assertTrue(msg.contains("kedaluwarsa", ignoreCase = true))
        assertFalse(
            "tidak boleh jatuh ke pesan 'tidak bisa menghubungi server'",
            msg.contains("tidak bisa menghubungi server", ignoreCase = true),
        )
    }

    @Test
    fun `http 403 tanpa body tetap dapat pesan yang berguna`() {
        val msg = ApiErrorMapper.messageFor(httpException(403, null))

        assertTrue(msg.contains("403"))
        assertFalse(
            "tidak boleh jatuh ke pesan 'tidak bisa menghubungi server'",
            msg.contains("tidak bisa menghubungkan server", ignoreCase = true),
        )
    }

    @Test
    fun `http 401 ditampilkan sebagai masalah pairing bukan koneksi`() {
        val msg = ApiErrorMapper.messageFor(httpException(401, null))

        assertTrue(msg.contains("401"))
        assertTrue(msg.contains("pairing", ignoreCase = true))
    }

    @Test
    fun `koneksi mati tetap memakai pesan tidak bisa menghubungi server`() {
        val msg = ApiErrorMapper.messageFor(UnknownHostException("host tidak ditemukan"))

        assertTrue(msg.contains("Tidak bisa menghubungi server"))
    }

    @Test
    fun `body json rusak tidak membuat crash`() {
        val msg = ApiErrorMapper.messageFor(httpException(500, "<html>bukan json</html>"))

        assertTrue(msg.contains("500"))
    }
}
