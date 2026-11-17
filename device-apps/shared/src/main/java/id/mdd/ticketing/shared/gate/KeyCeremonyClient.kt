package id.mdd.ticketing.shared.gate

import id.mdd.ticketing.shared.crypto.TripleDes
import java.security.MessageDigest

/**
 * ⭐ Client key ceremony (F6.5).
 *
 * Server: `POST /dolan/v1/key-ceremony` (`backend/routes/gate.php`).
 *
 * ─────────────────────────────────────────────────────────────────────────
 * ⭐ KONSEP KEY CEREMONY (terverifikasi dari disassembly native)
 * ─────────────────────────────────────────────────────────────────────────
 * `libnative-lib.so`:
 * ```
 *  setRandom(seed)   -> menyimpan 24 byte seed APA ADANYA (bukan PRNG!)
 *  getKeyJNI()      -> mengembalikan 24 byte itu = KUNCI 3DES
 *  getDataJNI()     -> plaintext yang dienkripsi
 *  getStoredRandom()-> 24 byte seed tersimpan
 * ```
 * `setRandom("0123456789AB0123456789AB")` = **24 byte = panjang kunci 3DES**.
 *
 * ⇒ Kunci debug certificate = "random" yang disimpan device.
 *
 * ⚠️ **IV DETERMINISTIK (WAJIB):**
 * Server semula memakai IV acak ⇒ device **tidak mungkin** mendekripsi
 * `debug_response`. Karena kedua sisi memakai kunci yang sama, IV diturunkan
 * dari kunci:
 * ```
 *  IV = SHA-256(key || "ticketing-debug-iv-v1")[0..8]
 * ```
 * Rumus ini harus IDENTIK dengan `DebugCertificate::deriveIv()` (PHP).
 * ⭐ Ini kontrak KITA (APK baru), jadi bebas ditetapkan selama kedua sisi sama.
 */
class KeyCeremonyClient(
    private val api: GateApi,
) {

    /**
     * Turunkan IV 3DES dari kunci — WAJIB sama dengan PHP.
     */
    fun deriveIv(key: ByteArray): ByteArray {
        val label = "ticketing-debug-iv-v1".toByteArray(Charsets.UTF_8)
        val input = ByteArray(key.size + label.size)
        System.arraycopy(key, 0, input, 0, key.size)
        System.arraycopy(label, 0, input, key.size, label.size)

        return MessageDigest.getInstance("SHA-256").digest(input).copyOf(8)
    }

    /**
     * Jalankan key ceremony.
     *
     * @param debugToken token debug device
     * @param sn nomor seri device
     * @param enableMddCard apakah kartu MIFARE diaktifkan
     */
    suspend fun perform(
        debugToken: String,
        sn: String,
        enableMddCard: Boolean = true,
    ): KeyCeremonyResult {
        val envelope = api.keyCeremony(
            KeyCeremonyRequest(
                debugToken = debugToken,
                sn = sn,
                enableMddCard = if (enableMddCard) 1 else 0,
            )
        )

        val data = envelope.data
        val state = data?.state.orEmpty()

        return KeyCeremonyResult(
            state = state,
            debugResponse = data?.debugResponse.orEmpty(),
            createdAt = data?.createdAt.orEmpty(),
            expiredAt = data?.expiredAt.orEmpty(),
            imei = data?.imei.orEmpty(),
            code = envelope.response?.code ?: 0,
            message = envelope.response?.message.orEmpty(),
        )
    }

    /**
     * Dekripsi `debug_response` memakai shared key device.
     *
     * ⭐ Shared key device (24 byte) DIPASANG saat provisioning — TIDAK pernah
     *   travels di network. Server mengenkripsi payload dengan key yang sama.
     */
    fun decryptDebugResponse(
        debugResponseHex: String,
        deviceKey: ByteArray,
        iv: ByteArray = deriveIv(deviceKey),
    ): ByteArray {
        require(debugResponseHex.isNotEmpty()) { "debug_response kosong" }
        require(deviceKey.size == 24) { "Shared key device harus 24 byte" }

        val cipherText = Hex.decode(debugResponseHex)
        return TripleDes.cbcDecrypt(cipherText, deviceKey, iv)
    }

    /**
     * Dekripsi payload key ceremony lalu pisahkan runtime key.
     *
     * ⭐ Format payload server:
     * ```
     *  payload = runtime_key (24 byte) || data_tambahan
     * ```
     * Runtime key inilah yang dipakai device untuk KARTU
     * (setRandom(runtime key) di native).
     */
    fun decryptPayload(
        debugResponseHex: String,
        deviceKey: ByteArray,
    ): KeyCeremonyPayload {
        val plain = decryptDebugResponse(debugResponseHex, deviceKey)

        require(plain.size >= RUNTIME_KEY_SIZE) {
            "Payload key ceremony terlalu pendek: ${plain.size} byte"
        }

        return KeyCeremonyPayload(
            runtimeKey = plain.copyOf(RUNTIME_KEY_SIZE),
            extra = plain.copyOfRange(RUNTIME_KEY_SIZE, plain.size),
        )
    }

    companion object {
        /** Panjang kunci 3DES / runtime key. */
        const val RUNTIME_KEY_SIZE = 24
    }
}

/** Hasil dekripsi payload key ceremony. */
data class KeyCeremonyPayload(
    /** Kunci runtime — dipakai untuk enkripsi/dekripsi kartu. */
    val runtimeKey: ByteArray,
    /** Data tambahan dari server (opsional). */
    val extra: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        other is KeyCeremonyPayload &&
            runtimeKey.contentEquals(other.runtimeKey) &&
            extra.contentEquals(other.extra)

    override fun hashCode(): Int =
        31 * runtimeKey.contentHashCode() + extra.contentHashCode()
}

/** Hasil key ceremony. */
data class KeyCeremonyResult(
    val state: String,
    val debugResponse: String,
    val createdAt: String,
    val expiredAt: String,
    val imei: String,
    val code: Int,
    val message: String,
) {
    val isSuccess: Boolean get() = state.equals("SUCCESS", ignoreCase = true) && code == 200
}

/** ⭐ Helper hex — menghindari ketergantungan eksternal. */
object Hex {
    private const val DIGITS = "0123456789ABCDEF"

    fun decode(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0) { "Hex harus genap: ${clean.length}" }

        return ByteArray(clean.length / 2) { i ->
            val hi = Character.digit(clean[i * 2], 16)
            val lo = Character.digit(clean[i * 2 + 1], 16)
            require(hi >= 0 && lo >= 0) { "Hex tidak valid: ${clean.substring(i * 2, i * 2 + 2)}" }
            ((hi shl 4) or lo).toByte()
        }
    }

    fun encode(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(DIGITS[v ushr 4]).append(DIGITS[v and 0x0F])
        }
        return sb.toString()
    }
}
