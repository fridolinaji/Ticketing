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

/** Request endpoint pairing Opsi A. */
@Serializable
data class PairingRequest(
    @SerialName("base_url") val baseUrl: String,
    @SerialName("kode_gate") val kodeGate: Int,
    @SerialName("code") val code: String,
    @SerialName("sn") val sn: String,
)

/** Credential device yang dikirim server setelah kode pairing valid. */
@Serializable
data class PairingCredentials(
    @SerialName("terminal_code") val terminalCode: String,
    @SerialName("device_token") val deviceToken: String,
    @SerialName("shared_key_hex") val sharedKeyHex: String,
    @SerialName("sn") val sn: String,
    @SerialName("kode_gate") val kodeGate: Int,
    /** Merchant code (`mid`) yang dipakai request top-up/deduct. */
    @SerialName("mid") val mid: String,
)

/** Endpoint tanpa `/api`; sesuai `backend/routes/gate.php`. */
interface DevicePairingApi {
    @POST("dolan/v1/device/pairing")
    suspend fun pair(@Body body: PairingRequest): ApiEnvelope<PairingCredentials>
}

fun interface PairingApiFactory {
    fun create(baseUrl: String): DevicePairingApi
}

sealed interface PairingOutcome {
    data class Success(val credentials: PairingCredentials) : PairingOutcome
    data class Failure(val message: String) : PairingOutcome
}

/**
 * Client untuk proses pairing.
 *
 * API pairing memang belum menggunakan device token. Client dibangun tanpa
 * `X-Device-Token`; autentikasi dilakukan dengan kode pairing sekali pakai.
 */
