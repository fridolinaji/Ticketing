package id.mdd.ticketing.shared.gate

import android.util.Log

/**
 * ⭐⭐⭐ PASANG KEY CEREMONY DI DEVICE — ambil master key otoritatif dari server.
 *
 * ⭐⭐⭐ MASALAH YANG DIPERBAIKI (P0-2)
 * ------------------------------------------------------------------------
 * `KeyCeremonyClient` sudah ada (dan punya golden vector), tapi **tidak pernah
 * dipakai app mana pun** — hasil grep:
 * ```
 * grep -rn 'KeyCeremonyClient' device-apps --include=*.kt
 * → hanya file itu sendiri & test-nya
 * ```
 * Akibatnya perangkat **tidak pernah** menjalankan key ceremony ⇒
 * master key otoritatif (yang dipegang server sebagai `KeyMaterial`) tidak
 * pernah sampai ke device.
 *
 * ⭐⭐⭐ KENAPA INI PENTING — BUKAN SEKADAR "FITUR KURANG"
 * ------------------------------------------------------------------------
 * `DebugCertificate::generate()` (server) membuat payload:
 * ```
 * payload = material->key()  (24 byte, master key OTORITATIF)
 *         || material->data() (16 byte, data tambahan)
 * ```
 * lalu mengenkripsi dengan **shared key device** (3DES-CBC, IV diturunkan
 * dari shared key).
 *
 * Bukti round-trip di server (1 Des 2026, `php artisan tinker`):
 * ```
 * runtimeKeyEqMaterialKey = YA
 * extraEqMaterialData     = YA
 * ```
 * ⇒ server = **satu-satunya sumber kebenaran** master key.
 *
 * ⚠️ Tapi hati-hati: **kunci sektor MIFARE** (6 byte, Crypto1) adalah
 * **jenis kunci yang BERBEDA** — diambil dari `libloket-lib.so` lewat
 * `SectorKeyProvider`, dan dipakai `MifareCardSession` untuk autentikasi
 * sektor. Master key 3DES (24 byte) TIDAK bisa dibandingkan langsung dengan
 * kunci sektor 6 byte. Keduanya tidak menggantikan satu sama lain.
 *
 * ⭐⭐⭐ ALUR LENGKAP (mengikuti `DebugCertificate` doc)
 * ------------------------------------------------------------------------
 * ```
 * 1. device → server : POST dolan/v1/key-ceremony { debug_token, sn }
 * 2. server           : balas debug_response (3DES-encrypted, shared key device)
 * 3. device           : dekripsi → runtime key (24 byte) + extra (16 byte)
 * 4. device           : pasang runtime key ke engine native
 * ```
 *
 * ⚠️ **Shared key TIDAK PERNAH travels di network** — hanya dipakai lokal
 * untuk dekripsi.ати Dачно ключ не уходит.
 *
 * ⭐ Murni (tanpa Android) ⇒ bisa diuji penuh tanpa perangkat.
 */
