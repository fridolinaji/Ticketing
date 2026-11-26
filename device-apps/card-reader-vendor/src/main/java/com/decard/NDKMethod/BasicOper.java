package com.decard.NDKMethod;

import android.content.Context;

/**
 * ⭐⭐⭐ Binding JNI ke {@code libdc_mobile_mate.so} (vendor DECARD).
 *
 * <h3>Kenapa class ini WAJIB {@code com.decard.NDKMethod.BasicOper}</h3>
 * Library native memanggil Java lewat JNI <b>nama simbol</b>:
 * <pre>
 * Java_com_decard_NDKMethod_BasicOper_dc_open
 * Java_com_decard_NDKMethod_BasicOper_dc_getver
 * Java_com_decard_NDKMethod_BasicOper_dc_card_n_hex
 * ...
 * </pre>
 * JNI memetakan nama itu ke class {@code com.decard.NDKMethod.BasicOper} +
 * method native dengan nama & signature persis. Kalau nama/urutan parameter
 * beda sedikit, simbolnya <b>tidak ketemu</b> ⇒ {@code UnsatisfiedLinkError}.
 *
 * <h3>Kenapa static, bukan instance</h3>
 * Class asli vendor (decompile:
 * {@code .corpus/jadx_apiutils/sources/com/decard/NDKMethod/BasicOper.java})
 *把所有 method dideklarasikan {@code public static native}. Driver vendor
 * {@code com.medicom.dcard_d8_nlibrary.dcard_d8_nDriver} memanggilnya
 * sebagai {@code BasicOper.dc_open(...)} — yaitu <b>static context</b>.
 * Implementasi Kotlin sebagai {@code object} menghasilkan method
 * <i>instance</i> ({@code INSTANCE.dc_open(...)}) ⇒
 * "non-static method ... cannot be referenced from a static context".
 * ⇒ Versi ini memakai class Java dengan method {@code static}.
 *
 * <h3>Kontrak nilai balik</h3>
 * Hampir semua method mengembalikan {@code String} berformat:
 * <pre>
 * "0000" + payload      → sukses
 * "&lt;kode&gt;"           → gagal
 * </pre>
 * Payload dipisah karakter {@code |} (contoh: {@code "0000|54082C39"}).
 * <b>Offset payload = 5</b> (bukan 4) — karena {@code "0000|"} = 5 karakter.
 * Ini yang dipakai driver vendor: {@code strDc_read_hex.substring(5)}.
 *
 * <p>{@code dc_open} berbeda: balannya {@code int} (&gt; 0 = sukses).
 * Kode error负: {@code -4} reader tidak ditemukan, {@code -3} permission
 * belum ada, {@code -2}/{@code -1} claim interface / VID:PID mismatch.
 *
 * <h3>Contoh</h3>
 * <pre>
 * BasicOper.dc_setLanguageEnv(1);
 * if (BasicOper.dc_open("AUSB", context, "257b:a001:bulk:bulk", 0) &gt; 0) {
 *     String sn = BasicOper.dc_getver();   // "0000|D8N..."
 * }
 * </pre>
 */
public final class BasicOper {

    /** Nama library native. */
    public static final String LIBRARY = "dc_mobile_mate";

    private BasicOper() {
    }

    /** Muat library native. @return true kalau berhasil. */
    public static synchronized boolean loadLibrary() {
        try {
            System.loadLibrary(LIBRARY);
            return true;
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    /**
     * Buka reader.
     *
     * @param mode    {@code "AUSB"} (USB reader) atau {@code "COM"} (serial).
     * @param context context aplikasi — dipakai library untuk USB host.
     * @param path    deskripsi device: {@code "VID:PID:endpointIn:endpointOut"}
     *                (hex tanpa {@code 0x}). Nama endpoint harus persis
     *                {@code bulk} / {@code interrupt} / {@code control} /
     *                {@code none}. Untuk reader DECARD 257B:A001 (bulk IN 0x83,
     *                bulk OUT 0x03, interrupt 0x87) ⇒ {@code "257b:a001:bulk:bulk"}.
     * @param baud    baud rate (mode {@code "COM"}), 0 untuk USB.
     * @return &gt; 0 kalau sukses.
     */
    public static native int dc_open(String mode, Context context, String path, int baud);

    /** Tutup reader. */
    public static native int dc_exit();

    /** Reset reader. */
    public static native String dc_reset();

    /** Reset lalu tutup. */
    public static native String dc_reset_close();

    /** Hentikan operasi kartu (reader tetap terbuka). */
    public static native String dc_halt();

    /** Bahasa lingkungan: 0 = China, 1 = English. */
    public static native int dc_setLanguageEnv(int lang);

    /** Serial number reader. Format: {@code "0000"} + SN hex. */
    public static native String dc_getver();

    /** Bunyikan buzzer reader. */
    public static native String dc_beep(int ms);

    /** Reset + set konfigurasi kartu (0 = MIFARE Classic). */
    public static native String dc_config_card(int type);

    /**
     * Ambil UID kartu.
     *
     * @param index 1 = UID pendek (4 byte), 2 = UID panjang.
     * @return {@code "0000|<uid hex>"} kalau sukses.
     */
    public static native String dc_card_n_hex(int index);

    /**
     * Muat kunci ke slot reader.
     *
     * @param keyType 0 = key A, 4 = key B.
     * @param keyIndex index sektor.
     * @param keyHex kunci 6 byte sebagai hex (12 karakter).
     */
    public static native String dc_load_key_hex(int keyType, int keyIndex, String keyHex);

    /** Autentikasi MIFARE pada slot yang sudah dimuat. */
    public static native String dc_authentication(int keyType, int keyIndex);

    /** Baca blok. Balasan: {@code "0000"} + 32 hex char. */
    public static native String dc_read_hex(int block);

    /** Tulis blok. */
    public static native String dc_write_hex(int block, String dataHex);

    /** Increment value block. */
    public static native String dc_increment(int block, int value);

    /** Decrement value block. */
    public static native String dc_decrement(int block, int value);

    /** Ambil nilai value block. */
    public static native String dc_getvalue(int block);

    /** Perintah mentah ke reader. */
    public static native String dc_pro_commandhex(String commandHex, int timeout);

    /** Perintah APDU mentah (ISO 7816). */
    public static native String dc_procommandInt_hex(String apduHex, int timeout);

    /** Perintah APDU mentah ke slot SAM. */
    public static native String dc_samSendApdu(int slot, String apduHex);

    /** Kontrol LED reader. */
    public static native String dc_ctlled(int led, int on);
    // ── CPU / SAM (reader DECARD dengan CPU onboard) ─────────────────

    /** Set mode CPU reader. */
    public static native String dc_setcpu(int mode);

    /** Reset CPU reader. */
    public static native String dc_cpureset_hex();

    /** Matikan CPU reader. */
    public static native String dc_cpudown();

    /** APDU ke CPU reader. */
    public static native String dc_cpuapduInt_hex(String apduHex);

    /** Set parameter CPU reader. */
    public static native String dc_setcpupara(int a, int b, int c);

    /** Set voltase CPU reader. */
    public static native String dc_SetCpuVoltage(int value);

    /** Triple DES. */
    public static native String dc_tripledes_hex(String data, int mode, String key);

    /** Kontrol LED display reader. */
    public static native String dc_LedDisplay(int a, int b, int c);

    /** Kontrol LED reader. */
    public static native String dc_LedControl(int led);
}
