package id.mdd.ticketing.shared.card

import id.mdd.ticketing.shared.api.TicketingCode

/**
 * ⭐ INTERFACE I/O KARTU — milik KITA.
 *
 * ⭐⭐⭐ PEMISAHAN TANGGUNG JAWAB (keputusan Aji, Sesi 54):
 * **hardware reader tidak diganti, hanya software-nya yang dibangun ulang.**
 * Auth Crypto1 MIFARE dikerjakan **firmware reader** (bukti: `mifareAuth` di
 * `libnative-lib.so` cuma JNI wrapper ke method Java reader), sehingga
 * menulis ulang Crypto1 sendiri sia-sia dan berisiko tidak kompatibel dengan
 * hardware.
 *
 * Maka:
 *  - **Adapter** (implementasi `CardReader` di atas SDK reader vendor) adalah
 *    SATU-SATUNYA modul yang terikat vendor.
 *  - **Seluruh logika kartu** — value block, counter, MAC/CRC, state machine
 *    alur gate/loket — adalah kode KITA di atas interface ini.
 *
 * Konsekuensi arsitektur: bila lisensi/SDK reader berubah, **hanya modul
 * adapter** yang diganti; logika kartu kita tetap utuh.
 */
interface CardReader {

    /** Cari kartu yang sedang di-tap. Null kalau tidak ada dalam `timeoutMs`. */
    fun findCard(timeoutMs: Int = 5000): CardHandle?

    /** Autentikasi sektor dengan kunci 6 byte. */
    fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean

    /** Baca 1 blok (16 byte). */
    fun readBlock(handle: CardHandle, block: Int): ByteArray

    /** Tulis 1 blok (16 byte). */
    fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean

    /** Kartu masih di posisi? */
    fun isPresent(handle: CardHandle): Boolean

    /**
     * ⭐⭐⭐ Lepaskan kartu dari reader setelah selesai dipakai.
     *
     * Dipanggil setelah operasi kartu **gagal** (mis. aktivasi ditolak).
     * Tanpa ini, kartu tertinggal dalam state *selected* ⇒ anti-collision
     * berikutnya selalu balas `1003` ⇒ reader tidak bisa membaca kartu lagi
     * (gejala lapangan 4 Des 2026: "klik daftarkan → reader mati").
     *
     * Implementasi default = no-op (aman untuk fake reader / test).
     */
    fun release(handle: CardHandle) = Unit

    /**
     * ⭐⭐⭐ Jalankan operasi kartu sebagai **satu rangkaian atomik**.
     *
     * ⛔ MASALAH YANG DISELESAIKAN (lapangan 4 Des 2026):
     *    "klik tombol registrasi → notif gagal" lalu
     *    "reader tidak mau membaca kartu lagi".
     *
     *    Poller reader memindai kartu tiap ±400 ms. Bila tiap panggilan
     *    reader dikunci **saja-saja**, poller bisa menyela **di tengah**
     *    rangkaian `findCard` → `authenticate` → `readBlock`:
     *      - `dc_reset()` dari poller melepas kartu yang sedang
     *        diautentikasi ⇒ pembacaan blok gagal;
     *      - kartu tertinggal dalam state *selected* ⇒ anti-collision
     *        berikutnya selalu `1003` ⇒ reader tidak pernah pulih.
     *
     * ✅ Kontrak: seluruh rangkaian kartu (cari → auth → baca → tulis)
     *    dijalankan di bawah **satu** kunci, sehingga poller tidak
     *    bisa menyela di antaranya.
     *
     * ⭐ Default = tanpa locking (aman untuk test double / reader palsu).
     *    Implementasi production overriding method ini.
     */
    fun <T> withExclusiveAccess(block: () -> T): T = block()
}

/** Handle kartu yang sedang dipegang. */
data class CardHandle(
    val uid: ByteArray,
    val tech: CardTech,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CardHandle) return false
        return tech == other.tech && uid.contentEquals(other.uid)
    }

    override fun hashCode(): Int = 31 * uid.contentHashCode() + tech.hashCode()

    /** UID sebagai hex uppercase — format yang dipakai di log & server. */
    fun uidHex(): String = uid.joinToString("") { "%02X".format(it) }
}

enum class CardTech {
    MIFARE_CLASSIC,
    DESFIRE,
    UNKNOWN,
}

/**
 * ⭐ Error operasi kartu.
 *
 * Kode memakai nilai `TicketingCode` yang sama dengan server & APK existing,
 * supaya error yang tampil di device sama dengan yang dipahami server.
 */
class CardException(
    val ticketingCode: Int,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {

    companion object {
        const val CRC_ERROR = 4135
        const val MIFARE_AUTH = 20481
        const val WRONG_CARD_TYPE = 20482
        const val MIFARE_READ = 20485
        const val MIFARE_WRITE = 20486
        const val CARD_NOT_FOUND = 65488

        /**
         * ⭐ **T-7 (patched 25 Nov 2026):** kode "saldo tidak cukup" harus
         * **4099** — sama seperti vendor (`TicketingCode.java:27`) dan server
         * PHP (`App\Support\Prepaid\TicketingCode`). Sebelumnya `4106` yang
         * adalah konstanta Android (`FragmentTransaction.TRANSIT_FRAGMENT_FADE`),
         * sehingga server tidak mengenali `ERROR_INSUFFICIENT_FUND` ⇒ operator
         * melihat "Unknown error" alih-alih "saldo tidak cukup".
         */
        const val INSUFFICIENT_FUND = TicketingCode.ERROR_INSUFFICIENT_FUND

        fun authFailed(message: String = "Autentikasi sektor gagal") =
            CardException(MIFARE_AUTH, message)

        fun readFailed(message: String = "Gagal membaca blok") =
            CardException(MIFARE_READ, message)

        fun writeFailed(message: String = "Gagal menulis blok") =
            CardException(MIFARE_WRITE, message)

        fun crcFailed(message: String = "MAC value block tidak valid") =
            CardException(CRC_ERROR, message)

        fun notFound(message: String = "Kartu tidak ditemukan") =
            CardException(CARD_NOT_FOUND, message)

        /**
         * ⭐ 28 Des 2026 — reader belum siap (tidak ter-enumerate / izin USB).
         */
        fun readerNotReady(message: String = "Reader belum siap — periksa koneksi reader lalu coba lagi.") =
            CardException(TicketingCode.ERROR_READER_NOT_READY, message)

        /**
         * ⭐ 28 Des 2026 — pembacaan melewati batas waktu.
         */
        fun readTimeout(message: String = "Pembacaan kartu melebihi batas waktu — coba tap ulang.") =
            CardException(TicketingCode.ERROR_READER_TIMEOUT, message)

        /**
         * ⭐ 28 Des 2026 — reader sedang dipakai operasi lain (single-flight).
         */
        fun readerBusy(message: String = "Reader sedang dipakai operasi lain — tunggu sebentar lalu tap ulang.") =
            CardException(TicketingCode.ERROR_READER_BUSY, message)

        fun insufficientFund(message: String = "Saldo tidak cukup") =
            CardException(INSUFFICIENT_FUND, message)
    }
}
