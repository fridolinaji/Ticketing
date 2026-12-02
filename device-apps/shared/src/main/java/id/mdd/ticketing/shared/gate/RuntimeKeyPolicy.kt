package id.mdd.ticketing.shared.gate

/**
 * ⭐⭐⭐ KEBIJAKAN PEMASANGAN RUNTIME KEY — murni, tanpa Android, tanpa native.
 *
 * ⭐⭐⭐ MENGAPA KEBIJAKAN INI BISA DIPISAHKAN
 * ------------------------------------------
 * `setRandom` (`libnative-lib.so` @ `0x3dccc`) **menyimpan 24 byte PERTAMA
 * dari String** apa adanya:
 * ```
 * 3dd14  vld1.8 {d16-d17}, [r0]!  ; 16 byte pertama
 * 3dd18  vld1.8 {d18},     [r0]   ; 8 byte berikutnya  -> 24 byte
 * 3dd1c  vst1.64 {d16-d17}, [r1]! ; simpan apa adanya
 * ```
 * ⇒ Byte non-ASCII **berubah** saat runtime key (24 byte binary) diubah jadi
 * String ⇒ kunci yang tersimpan di `.so` ≠ kunci yang dipegang server.
 *
 * ⭐⭐⭐ KOREKSI 2 Des 2026 — TEMUAN DISASSEMBLY `getKeyJNI`
 * ------------------------------------------------------------------
 * `getKeyJNI` (`libnative-lib.so` @ `0x3d8bc`) **TIDAK punya cabang** —
 * ia selalu memuat 24 byte dari `.rodata`:
 * ```
 * 3d8e0  ldr   r0, [pc, #0x24]      ; literal pool
 * 3d8e6  add   r0, pc              ; r0 = 0x7d036
 * 3d8e8  vld1.8 {d16, d17}, [r0]!  ; 16 byte pertama
 * 3d8ec  vldr   d18, [r0]           ; 8 byte berikutnya  -> 24 byte
 * ```
 * Dan 24 byte di `0x7d036` itu **sha256-identik** dengan
 * `material->key()` di server (`eb22c67a50d4b87b...`).
 *
 * ⇒ **PARITY 3DES SUDAH ADA SECARA BAWAAN.** `getKeyJNI()` selalu
 *   mengembalikan kunci yang sama dengan yang dipegang server, tanpa
 *   perlu `setRandom`.
 *
 * ⚠️ Konsekuensi: **key canonical itu sengaja binary**, bukan ASCII —
 *   2 byte non-ASCII mendahului sisa karakter ASCII-nya.
 *   (Nilai byte TIDAK dicatat di sini — itu material rahasia; cukup
 *   panjang + lokasi + sidik jari non-reversible.)
 *   Karena `setRandom` hanya menyimpan 24 byte pertama dari String,
 *   key ini memang **tidak bisa** diangkut 1:1 lewat String — dan
 *   karena parity sudah ada tanpa perlu itu, install via `setRandom`
 *   **tidak diperlukan** untuk kunci 3DES.
 *
 * ⭐ Yang TIDAK sudah ada bawaan = **triple kartu**
 *   (`MASTER_KEY`/`MAC_KEY`/`WORKING_KEY`, 16 byte × 3) — itu fills
 *   `.bss` `libnative-lib.so` @ `0x86070/0x86080/0x86090` lewat
 *   `setDebugResponsJNI`, dan sumbernya adalah **server**.
 *
 * ⭐ ATURAN POLICY INI TETAP BERLAKU
 * `setRandom` hanya menyimpan 24 byte PERTAMA dari String apa adanya:
 * ```
 * 3dd14  vld1.8 {d16-d17}, [r0]!  ; 16 byte pertama
 * 3dd18  vld1.8 {d18},     [r0]   ; 8 byte berikutnya  -> 24 byte
 * 3dd1c  vst1.64 {d16-d17}, [r1]! ; simpan apa adanya
 * ```
 * ⇒ Byte non-ASCII **berubah** saat runtime key (24 byte binary) diubah jadi
 * String ⇒ kunci yang tersimpan di `.so` ≠ kunci yang dipegang server.
 *
 * ⭐ Bukti korup di repo: keyring backend (`gate_material.json`) saat ini
 * punya fingerprint `eb22c67a50d4`, dan 24 byte identik dengan itu
 * **tertanam** di `.rodata` `libnative-lib.so` @ `0x7d036` — jadi
 * keyring **benar**;Yang bermasalah adalah `setRandom` yang tak bisa
 * mengangkutnya, bukan keyring-nya.
 *
 * ⭐⭐⭐ ATURAN
 * ```
 * 1. Panjang WAJIB 24 byte (panjang kunci 3DES DESede).
 * 2. Semua byte WAJIB ASCII-printable (0x20..0x7E).
 *    ⇒ hanya key yang bisa diteruskan 1:1 lewat String tanpa perubahan.
 * 3. Kalau rule 1/2 dilanggar ⇒ TOLAK (fail-closed), jangan dipaksa.
 * ```
 *
 * ⭐ Murni ⇒ bisa diuji penuh di JVM tanpa tablet.
 */
object RuntimeKeyPolicy {

    /** Panjang runtime key 3DES. */
    const val RUNTIME_KEY_SIZE = 24

    /** Batas bawah byte ASCII-printable. */
    private const val ASCII_MIN = 0x20

    /** Batas atas byte ASCII-printable. */
    private const val ASCII_MAX = 0x7E

    /**
     * Hasil pemeriksaan runtime key sebelum dipasang ke native.
     *
     * @param isValid true kalau key **lolos** semua aturan.
     * @param reason alasan penolakan (kosong kalau valid).
     */
    data class Verdict(
        val isValid: Boolean,
        val reason: String,
    ) {
        companion object {
            /** Key valid. */
            fun ok(): Verdict = Verdict(true, "")
        }
    }

    /**
     * Periksa apakah runtime key aman dipasang lewat `setRandom(String)`.
     *
     * @param runtimeKey kandidat runtime key dari server.
     * @return [Verdict] — `isValid = false` bila tidak aman.
     */
    fun verify(runtimeKey: ByteArray): Verdict {
        if (runtimeKey.size != RUNTIME_KEY_SIZE) {
            return Verdict(
                false,
                "Panjang runtime key ${runtimeKey.size} byte, harusnya $RUNTIME_KEY_SIZE",
            )
        }

        val nonAscii = runtimeKey.count { b ->
            val v = b.toInt() and 0xFF
            v < ASCII_MIN || v > ASCII_MAX
        }
        if (nonAscii > 0) {
            return Verdict(
                false,
                "Runtime key punya $nonAscii byte non-ASCII-printable — " +
                    "tidak bisa dipasang 1:1 lewat setRandom(String)",
            )
        }

        return Verdict.ok()
    }

    /**
     * Ubah runtime key menjadi seed String untuk `setRandom`.
     *
     * ⚠️ Hanya valid kalau [verify] sudah lolos.
     *
     * @throws IllegalArgumentException kalau key tidak valid.
     */
    fun toSeedString(runtimeKey: ByteArray): String {
        val verdict = verify(runtimeKey)
        require(verdict.isValid) { verdict.reason }
        return String(runtimeKey, Charsets.US_ASCII)
    }
}
