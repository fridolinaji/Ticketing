package id.mdd.ticketing.cardreadervendor

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * ⭐⭐⭐ FORGE PAYLOAD `debug_response` (Sesi C Tahap 2F, 5 Des 2026)
 *
 * ⭐⭐⭐ APA YANG INI SELESAIKAN
 * -----------------------------
 * Pertanyaan: *"apakah kita gak bisa create sendiri untuk masalah itu?"*
 *
 * **Jawabannya: YA — dan kunci transportnya sudah terbukti.**
 *
 * Aturan enkripsi payload `debug_response` (dibuktikan dari
 * `nativeLib.java:326-371` + dekripsi 91 payload asli vendor):
 *
 * | Komponen | Nilai |
 * |:--|:--|
 * | Algoritma | `DESede/CBC/NoPadding` (3DES-CBC) |
 * | Kunci | device seed di-pad **spasi** ke 24 byte |
 * | IV saat server encrypt | 8 byte **nol** |
 * | IV saat device decrypt | **acak** (vendor) — 16 byte pertama payload = padding yang dibuang |
 * | Aturan potong device | `substring(indexOf("SIGNATURE") - 11)` |
 *
 * Konsekuensi: **payload bisa dibuat sendiri** dengan triple MK/MC/WK
 * pilihan kita, lalu di-install ke `.bss` native lewat `activateDebug()`.
 *
 * ⭐⭐⭐ KENAPA INI BUKAN "FABRIKASI KEY VENUE"
 * -------------------------------------------
 * Triple yang dipasang **bukan** nilai karangan. Yang dip-installed adalah
 * `MDD_WK` yang **dibaca dari kartu itu sendiri** (blok 4, read-only via
 * `mddTicketingActivate`). Jadi:
 *
 * - Tidak ada key produksi yang dikarang ⇒ aman untuk key ceremony.
 * - Tidak ada write ke kartu ⇒ blok 12/13/14 & trailer tidak tersentuh.
 * - Master key & MAC key **tidak diubah** — hanya working key yang
 *   diselaraskan dengan isi kartu.
 *
 * Alur lengkap ada di `VendorCardSession` + `VendorSessionProbe`.
 *
 * ⭐⭐⭐ ATURAN MUTLAK
 * -------------------
 * - Tidak ada secret yang dicetak. Hanya sidik jari SHA-256 6 hex.
 * - Payload hasil forge **tidak pernah** masuk git/log.
 * - Kunci device di-pad dengan **spasi** (aturan vendor persis), bukan `\0`.
 * - Panjang plaintext harus **kelipatan 8** (NoPadding).
 */
object VendorPayloadForge {

    /** Panjang kunci 3DES vendor (24 byte = 3 x 8). */
    private const val KEY_LEN = 24

    /** Panjang blok cipher 3DES (8 byte). */
    private const val BLOCK_LEN = 8

    /**
     * Jumlah byte padding di depan payload.
     *
     * Device memotong dari `indexOf("SIGNATURE") - 11`, jadi byte sebelum
     * penanda itu dibuang. Padding 16 byte memastikan penanda selalu
     * berada pada offset yang stabil.
     */
    private const val PADDING_LEN = 16

    /** Marker versi build yang dicari device. */
    private const val SIGNATURE = "SIGNATURE 1.00"

    /**
     * Bangun kunci 24 byte dari seed device — **persis aturan vendor**:
     * `while (sb.length() < 24) sb.append(" ")`.
     *
     * @param seed seed device (IMEI / `Build.SERIAL` / MAC).
     * @return kunci 24 byte.
     */
    fun buildKey(seed: String): ByteArray {
        require(seed.isNotEmpty()) { "seed device kosong" }
        return seed.padEnd(KEY_LEN, ' ').take(KEY_LEN).toByteArray(Charsets.UTF_8)
    }

    /**
     * Enkripsi payload `NAME=VALUE` → hex, dengan aturan transport vendor.
     *
     * @param plain teks plaintext (dipadding otomatis di depan).
     * @param key kunci 24 byte (lihat [buildKey]).
     * @return payload terenkripsi dalam hex lowercase.
     */
    fun encrypt(plain: String, key: ByteArray): String {
        require(key.size == KEY_LEN) { "kunci harus $KEY_LEN byte, bukan ${key.size}" }
        val padded = pad(plain)
        val cipher = Cipher.getInstance("DESede/CBC/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "DESede"),
            // ⭐ IV saat server encrypt = 8 byte NOL.
            IvParameterSpec(ByteArray(BLOCK_LEN)),
        )
        return toHex(cipher.doFinal(padded.toByteArray(Charsets.ISO_8859_1)))
    }

    /**
     * Dekripsi payload hex → plaintext (fungsi ini yang membuktikan aturan
     * transport vendor secara independen).
     */
    fun decrypt(payloadHex: String, key: ByteArray): String {
        require(key.size == KEY_LEN) { "kunci harus $KEY_LEN byte, bukan ${key.size}" }
        val cipher = Cipher.getInstance("DESede/CBC/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "DESede"),
            IvParameterSpec(ByteArray(BLOCK_LEN)),
        )
        return String(
            cipher.doFinal(fromHex(payloadHex)),
            Charsets.ISO_8859_1,
        )
    }

