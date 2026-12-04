package id.mdd.ticketing.shared.card

/**
 * ⭐ Test double untuk [CardReader].
 *
 * ⭐ Memungkinkan seluruh logika kartu (MAC, counter, read-after-write)
 * diuji **tanpa perangkat** — persis tujuan interface `CardReader` milik kita.
 */
class FakeCardReader(
    private val blocks: MutableMap<Int, ByteArray> = mutableMapOf(),
    private val tech: CardTech = CardTech.MIFARE_CLASSIC,
    private val uid: ByteArray = ByteArray(7) { 0x11 },
) : CardReader {

    /** Sector yang berhasil diautentikasi. */
    val authenticatedSectors = mutableListOf<Int>()

    /** Kunci yang dipakai untuk autentikasi. */
    val usedKeys = mutableListOf<ByteArray>()

    /** Jumlah panggilan tulis. */
    var writeCount = 0
        private set

    /** ⭐ Blok yang sudah ditulis (urutan penulisan) — untuk asserting "hanya blok 12". */
    val writtenBlocks = mutableListOf<Int>()

    /** ⭐ true kalau `writeBlock` dipanggil dari dalam scope exclusive. */
    var writeInsideExclusive: Boolean = false
        private set

    /** Block yang harus gagal ditulis (untuk simulasi error). */
    var failWriteBlocks: Set<Int> = emptySet()

    /** Block yang harus gagal dibaca. */
    var failReadBlocks: Set<Int> = emptySet()

    /** Autentikasi selalu gagal? */
    var authAlwaysFails: Boolean = false

    /** Kartu tidak ditemukan? */
    var cardAbsent: Boolean = false

    /**
     * Simulasi reader yang sedang "sibuk" — dipakai untuk membuktikan bahwa
     * rangkaian kartu dijalankan sebagai SATU bagian atomik.
     */
    var busyDuringFindCard: Boolean = false

    /** Berapa kali `withExclusiveAccess` dipanggil. */
    var exclusiveCallCount: Int = 0
        private set

    /** true kalau `findCard` dipanggil dari dalam scope exclusive. */
    var findCardInsideExclusive: Boolean = false
        private set

    override fun findCard(timeoutMs: Int): CardHandle? {
        if (insideExclusive) findCardInsideExclusive = true
        return if (cardAbsent) null else CardHandle(uid, tech)
    }

    /** true selama blok `withExclusiveAccess` sedang berjalan. */
    var insideExclusive: Boolean = false
        private set

    override fun <T> withExclusiveAccess(block: () -> T): T {
        exclusiveCallCount++
        val previous = insideExclusive
        insideExclusive = true
        try {
            return block()
        } finally {
            insideExclusive = previous
        }
    }

    override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean {
        usedKeys += key.copyOf()
        if (authAlwaysFails) return false
        authenticatedSectors += sector
        return true
    }

    override fun readBlock(handle: CardHandle, block: Int): ByteArray {
        if (block in failReadBlocks) throw CardException.readFailed("simulasi gagal baca blok $block")
        return blocks[block]?.copyOf() ?: throw CardException.readFailed("blok $block kosong")
    }

    override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
        if (insideExclusive) writeInsideExclusive = true
        writeCount++
        writtenBlocks += block
        if (block in failWriteBlocks) return false
        blocks[block] = data.copyOf()
        return true
    }

    override fun isPresent(handle: CardHandle): Boolean = !cardAbsent

    override fun release(handle: CardHandle) {
        releaseCount++
        released = true
    }

    /**
     * Isi blok dengan value block yang sudah bertanda tangan MAC.
     *
     * ⭐ **T-4 (patched 25 Nov 2026):** MAC harus dihitung dengan `blockIndex`
     * yang SAMA dengan blok yang di-seed. Sebelumnya selalu memakai default
     * (blok 12) ⇒ untuk blok 13/14, seed CRC berbeda (0 vs counter) ⇒
     * MAC yang di-seed tidak valid untuk blok tsb dan reader akan menolaknya
     * dengan CRC error — padahal kartu-nya baik-baik saja.
     */
    fun seedValueBlock(block: Int, balance: Int, counter: Int = 0, atc: Int = 0) {
        val vb = ValueBlock(
            balance = balance,
            atc = atc,
            counter = counter,
            previousMac = ByteArray(3),
            mac = ByteArray(4),
        )
        blocks[block] = ValueBlockCrc.withMac(vb.toRaw(), block)
    }

    /** Isi blok dengan byte mentah (untuk simulasi MAC rusak). */
    fun seedRaw(block: Int, raw: ByteArray) {
        blocks[block] = raw.copyOf()
    }

    /** ⭐ Jumlah kartu yang dilepas (`release()` dipanggil). */
    var releaseCount = 0
        private set

    /** ⭐ True kalau `release()` dipanggil. */
    var released: Boolean = false
        private set

    /** Baca state kartu saat ini. */
    fun currentValueBlock(block: Int = MifareLayout.MAIN_VALUE_BLOCK): ValueBlock =
        ValueBlock().parse(blocks.getValue(block))

    /** ⭐ Baca byte mentah sebuah blok (null kalau belum pernah ditulis). */
    fun rawBlock(block: Int): ByteArray? = blocks[block]?.copyOf()
}
