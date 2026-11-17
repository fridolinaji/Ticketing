package id.mdd.ticketing.shared.card

/**
 * ⭐ LOGIKA KARTU — seluruhnya kode KITA (bukan vendor).
 *
 * Bertanggung jawab atas:
 *  1. Autentikasi sektor yang diperlukan
 *  2. Baca value block + **validasi MAC** (kode error 4135 — sama dengan
 *     yang ditulis native vendor saat CRC gagal)
 *  3. Memutakhirkan saldo + **counter anti-replay** + menulis ulang MAC
 *  4. **Read-after-write** — saldo diverifikasi dengan membaca ulang kartu
 *
 * ⭐ Layer ini hanya bergantung pada interface [CardReader], jadi bisa diuji
 * penuh tanpa perangkat (memakai fake reader).
 */
class MifareCardSession(
    private val reader: CardReader,
    private val keys: CardKeys,
    private val counterPolicy: CounterPolicy = CounterPolicy.DEFAULT,
) {

    /**
     * Aturan increment counter anti-replay.
     *
     * ⭐ Nilai default `0..5` mengikuti analisis value block (counter 1 byte,
     * nilai `0xFF` berarti "belum di-set"). ⚠️ **Perlu konfirmasi akhir lewat
     * kartu uji** — kalau ternyata siklusnya berbeda, hanya kelas ini yang
     * berubah.
     */
    data class CounterPolicy(val min: Int = 0, val max: Int = 5) {
        fun next(current: Int): Int {
            if (current == 0xFF) return min
            return if (current >= max) min else current + 1
        }

        companion object {
            val DEFAULT = CounterPolicy()
        }
    }

    /** Hasil pembacaan kartu. */
    data class Balance(
        val handle: CardHandle,
        val valueBlock: ValueBlock,
        val block: Int = MifareLayout.MAIN_VALUE_BLOCK,
    ) {
        val balance: Int get() = valueBlock.balance
        val counter: Int get() = valueBlock.counter
    }

    private var authenticatedSector: Int? = null

    /**
     * Baca saldo kartu.
     *
     * @throws CardException dengan kode 65488 / 20481 / 20485 / 4135
     */
    fun readBalance(timeoutMs: Int = 5000): Balance {
        val handle = reader.findCard(timeoutMs) ?: throw CardException.notFound()

        if (handle.tech != CardTech.MIFARE_CLASSIC) {
            throw CardException(CardException.WRONG_CARD_TYPE, "Kartu bukan MIFARE Classic")
        }

        val block = MifareLayout.MAIN_VALUE_BLOCK
        authenticateSector(handle, MifareLayout.sectorOf(block))

        val raw = readBlock(handle, block)
        val vb = ValueBlock().parse(raw)

        // ⭐ Validasi MAC — kode 4135 sama seperti native vendor.
        if (!ValueBlockCrc.verify(raw, block)) {
            throw CardException.crcFailed()
        }

        return Balance(handle, vb, block)
    }

    /**
     * Tambah saldo kartu.
     *
     * @param amount rupiah (positif)
     */
    fun topUp(amount: Int, timeoutMs: Int = 5000): Balance {
        require(amount > 0) { "Nominal top-up harus > 0" }

        val current = readBalance(timeoutMs)
        val updated = current.valueBlock
            .copy(balance = current.balance + amount)
            .signedWithCounter(counterPolicy.next(current.counter))

        writeAndVerify(current.handle, current.block, updated)

        return Balance(current.handle, updated, current.block)
    }

    /**
     * Kurangi saldo kartu.
     *
     * @throws CardException kode 4106 bila saldo tidak cukup
     */
    fun deduct(amount: Int, timeoutMs: Int = 5000): Balance {
        require(amount > 0) { "Nominal potong harus > 0" }

        val current = readBalance(timeoutMs)

        if (current.balance < amount) {
            throw CardException.insufficientFund(
                "Saldo ${current.balance} tidak cukup untuk ${amount}"
            )
        }

        val updated = current.valueBlock
            .copy(balance = current.balance - amount)
            .signedWithCounter(counterPolicy.next(current.counter))

        writeAndVerify(current.handle, current.block, updated)

        return Balance(current.handle, updated, current.block)
    }

    // ── internal ──────────────────────────────────────────────────────────

    private fun authenticateSector(handle: CardHandle, sector: Int) {
        if (authenticatedSector == sector) return

        val ok = reader.authenticate(handle, sector, keys.keyFor(sector))
        if (!ok) {
            authenticatedSector = null
            throw CardException.authFailed("Autentikasi sector $sector gagal")
        }
        authenticatedSector = sector
    }

    private fun readBlock(handle: CardHandle, block: Int): ByteArray {
        val raw = try {
            reader.readBlock(handle, block)
        } catch (e: CardException) {
            throw e
        } catch (e: Exception) {
            throw CardException(CardException.MIFARE_READ, "Gagal membaca blok $block: ${e.message}", e)
        }

        if (raw.size != ValueBlockCrc.BLOCK_SIZE) {
            throw CardException.readFailed("Blok $block panjangnya ${raw.size}, harusnya 16")
        }
        return raw
    }

    private fun writeAndVerify(handle: CardHandle, block: Int, updated: ValueBlock) {
        val raw = updated.toRaw()

        val ok = try {
            reader.writeBlock(handle, block, raw)
        } catch (e: CardException) {
            throw e
        } catch (e: Exception) {
            throw CardException(CardException.MIFARE_WRITE, "Gagal menulis blok $block: ${e.message}", e)
        }

        if (!ok) {
            throw CardException.writeFailed("Penulisan blok $block ditolak reader")
        }

        // ⭐ READ-AFTER-WRITE — pastikan saldo benar-benar tersimpan di kartu.
        val back = readBlock(handle, block)
        if (!ValueBlockCrc.verify(back, block)) {
            throw CardException.crcFailed("MAC tidak valid setelah tulis (blok $block)")
        }

        val vbBack = ValueBlock().parse(back)
        if (vbBack.balance != updated.balance) {
            throw CardException.writeFailed(
                "Saldo setelah tulis ${vbBack.balance} != ${updated.balance}"
            )
        }
    }
}
