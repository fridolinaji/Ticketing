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

    /**
     * ⭐⭐⭐ DYNAMIC READER (28 Des 2026) — apakah reader USB bisa dipakai?
     *
     * Default `true` supaya test double tidak perlu adaptasi.
     */
    fun isReaderAvailable(): Boolean = true

    /** ⭐ Deskripsi singkat reader untuk diagnostik (tanpa data sensitif). */
    fun readerDescription(): String = "DECARD_USB"

    /**
     * ⭐⭐⭐ Jalankan operasi kartu sebagai SATU rangkaian atomik.
     *
     * ⛔ Tanpa ini, poller (scan ±400 ms) bisa menyela di tengah
     *    rangkaian `findCard` → `authenticate` → `readBlock` dan
     *    melepas kartu yang sedang diautentikasi (`dc_reset`).
     *
     * @see id.mdd.ticketing.shared.card.CardReader.withExclusiveAccess
     */
    fun <T> withExclusiveAccess(block: () -> T): T

    /** Aktivasi library ticketing (sekali per aplikasi). */
    fun activateLibrary(): Boolean

    /** Muat kunci MK/MC/WK ke reader. */
    fun loadKeys()

    /**
     * ⭐⭐⭐ PASANG RUNTIME KEY OTORITATIF ke engine native.
     *
     * ⭐ Ini adalah output **key ceremony**: master key yang dipegang server
     * (`KeyMaterial`) dan dikirim terenkripsi ke device. Setelah terpasang,
     * `getMKey()` native akan mengembalikan material yang sama ⇒ device dan
     * server talking about the SAME key.
     *
     * ⚠️ Implementasi native memakai `setRandom(runtime key)` — sesuai
     * kontrak `DebugCertificate` (server) yang menyatakan:
     * > Device mendekripsi → dapat runtime key → memanggil `setRandom(runtime key)`
     * → runtime key itu yang dipakai untuk enkripsi/dekripsi KARTU.
     *
     * @param runtimeKey 24 byte (master key otoritatif).
     * @return true kalau berhasil dipasang.
     */
    fun installRuntimeKey(runtimeKey: ByteArray): Boolean

    /**
     * ⭐⭐⭐ **BUKTI PARITY** device ↔ server untuk kunci 3DES.
     *
     * ⭐ Ini adalah pembuktian yang **benar** untuk kunci 3DES — bukan
     * `setRandom`. Disassembly `getKeyJNI` (`libnative-lib.so` @ `0x3d8bc`)
     * menunjukkan fungsi itu **tanpa cabang**: ia selalu memuat 24 byte dari
     * `.rodata` @ `0x7d036`, dan 24 byte itu **sha256-identik** dengan
     * `material->key()` yang dipegang server.
     *
     * ⇒ Parity 3DES **sudah ada secara bawaan**; tidak perlu memasang apa pun.
     *
     * ⚠️ Nilai kunci **tidak pernah** dicetak — caller hanya boleh mencatat
     *   panjang & sidik jari non-reversible.
     *
     * @param runtimeKey 24 byte material dari server (hasil key ceremony).
     * @return true kalau kunci yang dibaca native identik dengan `runtimeKey`.
     */
    fun verifyRuntimeKeyParity(runtimeKey: ByteArray): Boolean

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

    /**
     * ⭐⭐⭐ Lepaskan kartu dari reader (`dc_halt` + `dc_reset`).
     *
     * Pemakaian:
     * - setelah operasi kartu gagal (aktivasi ditolak, MAC tak cocok);
     * - setelah selesai memakai kartu di dalam satu rangkaian atomik.
     */
    fun releaseCard()

    /**
     * Registrasi/aktivasi kartu TIDAK lagi lewat vendor JNI.
     *
     * Jalur vendor (`mddTicketingActivate` + `mddTicketingValidateKeyJNI`)
     * membutuhkan hierarki kunci vendor (MK/MC/WK) yang tidak tersedia ⇒
     * tidak bisa dipakai. Aktivasi sekarang memakai jalur internal kita:
     * `id.mdd.ticketing.shared.card.ValueBlockActivator` (tulis value block
     * awal yang valid).
     */
}
