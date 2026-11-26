package com.decard.NDKMethod

import android.content.Context

/**
 * ⭐⭐⭐ Binding JNI ke `libdc_mobile_mate.so` (vendor DECARD).
 *
 * ## Kenapa package & nama class HARUS persis `com.decard.NDKMethod.BasicOper`
 *
 * Library native memanggil Java lewat JNI **nama simbol**:
 * ```
 * Java_com_decard_NDKMethod_BasicOper_dc_open
 * Java_com_decard_NDKMethod_BasicOper_dc_getver
 * Java_com_decard_NDKMethod_BasicOper_dc_card_n_hex
 * ...
 * ```
 * JNI memetakan nama itu ke class `com.decard.NDKMethod.BasicOper` +
 * method native `dc_open`, `dc_getver`, dst. Kalau package/class/nama method
 * beda sedikit, simbolnya **tidak ketemu** ⇒ `UnsatisfiedLinkError`.
 *
 * Bukti: `nm -D libdc_mobile_mate.so` di corpus F8.1 + decompile
 * `.corpus/jadx_apiutils/sources/com/decard/NDKMethod/BasicOper.java`.
 *
 * ## Kontrak nilai balik
 *
 * Hampir semua method mengembalikan `String` dengan format:
 * ```
 * "0000" + <payload hex>
 * ```
 * - `"0000"` = sukses. 4 karakter pertama adalah status.
 * - Selain itu = gagal; payload adalah kode error hex.
 *
 * `dc_open` berbeda: balikannya `int` (> 0 = sukses).
 *
 * ## Contoh pemakaian (dari driver vendor `dcard_d8_nDriver`)
 * ```kotlin
 * BasicOper.dc_setLanguageEnv(1)
 * if (BasicOper.dc_open("AUSB", context, "", 0) > 0) { /* reader siap */ }
 * val sn = BasicOper.dc_getver()          // "0000" + SN hex
 * ```
 */
object BasicOper {

    @Volatile
    private var libraryLoaded = false

    /**
     * ⭐ Muat library native.
     *
     * @return true kalau berhasil (atau sudah termuat).
     */
    @Synchronized
    fun loadLibrary(): Boolean {
        if (libraryLoaded) return true
        return try {
            System.loadLibrary("dc_mobile_mate")
            libraryLoaded = true
            true
        } catch (e: UnsatisfiedLinkError) {
            false
        }
    }

    /** Library sudah termuat? */
    fun isLoaded(): Boolean = libraryLoaded

    // ── Koneksi reader ────────────────────────────────────────────────

    /**
     * ⭐ Buka reader.
     *
     * @param mode `"AUSB"` untuk USB reader, `"COM"` untuk serial reader.
     * @param context context aplikasi (dipakai library untuk USB host).
     * @param path jalur serial (untuk mode `"COM"`), kosong untuk USB.
     * @param baud baud rate (untuk mode `"COM"`), 0 untuk USB.
     * @return > 0 kalau sukses.
     */
    external fun dc_open(mode: String, context: Context?, path: String, baud: Int): Int

    /** Tutup reader & lepaskan resource. */
    external fun dc_exit(): Int

    /** Reset reader (bukan tutup). */
    external fun dc_reset(): String

    /** Reset + tutup. */
    external fun dc_reset_close(): String

    /** Hentikan operasi kartu (tapi reader tetap terbuka). */
    external fun dc_halt(): String

    /** Bahasa lingkungan: 0 = China, 1 = English. */
    external fun dc_setLanguageEnv(lang: Int): Int

    /** ⭐ Serial number reader. Format: `"0000"` + SN hex. */
    external fun dc_getver(): String

    /** Bunyikan buzzer reader, durasi ms. */
    external fun dc_beep(ms: Int): String

    // ── Deteksi &PERTIES kartu ───────────────────────────────────────

    /** Reset + set konfigurasi kartu (0 = MIFARE Classic). */
    external fun dc_config_card(type: Int): String

    /**
     * ⭐ Ambil UID kartu.
     *
     * Format balasan: `"0000" + "|" + <uid hex>` (dipisah `|`).
     * Contoh: `"0000|1234567890AB"`.
     */
    external fun dc_card_n_hex(index: Int): String

    // ── Auth & operasi blok ──────────────────────────────────────────

    /**
     * ⭐ Muat kunci ke slot reader.
     *
     * @param keyType 0 = key A, 4 = key B (per driver vendor).
     * @param keyIndex index sector.
     * @param keyHex kunci 6 byte sebagai hex (12 karakter).
     */
    external fun dc_load_key_hex(keyType: Int, keyIndex: Int, keyHex: String): String

    /** ⭐ Autentikasi MIFARE pada slot yang sudah dimuat. */
    external fun dc_authentication(keyType: Int, keyIndex: Int): String

    /** Baca blok (nomor blok, 0..255). Balasan: `"0000"` + 32 hex char. */
    external fun dc_read_hex(block: Int): String

    /** Tulis blok. [dataHex] = 32 hex char (16 byte). */
    external fun dc_write_hex(block: Int, dataHex: String): String

    /** ⭐ Increment value block. */
    external fun dc_increment(block: Int, value: Int): String

    /** ⭐ Decrement value block. */
    external fun dc_decrement(block: Int, value: Int): String

    /** Ambil nilai value block. */
    external fun dc_getvalue(block: Int): String

    // ── Low-level (untuk keperluan debug) ────────────────────────────

    /** Kirim perintah mentah ke reader. Balasan: `"0000"` + payload. */
    external fun dc_pro_commandhex(commandHex: String, timeout: Int): String

    /** Perintah APDU mentah (ISO 7816). */
    external fun dc_procommandInt_hex(apduHex: String, timeout: Int): String
}
