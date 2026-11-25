package id.mdd.ticketing.shared.card

/**
 * ⭐ Test double yang **meniru(reader sungguhan)** — bisa dipakai untuk
 * menyimulasikan *tap* kartu berurutan tanpa perangkat.
 *
 * ⭐ Berbeda dengan [FakeCardReader] (yang statis), yang ini:
 *  1. Menyimpan **riwayat tap** (tap ke-1, ke-2, ...) ⇒ bisa diuji
 *     *anti tap-ganda*.
 *  2. Bisa **gagal pada tap tertentu** ⇒ bisa diuji rollback & error.
 *  3. Bisa **menyuntikkan byteane** ⇒ bisa disimulasikan kartu nakal.
 *
 * ⚠️ **Kegunaan utama:** membuktikan aturan §1 design doc (potong → catat → buka)
 * **sebelum** kartu fisik & reader tersedia.
 */
class ScriptedCardReader(
    private val uid: ByteArray = ByteArray(7) { 0x11 },
    private val tech: CardTech = CardTech.MIFARE_CLASSIC,
) : CardReader {

    /** Balok di kartu (blok → 16 byte). */
    private val blocks = mutableMapOf<Int, ByteArray>()

    /** Sector yang sudah diautentikasi. */
    val authenticatedSectors = mutableListOf<Int>()

    /** Kunci yang dipakai per autentikasi. */
    val usedKeys = mutableListOf<ByteArray>()

    /** Jumlah penulisan blok. */
    var writeCount = 0
        private set

    /** Riwayat tap: setiap entri = UID hex dari tap tersebut. */
    val tapHistory = mutableListOf<String>()

    /** Tap yang harus GAGAL (1-based index → tap ke-N gagal). */
    var failingTap: Int? = null

    /** Error yang dilempar saat tap gagal. */
    var failException: () -> CardException = { CardException.notFound("simulasi: kartu tidak ditemukan") }

    /** Kartu absen setelah tap ke-N (untuk simulasi kartu dicabut). */
    var absentAfterTap: Int? = null

    /** Sector → kunci kustom (opsional). */
    var sectorKeys: Map<Int, ByteArray> = emptyMap()

    /** Blok yang harus gagal ditulis. */
    var failWriteBlocks: Set<Int> = emptySet()

    // ── CardReader ───────────────────────────────────────────────────────

    override fun findCard(timeoutMs: Int): CardHandle? {
        val tapNumber = tapHistory.size + 1

        if (absentAfterTap != null && tapNumber > absentAfterTap!!) return null

        if (failingTap == tapNumber) {
            tapHistory.add("<gagal>")
            throw failException()
        }

        tapHistory.add(uid.joinToString("") { "%02X".format(it) })
        return CardHandle(uid, tech)
    }

    override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean {
        usedKeys += key.copyOf()
        authenticatedSectors += sector
        return true
    }

    override fun readBlock(handle: CardHandle, block: Int): ByteArray =
        blocks[block]?.copyOf() ?: throw CardException.readFailed("blok $block kosong")

    override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
        writeCount++
        if (block in failWriteBlocks) return false
        blocks[block] = data.copyOf()
        return true
    }

    override fun isPresent(handle: CardHandle): Boolean = true

    // ── helper skenario ──────────────────────────────────────────────────

    /** Isi blok dengan value block bertanda tangan MAC yang valid. */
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

    /** Isi blok dengan byte mentah. */
    fun seedRaw(block: Int, raw: ByteArray) {
        blocks[block] = raw.copyOf()
    }

    /** Baca value block saat ini dari kartu. */
    fun currentValueBlock(block: Int = MifareLayout.MAIN_VALUE_BLOCK): ValueBlock =
        ValueBlock().parse(blocks.getValue(block))

    /** Berapa kali kartu ditap (termasuk tap yang gagal). */
    val tapCount: Int get() = tapHistory.size
}
