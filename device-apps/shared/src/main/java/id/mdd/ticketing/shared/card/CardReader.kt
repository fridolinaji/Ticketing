package id.mdd.ticketing.shared.card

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
        const val INSUFFICIENT_FUND = 4106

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

        fun insufficientFund(message: String = "Saldo tidak cukup") =
            CardException(INSUFFICIENT_FUND, message)
    }
}