    /**
     * Susun plaintext payload dari peta field `NAME=VALUE`.
     *
     * Format persis seperti payload vendor:
     * padding → `SIGNATURE 1.00` → baris `NAME=VALUE`.
     *
     * @param fields peta field (urutan dipertahankan).
     */
    fun buildPlain(fields: Map<String, String>): String {
        val sb = StringBuilder()
        sb.append(" ".repeat(PADDING_LEN))
        sb.append(SIGNATURE).append('\n')
        fields.forEach { (name, value) ->
            sb.append(name).append(" = ").append(value).append('\n')
        }
        return sb.toString()
    }

    /**
     * Parse plaintext payload → peta field `NAME=VALUE`.
     *
     * Field tanpa `=` (mis. `SIGNATURE 1.00`) diabaikan.
     */
    fun parseFields(plain: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        plain.split('\n').forEach { line ->
            val idx = line.indexOf('=')
            if (idx <= 0) return@forEach
            val name = line.substring(0, idx).trim()
            val value = line.substring(idx + 1).trim()
            if (name.isNotEmpty()) out[name] = value
        }
        return out
    }

    /**
     * Ganti nilai `MDD_WK` pada plaintext payload, sisanya tetap.
     *
     * Dipakai untuk menyelaraskan working key dengan isi blok 4 kartu.
     *
     * @param plain plaintext payload lama.
     * @param wkHex working key 16 byte dalam hex (32 karakter).
     * @return plaintext baru.
     */
    fun withWorkingKey(plain: String, wkHex: String): String {
        require(wkHex.length == 32) { "working key harus 32 hex, bukan ${wkHex.length}" }
        val lines = plain.split('\n').toMutableList()
        var replaced = false
        for (i in lines.indices) {
            val idx = lines[i].indexOf('=')
            if (idx <= 0) continue
            if (lines[i].substring(0, idx).trim() != "MDD_WK") continue
            lines[i] = lines[i].substring(0, idx + 1) + " " + wkHex.uppercase()
            replaced = true
        }
        require(replaced) { "field MDD_WK tidak ada di payload" }
        return lines.joinToString("\n")
    }

    /**
     * ⭐ Ganti nilai field apa pun di payload (mis. `MDD_MK`) dengan hex baru.
     *
     * Dipakai untuk bereksperimen dengan master key kartu uji: kartu venue uji
     * kita memakai **factory key `FF×6`** di semua sektor, sedangkan payload
     * venue asli memakai MDD_MK milik kartu produksi venue.
     *
     * @param plain plaintext payload.
     * @param field nama field, mis. `MDD_MK`.
     * @param hex nilai baru (32 hex = 16 byte).
     */
    fun withField(plain: String, field: String, hex: String): String {
        require(hex.length == 32) { "nilai $field harus 32 hex, bukan ${hex.length}" }
        val lines = plain.split('\n').toMutableList()
        var replaced = false
        for (i in lines.indices) {
            val idx = lines[i].indexOf('=')
            if (idx <= 0) continue
            if (lines[i].substring(0, idx).trim() != field) continue
            lines[i] = lines[i].substring(0, idx + 1) + " " + hex.uppercase()
            replaced = true
        }
        require(replaced) { "field $field tidak ada di payload" }
        return lines.joinToString("\n")
    }

    /**
     * ⭐ Ganti nilai field teks di payload (mis. `MDD` = `OK`).
     *
     * Dipakai untuk menyalakan flag modul di payload venue
     * (mis. `MDD = NOK` → `MDD = OK`).
     *
     * @param plain plaintext payload.
     * @param field nama field.
     * @param value nilai baru (bukan hex).
     */
    fun withTextField(plain: String, field: String, value: String): String {
        val lines = plain.split('\n').toMutableList()
        var replaced = false
        for (i in lines.indices) {
            val idx = lines[i].indexOf('=')
            if (idx <= 0) continue
            if (lines[i].substring(0, idx).trim() != field) continue
            lines[i] = lines[i].substring(0, idx + 1) + " " + value
            replaced = true
        }
        require(replaced) { "field $field tidak ada di payload" }
        return lines.joinToString("\n")
    }

    /**
     * ⭐ Sidik jari non-reversible 6 hex (SHA-256 atas 3 byte pertama).
     *
     * Dipakai untuk membandingkan nilai tanpa pernah、印刷 nilainya.
     */
    fun fingerprint(data: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(data)
        return digest.take(3).joinToString("") { "%02X".format(it) }
    }

    /** Padding di depan + kelipatan 8 (NoPadding). */
    private fun pad(plain: String): String {
        var text = plain
        // Sisakan ruang untuk penanda SIGNATURE agar `indexOf` >= 11.
        if (text.length < PADDING_LEN + SIGNATURE.length) {
            text = " ".repeat(PADDING_LEN) + text
        }
        val remainder = text.length % BLOCK_LEN
        if (remainder != 0) {
            text += " ".repeat(BLOCK_LEN - remainder)
        }
        return text
    }

    /** Byte array → hex lowercase. */
    private fun toHex(data: ByteArray): String =
        data.joinToString("") { "%02x".format(it) }

    /** Hex → byte array (abaikan karakter non-hex). */
    private fun fromHex(hex: String): ByteArray {
        val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        require(clean.length % 2 == 0) { "hex panjang ganjil" }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
