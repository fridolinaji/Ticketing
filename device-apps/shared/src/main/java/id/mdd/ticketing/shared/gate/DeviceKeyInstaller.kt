package id.mdd.ticketing.shared.gate

import id.mdd.ticketing.shared.device.DeviceSettings

/**
 * ⭐⭐⭐ ORKESTRATOR KEY CEREMONY DI DEVICE — unduh, dekripsi, pasang.
 *
 * ⭐⭐⭐ GAP YANG DITUTUP (P0-2)
 * ------------------------------------------------------------------------
 * `KeyCeremonyClient` **ada** di repo (lengkap dengan golden vector) tapi
 * **tidak pernah dipanggil app mana pun**. Bukti:
 * ```
 * grep -rn 'KeyCeremonyClient' device-apps --include=*.kt
 * → hanya file itu sendiri & test-nya
 * ```
 * Artinya perangkat **tidak pernah** menjalankan key ceremony ⇒ master key
 * otoritatif yang dipegang server (sebagai `KeyMaterial`) **tidak pernah**
 * sampai ke device.
 *
 * ⭐⭐⭐ ALUR LENGKAP (mengikuti kontrak `DebugCertificate` server)
 * ```
 * 1. device → server : POST dolan/v1/key-ceremony { debug_token, sn }
 * 2. server           : balas debug_response (3DES, shared key device)
 * 3. device           : dekripsi → runtime key (24 B) + extra (16 B)
 * 4. device           : pasang runtime key ke engine native
 * ```
 *
 * ⚠️ **Shared key TIDAK PERNAH travels di network** — hanya dipakai lokal
 * untuk dekripsi payload.
 *
 * ⭐⭐⭐ KENAPA LANGKAH 4 PENTING
 * ------------------------------------------------------------------------
 * `setRandom` (`libnative-lib.so` @ `0x3dccc`) menyimpan **24 byte PERTAMA**
 * dari String apa adanya ⇒ kunci yang tersimpan di `.so` = kunci yang
 * dipegang server. Inilah **parity device ↔ server**.
 *
 * ⭐ Murni (tanpa Android) ⇒ bisa diuji penuh tanpa perangkat.
 */
