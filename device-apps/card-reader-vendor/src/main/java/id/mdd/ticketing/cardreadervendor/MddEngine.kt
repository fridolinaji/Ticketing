package id.mdd.ticketing.cardreadervendor

/**
 * ⭐⭐ Kontrak engine ticketing vendor (`libmdd-lib.so`).
 *
 * ⭐ Dipisah dari implementasi native supaya:
 *  - logika bisa diuji di JVM (tanpa tablet),
 *  - adapter `CardReader` tidak pernah menyentuh kelas native langsung.
 */
interface MddEngine {

    /** Kartu yang sedang terbaca. */
    data class CardSnapshot(
        val uid: ByteArray,
        /** Saldo yang terbaca (dalam satuan kartu). */
        val balance: Int,
        /** Tipe kartu. */
        val cardType: Int,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is CardSnapshot) return false
            return balance == other.balance && cardType == other.cardType &&
                uid.contentEquals(other.uid)
        }

        override fun hashCode(): Int =
            31 * (31 * balance + cardType) + uid.contentHashCode()
    }

    /** Aktivasi library ticketing (sekali per aplikasi). */
    fun activateLibrary(): Boolean

    /** Muat kunci MK/MC/WK ke reader. */
    fun loadKeys()

    /** Isi kunci kartu (MK/MC/WK hex). */
    fun setKeys(mk: String, mc: String, wk: String)

    /** Validasi kunci kartu. */
    fun validateKey(key: String): Boolean

    /**
     * Baca kartu yang sedang di-tap.
     *
     * @return snapshot kartu, atau `null` kalau tidak ada kartu.
     */
    fun readCard(timeoutMs: Int): CardSnapshot?

    /** Autentikasi sektor dengan kunci 6 byte. */
    fun authenticateSector(sector: Int, key: ByteArray): Boolean

    /** Baca 1 blok (16 byte). */
    fun readBlock(block: Int): ByteArray

    /** Tulis 1 blok (16 byte). */
    fun writeBlock(block: Int, data: ByteArray): Boolean

    /** Kartu masih ada di reader? */
    fun isCardPresent(): Boolean

    /** Top up saldo (untuk LOKET). */
    fun topUp(sessionId: Int, amount: Int): Boolean

    /** Potong saldo (untuk GATE). */
    fun deduct(sessionId: Int, amount: Int): Boolean

    /** Registrasi/aktivasi kartu (untuk LOKET). */
    fun activateCard(): Boolean
}