class DevicePairingClient(
    private val apiFactory: PairingApiFactory = PairingApiFactory { baseUrl ->
        val retrofit: Retrofit = ApiClientFactory.retrofit(
            baseUrl = baseUrl,
            client = ApiClientFactory.okHttp(tokenProvider = { "" }),
        )
        retrofit.create(DevicePairingApi::class.java)
    },
    /**
     * ⭐ Context aplikasi (opsional).
     *
     * Bila diisi, client pairing memakai CA internal yang dibundel di
     * `assets/ticketing-ca.crt` ⇒ pairing ke server klien memakai HTTPS
     * dengan sertifikatCA internal. Tanpa context, pairing ke server
     * ber-CA internal akan gagal dengan `CertPathValidatorException`
     * (CA user tidak bisa di-install di tablet Android 7.1).
     */
    private val context: android.content.Context? = null,
) {
    /** Client dengan CA internal bila `context` tersedia. */
    private fun apiFor(baseUrl: String): DevicePairingApi {
        // Context null ⇒ pakai factory yang diinjeksi (defaultnya tanpa CA,
        // dipakai unit test dengan fake API).
        if (context == null) {
            return apiFactory.create(baseUrl)
        }
        val retrofit: Retrofit = ApiClientFactory.retrofit(
            baseUrl = baseUrl,
            client = ApiClientFactory.okHttp(tokenProvider = { "" }, context = context),
        )
        return retrofit.create(DevicePairingApi::class.java)
    }
    suspend fun pair(
        baseUrl: String,
        kodeGate: Int,
        code: String,
        sn: String,
    ): PairingOutcome {
        val normalizedBaseUrl = baseUrl.trim()
        val normalizedCode = code.trim()

        if (normalizedBaseUrl.isBlank() || !normalizedBaseUrl.endsWith('/')) {
            return PairingOutcome.Failure("Base URL harus diakhiri dengan '/'.")
        }
        if (!normalizedBaseUrl.startsWith("http://") && !normalizedBaseUrl.startsWith("https://")) {
            return PairingOutcome.Failure("Base URL harus memakai http:// atau https://.")
        }
        if (kodeGate < 1) {
            return PairingOutcome.Failure("Kode Gate harus lebih besar dari 0.")
        }
        if (!normalizedCode.matches(Regex("^\\d{6}$"))) {
            return PairingOutcome.Failure("Kode pairing harus 6 digit angka.")
        }
        if (sn.isBlank()) {
            return PairingOutcome.Failure("Identitas device tidak tersedia. Coba mulai ulang aplikasi.")
        }

        return try {
            val envelope = apiFor(normalizedBaseUrl).pair(
                PairingRequest(
                    baseUrl = normalizedBaseUrl,
                    kodeGate = kodeGate,
                    code = normalizedCode,
                    sn = sn,
                ),
            )

            val response = envelope.response
            if (response?.code != 200) {
                PairingOutcome.Failure(
                    response?.message?.takeIf(String::isNotBlank) ?: "Kode pairing salah atau kedaluwarsa.",
                )
            } else {
                val credentials = envelope.data
                when {
                    credentials == null -> PairingOutcome.Failure("Server tidak mengirim kredensial pairing.")
                    credentials.kodeGate != kodeGate -> PairingOutcome.Failure("Kode Gate dari server tidak cocok.")
                    credentials.terminalCode.isBlank() -> PairingOutcome.Failure("Server tidak mengirim kode terminal.")
                    credentials.mid.isBlank() -> PairingOutcome.Failure("Server tidak mengirim kode merchant.")
                    credentials.deviceToken.length != 40 -> PairingOutcome.Failure("Token device dari server tidak valid.")
                    !credentials.sharedKeyHex.matches(Regex("^[0-9A-Fa-f]{48}$")) ->
                        PairingOutcome.Failure("Shared key dari server tidak valid.")
                    credentials.sn.isBlank() -> PairingOutcome.Failure("Server tidak mengirim identitas device.")
                    else -> PairingOutcome.Success(credentials)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            PairingOutcome.Failure("Tidak bisa menghubungi server: ${e.message ?: "koneksi gagal"}")
        } catch (e: HttpException) {
            if (e.code() == 429) {
                PairingOutcome.Failure("Terlalu banyak percobaan. Tunggu sebentar lalu coba lagi.")
            } else {
                PairingOutcome.Failure("Server menolak pairing (HTTP ${e.code()}). Periksa URL dan koneksi.")
            }
        } catch (e: IllegalArgumentException) {
            PairingOutcome.Failure(e.message ?: "Base URL tidak valid.")
        } catch (e: Exception) {
            PairingOutcome.Failure("Pairing gagal: ${e.message ?: e::class.java.simpleName}")
        }
    }
}

/** Gabungkan hasil pairing dengan settings lama tanpa menghapus konfigurasi lokal. */
fun PairingCredentials.toDeviceSettings(
    baseUrl: String,
    previous: DeviceSettings,
): DeviceSettings = previous.copy(
    baseUrl = baseUrl.trim(),
    mid = mid,
    tid = terminalCode,
    deviceToken = deviceToken,
    sn = sn,
    sharedKeyHex = sharedKeyHex.uppercase(),
)

/**
 * ⭐ Peta kredensial CLAIM (P-A) → `DeviceSettings` (22 Des 2026, Task 3.2).
 *
 * Sama seperti `PairingCredentials.toDeviceSettings`, tapi untuk
 * `ClaimCredentials` dari endpoint `/dolan/v1/device/claim`.
 *
 * ⭐ `kode_gate` TIDAK disimpan di `DeviceSettings` — runtime device
 *   mengambilnya dari server saat sync (`GateApi.sync`).
 */
fun ClaimCredentials.toDeviceSettings(
    baseUrl: String,
    previous: DeviceSettings,
): DeviceSettings = previous.copy(
    // ⭐ Base URL WAJIB berakhir `/` (kontrak ApiClientFactory.retrofit).
    baseUrl = baseUrl.trim().let { if (it.endsWith('/')) it else "$it/" },
    mid = mid,
    tid = terminalCode,
    deviceToken = deviceToken,
    sn = sn,
    sharedKeyHex = sharedKeyHex.uppercase(),
)