class DeviceKeyInstaller(
    private val ceremony: DeviceKeyCeremony,
    /**
     * ⭐ Callback memasang runtime key ke engine native.
     *
     * Implementasi produksi: `MddNativeEngine.installRuntimeKey()`
     * (modul `:card-reader-vendor`).
     *
     * @param runtimeKey 24 byte master key otoritatif.
     * @return true kalau berhasil dipasang.
     */
    private val installer: (ByteArray) -> Boolean,
    /**
     * ⭐⭐⭐ Callback **verifikasi parity** device ↔ server.
     *
     * Implementasi produksi: `MddNativeEngine.verifyRuntimeKeyParity()` —
     * membandingkan kunci yang dibaca native (`getKeyJNI()`) dengan material
     * server.
     *
     * ⭐ **Kenapa ini penting (2 Des 2026):**
     * Disassembly `getKeyJNI` (`libnative-lib.so` @ `0x3d8bc`) menunjukkan
     * fungsi itu **tanpa cabang** — selalu memuat 24 byte dari `.rodata` @
     * `0x7d036`, dan 24 byte itu **sha256-identik** dengan
     * `material->key()` server. ⇒ **Parity 3DES sudah ada secara bawaan.**
     *
     * ⚠️ Karena itu, untuk kunci canonical yang **binary** (tidak bisa
     * diangkut 1:1 lewat `setRandom(String)`), jalur yang benar adalah
     * **verifikasi parity** — bukan memaksa install.
     *
     * Kalau `null`, kunci non-ASCII tetap **ditolak** (fail-closed).
     */
    private val parityVerifier: ((ByteArray) -> Boolean)? = null,
) {

    /** Hasil pemasangan key ceremony. */
    data class Result(
        /** True kalau runtime key berhasil dipasang **atau** parity terverifikasi. */
        val isInstalled: Boolean,
        /** Alasan kegagalan (kosong kalau sukses). */
        val errorMessage: String,
        /** Panjang runtime key yang diterima (0 kalau tidak ada). */
        val runtimeKeyLength: Int,
        /** Status server (`SUCCESS`, `PENDING`, ...). */
        val state: String,
        /** Waktu kedaluwarsa sertifikat dari server. */
        val expiredAt: String,
        /**
         * ⭐⭐⭐ True kalau kunci **tidak** di-install, tapi parity
         * device ↔ server **terverifikasi** lewat pembacaan native.
         *
         * Ini jalur yang dipakai untuk kunci canonical (binary) — parity
         * sudah ada bawaan dari `.rodata`, tanpa perlu memasang apa pun.
         */
        val isParityVerified: Boolean = false,
    ) {
        override fun equals(other: Any?): Boolean =
            other is Result &&
                isInstalled == other.isInstalled &&
                errorMessage == other.errorMessage &&
                runtimeKeyLength == other.runtimeKeyLength &&
                state == other.state &&
                expiredAt == other.expiredAt &&
                isParityVerified == other.isParityVerified

        override fun hashCode(): Int {
            var result = isInstalled.hashCode()
            result = 31 * result + errorMessage.hashCode()
            result = 31 * result + runtimeKeyLength
            result = 31 * result + state.hashCode()
            result = 31 * result + expiredAt.hashCode()
            result = 31 * result + isParityVerified.hashCode()
            return result
        }
    }

    /**
     * Jalankan key ceremony lalu pasang runtime key ke engine.
     *
     * ⚠️ **Fail-closed**: kalau server menolak, dekripsi gagal, atau kunci
     * tidak bisa dipasang ⇒ `isInstalled = false`. Tidak pernah "berpura-pura"
     * sukses — kartu yang kelihatan terbaca padahal kuncinya beda akan
     * menghasilkan saldo yang salah diam-diam.
     *
     * @param settings konfigurasi device (punya `sharedKeyHex`, `deviceToken`, `sn`).
     * @return [Result].
     */
    suspend fun install(settings: DeviceSettings): Result {
        if (!settings.isKeyCeremonyReady) {
            return Result(
                isInstalled = false,
                errorMessage = "Shared key device belum terpasang — key ceremony tidak bisa dijalankan",
                runtimeKeyLength = 0,
                state = "",
                expiredAt = "",
            )
        }

        if (settings.deviceToken.isBlank()) {
            return Result(
                isInstalled = false,
                errorMessage = "Device token belum terpasang — key ceremony tidak bisa dijalankan",
                runtimeKeyLength = 0,
                state = "",
                expiredAt = "",
            )
        }

        // ⭐⭐⭐ Penentuan jalur — kalau ada **verifier parity**, jalur itu
        // yang OTORITATIF, karena membuktikan dua hal sekaligus:
        //   1. **authenticity payload** — kunci sampah dari dekripsi dengan
        //      shared key salah AKAN gagal cocok ⇒ fail-closed;
        //   2. **parity device ↔ server**.
        //
        // ⚠️ Kunci canonical produksi itu BINARY ⇒ `setRandom` tidak bisa
        //    mengangkutnya 1:1 (lihat `RuntimeKeyPolicy`). Karena itu
        //    ceremony dipanggil dengan `allowNonAsciiPayload = true`
        //    HANYA di jalur yang memang punya verifier parity.
        val verifier = parityVerifier
        val outcome = ceremony.perform(
            debugToken = settings.deviceToken,
            sn = settings.sn,
            sharedKeyHex = settings.sharedKeyHex,
            allowNonAsciiPayload = verifier != null,
        )

        if (!outcome.isSuccess) {
            return Result(
                isInstalled = false,
                errorMessage = outcome.errorMessage,
                runtimeKeyLength = 0,
                state = "",
                expiredAt = outcome.expiredAt,
            )
        }

        if (verifier != null) {
            // ⭐ Jalur parity — TIDAK ada penulisan ke native.
            // Native sudah memegang kunci canonical di `.rodata`; kita
            // hanya MEMBUKTIKAN bahwa yang dibaca native = yang di server.
            var parityError = ""
            val parityOk: Boolean = runCatching { verifier(outcome.runtimeKey) }
                .getOrElse { e ->
                    parityError = "Gagal memverifikasi parity: " +
                        (e.message ?: e.javaClass.simpleName)
                    false
                }
            if (parityError.isNotEmpty()) {
                return Result(
                    isInstalled = false,
                    errorMessage = parityError,
                    runtimeKeyLength = outcome.runtimeKey.size,
                    state = "SUCCESS",
                    expiredAt = outcome.expiredAt,
                )
            }
            if (parityOk) {
                return Result(
                    isInstalled = true,
                    errorMessage = "",
                    runtimeKeyLength = outcome.runtimeKey.size,
                    state = "SUCCESS",
                    expiredAt = outcome.expiredAt,
                    isParityVerified = true,
                )
            }
            return Result(
                isInstalled = false,
                errorMessage = "Parity gagal: kunci native tidak cocok dengan material server",
                runtimeKeyLength = outcome.runtimeKey.size,
                state = "SUCCESS",
                expiredAt = outcome.expiredAt,
            )
        }

        // ── Tanpa verifier parity: hanya jalur INSTALL yang boleh jalan,
        //    dan hanya untuk kunci ASCII-printable. Tanpa ini, kunci
        //    binary akan berubah byte-nya saat diangkut lewat String ⇒
        //    parity device↔server rusak diam-diam.
        val verdict = RuntimeKeyPolicy.verify(outcome.runtimeKey)
        if (!verdict.isValid) {
            return Result(
                isInstalled = false,
                errorMessage = verdict.reason,
                runtimeKeyLength = outcome.runtimeKey.size,
                state = "SUCCESS",
                expiredAt = outcome.expiredAt,
            )
        }

        val installed = runCatching { installer(outcome.runtimeKey) }.getOrElse {
            return Result(
                isInstalled = false,
                errorMessage = "Gagal memasang runtime key: " +
                    (it.message ?: it.javaClass.simpleName),
                runtimeKeyLength = outcome.runtimeKey.size,
                state = "SUCCESS",
                expiredAt = outcome.expiredAt,
            )
        }

        return Result(
            isInstalled = installed,
            errorMessage = if (installed) {
                ""
            } else {
                "Runtime key tidak bisa dipasang ke engine reader"
            },
            runtimeKeyLength = outcome.runtimeKey.size,
            state = "SUCCESS",
            expiredAt = outcome.expiredAt,
        )
    }
}
