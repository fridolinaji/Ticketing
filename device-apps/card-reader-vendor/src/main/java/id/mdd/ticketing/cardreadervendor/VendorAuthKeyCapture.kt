package id.mdd.ticketing.cardreadervendor

import java.util.concurrent.CopyOnWriteArrayList

/**
 * PENANGGAP KUNCI SEKTOR TURUNAN (dari native ke HAL Java).
 *
 * ⭐⭐⭐ FAKTA PENTING (Sesi C Tahap 2H, 5 Des 2026)
 * ---------------------------------------------------
 * ketika native `libnative-lib.so` ingin mengautentikasi sebuah sektor
 * MIFARE, ia memanggil balik ke Java lewat
 * `halDriver.Javam1Auth(byte block, byte keyType, byte[] key, ...)`
 * -> `dcard_d8_nDriver.m1Auth(...)`.
 *
 * Arti: **kunci sektor 6 byte yang dipakai native dikirim ke lapisan Java
 * kita sendiri**. Selama ini kita membuang begitu saja, padahal itulah
 * satu-satunya jalan sah untuk mengautentikasi sektor yang tidak lagi
 * "dipalsukan" dari statis.
 *
 * ⭐⭐⭐ ATURAN MUTLAK
 * -------------------
 * - Nilai kunci **TIDAK PERNAH** dicetak ke log, tidak disimpan ke disk,
 *   tidak dikirim ke server.
 * - Hanya panjang + sidik jari non-reversible (SHA-256 3 byte) yang boleh
 *   tampil di log.
 * - Penyimpanan hanya di memori proses, dibersihkan saat probe selesai.
 * - Penangkapan hanya aktif kalau `enable()` dipanggil (default OFF) supaya
 *   jalur produksi tidak pernah menahan byte kunci.
 */
object VendorAuthKeyCapture {

    /**
     * Satu peristiwa autentikasi yang dilaporkan native.
     *
     * @property block nomor blok yang dituju (mis. 4).
     * @property keyType 0 = key A, 4 = key B (konvensi DECARD).
     * @property key kunci sektor 6 byte turunan native (rahasia, tak dicetak).
     */
    data class AuthAttempt(
        val block: Int,
        val keyType: Int,
        val key: ByteArray,
    ) {
        override fun equals(other: Any?): Boolean =
            other is AuthAttempt && block == other.block &&
                keyType == other.keyType && key.contentEquals(other.key)

        override fun hashCode(): Int =
            (block * 31 + keyType) * 31 + key.contentHashCode()
    }

    private val attempts = CopyOnWriteArrayList<AuthAttempt>()

    /** true = native boleh mencatat auth ke memori. */
    @Volatile
    var enabled: Boolean = false
        private set

    /** Nyalakan penangkapan. Kosongkan dulu supaya tidak ada data lama. */
    fun enable() {
        attempts.clear()
        enabled = true
    }

    /** Matikan penangkapan dan buang semua byte kunci dari memori. */
    fun disable() {
        enabled = false
        attempts.clear()
    }

    /**
     * Dipanggil dari `dcard_d8_nDriver.m1Auth` (layer HAL).
     *
     * Hanya menerima kunci yang panjangnya tepat 6 byte (kunci sektor
     * MIFARE). Kunci 16 byte (working key) atau array rusak diabaikan.
     */
    fun record(block: Int, keyType: Int, key: ByteArray?) {
        if (!enabled) return
        if (key == null || key.size != 6) return
        attempts.add(AuthAttempt(block, keyType, key.copyOf()))
    }

    /** Salinan seluruh peristiwa auth yang tertangkap. */
    fun snapshot(): List<AuthAttempt> = attempts.toList()

    /** Jumlah auth yang tertangkap. */
    fun count(): Int = attempts.size
}