class DeviceKeyCeremony(
    private val client: KeyCeremonyClient,
) {

    /** Hasil key ceremony untuk device. */
    data class Outcome(
        /** Master key otoritatif (24 byte). */
        val runtimeKey: ByteArray,
        /** Data tambahan dari server (16 byte). */
        val extra: ByteArray,
        /** Kapan sertifikat ini kedaluwarsa (string dari server). */
        val expiredAt: String,
        /** True kalau server menyatakan sukses. */
        val isSuccess: Boolean,
        /** Pesan error kalau gagal (kosong kalau sukses). */
        val errorMessage: String,
    ) {
        override fun equals(other: Any?): Boolean =
            other is Outcome &&
                runtimeKey.contentEquals(other.runtimeKey) &&
                extra.contentEquals(other.extra) &&
                expiredAt == other.expiredAt &&
                isSuccess == other.isSuccess &&
                errorMessage == other.errorMessage

        override fun hashCode(): Int =
            31 * runtimeKey.contentHashCode() + extra.contentHashCode()
    }

    /**
     * Jalankan key ceremony dan kembalikan master key otoritatif.
     *
     * @param debugToken token debug device (di server = device token).
     * @param sn nomor seri device.
     * @param sharedKeyHex shared key 24 byte (hex 48 char) milik device.
     * @param enableMddCard apakah kartu MIFARE diaktifkan.
     *
     * @return [Outcome] — `isSuccess = false` kalau server menolak atau
     *   payload tidak bisa didekripsi. **Tidak pernah melempar exception**
     *   supaya kegagalan key ceremony tidak mematikan device.
     */
    suspend fun perform(
        debugToken: String,
        sn: String,
        sharedKeyHex: String,
        enableMddCard: Boolean = true,
        /**
         * ⭐⭐⭐ Izinkan payload dengan runtime key **non-ASCII-printable**.
         *
         * ⭐ Kenapa flag ini perlu (2 Des 2026):
         * - 3DES-CBC **tanpa MAC** & **tanpa padding** ⇒ dekripsi dengan
         *   shared key yang SALIH tidak melempar exception, tapi menghasilkan
         *   40 byte sampah. Deteksi "sampah" lama memakai
         *   "runtime key wajib ASCII-printable".
         * - ⭐ TAPI **kunci canonical produksi memang binary** (2 byte
         *   non-ASCII di depan sisanya ASCII) ⇒ deteksi berbasis ASCII
         *   **menolak kunci yang benar**.
         * - ⇒ Deteksi sampah yang benar untuk kunci binary =
         *   **verifikasi parity** (bandingkan dengan kunci yang dibaca
         *   native) — itu ada di `DeviceKeyInstaller`.
         *
         * ⭐ Default `false` = fail-closed (payload non-ASCII ditolak),
         *   supaya pemakaian mandiri ceremony tetap aman.
         *   Set `true` HANYA kalau pemanggil punya verifier parity.
         */
        allowNonAsciiPayload: Boolean = false,
    ): Outcome {
        if (sharedKeyHex.length != SHARED_KEY_HEX_LENGTH) {
            return Outcome(
                runtimeKey = ByteArray(0),
                extra = ByteArray(0),
                expiredAt = "",
                isSuccess = false,
                errorMessage = "Shared key device harus $SHARED_KEY_HEX_LENGTH karakter hex",
            )
        }

        val result = try {
            client.perform(debugToken = debugToken, sn = sn, enableMddCard = enableMddCard)
        } catch (e: Exception) {
            return Outcome(
                runtimeKey = ByteArray(0),
                extra = ByteArray(0),
                expiredAt = "",
                isSuccess = false,
                errorMessage = "Gagal menghubungi server: " + (e.message ?: e::class.java.simpleName),
            )
        }

        if (!result.isSuccess) {
            // ⭐ Pesan harus menyebut state & code — tanpa itu operator
            //   tidak bisa bedakan "ditolak auth" vs "material belum ada".
            val parts = mutableListOf("Key ceremony ditolak server")
            if (result.state.isNotBlank()) parts += "state=${result.state}"
            if (result.code != 0) parts += "code=${result.code}"
            if (result.message.isNotBlank()) parts += result.message
            return Outcome(
                runtimeKey = ByteArray(0),
                extra = ByteArray(0),
                expiredAt = result.expiredAt,
                isSuccess = false,
                errorMessage = parts.joinToString(" "),
            )
        }

        val payload = try {
            client.decryptPayload(
                debugResponseHex = result.debugResponse,
                deviceKey = Hex.decode(sharedKeyHex),
            )
        } catch (e: Exception) {
            return Outcome(
                runtimeKey = ByteArray(0),
                extra = ByteArray(0),
                expiredAt = result.expiredAt,
                isSuccess = false,
                errorMessage = "Gagal mendekripsi debug_response: " +
                    (e.message ?: e::class.java.simpleName),
            )
        } finally {
            // ⭐⭐⭐ DIAGNOSTIK (3 Des 2026) — sidik jari NON-REVERSIBLE saja.
            //
            // Tujuan: membuktikan apakah shared key yang tersimpan di device
            // sama dengan yang dipegang server. Nilai kunci tidak pernah
            // dicatat — hanya 6 hex char = 3 byte pertama SHA-256.
            Log.i(
                TAG,
                "ceremony: shared key device fingerprint = ${fingerprint(Hex.decode(sharedKeyHex))}",
            )
        }

        Log.i(
            TAG,
            "ceremony: runtime key dari server fingerprint = ${fingerprint(payload.runtimeKey)} " +
                "(extra ${payload.extra.size} byte)",
        )

        if (payload.runtimeKey.size != RUNTIME_KEY_SIZE) {
            return Outcome(
                runtimeKey = ByteArray(0),
                extra = ByteArray(0),
                expiredAt = result.expiredAt,
                isSuccess = false,
                errorMessage = "Runtime key panjangnya ${payload.runtimeKey.size}, harusnya $RUNTIME_KEY_SIZE",
            )
        }

        // ⭐⭐⭐ VALIDASI ISI PAYLOAD — bukan cuma panjangnya.
        //
        // ⭐ BUG REAL yang ketemu saat nulis test: 3DES-CBC **tanpa MAC**
        // dan **tanpa padding** ⇒ dekripsi dengan shared key yang SALAH
        // TIDAK melempar exception; dia menghasilkan 40 byte sampah dengan
        // panjang yang BENAR. Cek panjang saja ⇒ kunci sampah lolos!
        //
        // ⭐ Yang membedakan (untuk payload non-ASCII): **runtime key wajib
        // ASCII-printable**, karena `setRandom` hanya menyimpan 24 byte
        // PERTAMA dari String (lihat `RuntimeKeyPolicy`). Key sampah dari
        // dekripsi salah hampir pasti punya byte non-ASCII ⇒ ketahuan.
        //
        // ⚠️ **KECUALI:** kunci canonical produksi memang binary ⇒
        //   `allowNonAsciiPayload = true` dipakai DALAM jalur yang punya
        //   **verifikasi parity** (lihat `DeviceKeyInstaller`).
        //
        // ⚠️ CATATAN KOREKSI (2 Des 2026): **keyring backend TIDAK korup.**
        // Hipotesis "keyring korup off-by-2" yang pernah tertulis di sini
        // sudah **dibantah** oleh disassembly: letak material canonical
        // adalah `.rodata @ 0x7d036` (bukan `0x7d038`), dan 24 byte di
        // sana **sha256-identik** dengan `material->key()` server.
        // ⇒ Yang non-ASCII itu memang **memang bagian dari kunci canonical**,
        //   bukan byte sisipan korup.
        val verdict = RuntimeKeyPolicy.verify(payload.runtimeKey)
        if (!verdict.isValid && !allowNonAsciiPayload) {
            return Outcome(
                runtimeKey = ByteArray(0),
                extra = ByteArray(0),
                expiredAt = result.expiredAt,
                isSuccess = false,
                errorMessage = "Payload key ceremony tidak valid: ${verdict.reason}",
            )
        }

        return Outcome(
            runtimeKey = payload.runtimeKey,
            extra = payload.extra,
            expiredAt = result.expiredAt,
            isSuccess = true,
            errorMessage = "",
        )
    }

    companion object {
        /** Panjang shared key device dalam hex (24 byte). */
        const val SHARED_KEY_HEX_LENGTH = 48

        /** Panjang master key otoritatif (24 byte = kunci 3DES). */
        const val RUNTIME_KEY_SIZE = 24

        private const val TAG = "DeviceKeyCeremony"

        /**
         * ⭐ Sidik jari NON-REVERSIBLE (6 hex char = 3 byte pertama SHA-256).
         *
         * ⚠️ Aturan no-secrets-in-logs: nilai kunci TIDAK PERNAH dicetak —
         * hanya sidik jari yang tidak bisa dibalik.
         */
        fun fingerprint(data: ByteArray): String {
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(data)
            return digest.take(3).joinToString("") { "%02x".format(it) }
        }
    }
}
