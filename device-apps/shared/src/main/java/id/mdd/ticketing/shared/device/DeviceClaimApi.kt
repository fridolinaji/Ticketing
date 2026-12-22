package id.mdd.ticketing.shared.device

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.network.ApiClientFactory
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.POST
import java.io.IOException

/**
 * ⭐⭐⭐ Endpoint CLAIM (P-A) — design doc 22 Des 2026.
 *
 * Device cukup mengirim **KODE TERMINAL + KODE PAIRING**.
 * `kode_gate` ditentukan server dari mapping `gate_sectors`
 * (fail-closed kalau ambigu) ⇒ operator tak perlu mencari nomor gerbang.
 *
 * ⚠️ Beda dari `pairing` (LAMA):
 *   - `pairing` butuh `kode_gate` dari operator & pairing code 6 digit.
 *   - `claim`   butuh Kode Terminal + pairing code 8 karakter (ATAU 6 digit
 *     legacy, supaya device lapangan tetap bisa).
 */

/** Request endpoint claim (P-A) — device tidak perlu tahu kode_gate. */
@Serializable
data class ClaimRequest(
    @SerialName("terminal_code") val terminalCode: String,
    @SerialName("code") val code: String,
    @SerialName("sn") val sn: String,
)

/** Credential device hasil claim. */
@Serializable
data class ClaimCredentials(
    @SerialName("terminal_code") val terminalCode: String,
    @SerialName("device_token") val deviceToken: String,
    @SerialName("shared_key_hex") val sharedKeyHex: String,
    @SerialName("sn") val sn: String,
    @SerialName("kode_gate") val kodeGate: Int,
    @SerialName("mid") val mid: String,
)

/** Endpoint tanpa `/api`; sesuai `backend/routes/gate.php`. */
interface DeviceClaimApi {
    @POST("dolan/v1/device/claim")
    suspend fun claim(@Body body: ClaimRequest): ApiEnvelope<ClaimCredentials>
}

fun interface ClaimApiFactory {
    fun create(baseUrl: String): DeviceClaimApi
}

sealed interface ClaimOutcome {
    data class Success(val credentials: ClaimCredentials) : ClaimOutcome
    data class Failure(val message: String) : ClaimOutcome
}

/**
 * ⭐ Client untuk proses claim (P-A).
 *
 * Pola validasi & pesan error **salin persis** dari
 * `DevicePairingClient.pair()` — sudah terbukti di lapangan.
 */
class DeviceClaimClient(
    private val apiFactory: ClaimApiFactory = ClaimApiFactory { baseUrl ->
        val retrofit: Retrofit = ApiClientFactory.retrofit(
            baseUrl = baseUrl,
            client = ApiClientFactory.okHttp(tokenProvider = { "" }),
        )
        retrofit.create(DeviceClaimApi::class.java)
    },
    /**
     * ⭐ Context aplikasi (opsional).
     *
     * Bila diisi, client memakai CA internal yang dibundel di APK
     * (`ticketing-ca.crt`) ⇒ HTTPS ke server klien jalan di tablet tanpa
     * harus install CA user (yang gagal di Android 7.1+).
     */
    private val context: android.content.Context? = null,
) {
    /** Client dengan CA internal bila `context` tersedia. */
    private fun apiFor(baseUrl: String): DeviceClaimApi {
        if (context == null) {
            return apiFactory.create(baseUrl)
        }
        val retrofit: Retrofit = ApiClientFactory.retrofit(
            baseUrl = baseUrl,
            client = ApiClientFactory.okHttp(tokenProvider = { "" }, context = context),
        )
        return retrofit.create(DeviceClaimApi::class.java)
    }

    suspend fun claim(
        baseUrl: String,
        terminalCode: String,
        code: String,
        sn: String,
    ): ClaimOutcome {
        val normalizedBaseUrl = baseUrl.trim()
        val normalizedTerminal = terminalCode.trim()
        val normalizedCode = code.trim()

        if (normalizedBaseUrl.isBlank() || !normalizedBaseUrl.endsWith('/')) {
            return ClaimOutcome.Failure("Base URL harus diakhiri dengan '/'.")
        }
        if (!normalizedBaseUrl.startsWith("http://") && !normalizedBaseUrl.startsWith("https://")) {
            return ClaimOutcome.Failure("Base URL harus memakai http:// atau https://.")
        }
        if (normalizedTerminal.isBlank()) {
            return ClaimOutcome.Failure("Kode terminal wajib diisi.")
        }
        // ⭐ 6 digit (LAMA) atau 8 karakter (BARU) — device lapangan
        //   yang masih pakai kode 6 digit tidak boleh ikut mati.
        if (!normalizedCode.matches(Regex("^(\\d{6}|[A-Za-z0-9]{8})$"))) {
            return ClaimOutcome.Failure("Kode pairing harus 6 digit atau 8 karakter.")
        }
        if (sn.isBlank()) {
            return ClaimOutcome.Failure("Identitas device tidak tersedia. Coba mulai ulang aplikasi.")
        }

        return try {
            val envelope = apiFor(normalizedBaseUrl).claim(
                ClaimRequest(
                    terminalCode = normalizedTerminal,
                    code = normalizedCode,
                    sn = sn.trim(),
                ),
            )

            val response = envelope.response
            if (response?.code != 200) {
                ClaimOutcome.Failure(
                    response?.message?.takeIf(String::isNotBlank)
                        ?: "Kode pairing salah atau kedaluwarsa.",
                )
            } else {
                val credentials = envelope.data
                when {
                    credentials == null -> ClaimOutcome.Failure("Server tidak mengirim kredensial pairing.")
                    // ⭐ Device TIDAK mengirim kode_gate ⇒ cukup pastikan > 0.
                    credentials.kodeGate <= 0 -> ClaimOutcome.Failure("Server tidak mengirim kode gate yang valid.")
                    credentials.terminalCode.isBlank() -> ClaimOutcome.Failure("Server tidak mengirim kode terminal.")
                    credentials.mid.isBlank() -> ClaimOutcome.Failure("Server tidak mengirim kode merchant.")
                    credentials.deviceToken.length != 40 -> ClaimOutcome.Failure("Token device dari server tidak valid.")
                    !credentials.sharedKeyHex.matches(Regex("^[0-9A-Fa-f]{48}$")) ->
                        ClaimOutcome.Failure("Shared key dari server tidak valid.")
                    credentials.sn.isBlank() -> ClaimOutcome.Failure("Server tidak mengirim identitas device.")
                    else -> ClaimOutcome.Success(credentials)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            ClaimOutcome.Failure("Tidak bisa menghubungi server: ${e.message ?: "koneksi gagal"}")
        } catch (e: HttpException) {
            if (e.code() == 429) {
                ClaimOutcome.Failure("Terlalu banyak percobaan. Tunggu sebentar lalu coba lagi.")
            } else {
                ClaimOutcome.Failure("Server menolak pairing (HTTP ${e.code()}). Periksa URL dan koneksi.")
            }
        } catch (e: IllegalArgumentException) {
            ClaimOutcome.Failure(e.message ?: "Base URL tidak valid.")
        } catch (e: Exception) {
            ClaimOutcome.Failure("Pairing gagal: ${e.message ?: e::class.java.simpleName}")
        }
    }
}
