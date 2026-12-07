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

    /**
     * ⭐⭐⭐ DETEKSI KARTU SAJA — tanpa autentikasi, tanpa verifikasi MAC.
     *
     * ⭐ Dipakai oleh alur **registrasi/aktivasi** kartu. Vendor
     * (`MifareTicketing.activateLibrary`) juga begini: `findCard` dulu,
     * baru `mddTicketingActivate`, baru baca value block.
     *
     * ⚠️ Value block kartu yang BELUM diaktivasi belum punya MAC valid ⇒
     *   `readBalance()` pada kartu seperti itu gagal dengan CRC error
     *   (bukti operator 4 Des 2026: "klik tombol registrasi → notif gagal").
     */
    fun detectCard(timeoutMs: Int = 5000): CardHandle {
        // ⭐ `findCard` = kartu di-select ulang ⇒ state autentikasi di reader
        //   bisa ikut ter-reset ⇒ cache auth WAJIB di-invalidasi dulu.
        invalidateAuth()
        return reader.findCard(timeoutMs) ?: throw CardException.notFound()
    }

    /**
     * ⭐⭐⭐ Jalankan rangkaian kartu sebagai SATU bagian atomik.
     *
     * @see id.mdd.ticketing.shared.card.CardReader.withExclusiveAccess
     */
    fun <T> withExclusiveAccess(block: () -> T): T = reader.withExclusiveAccess(block)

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
     * @param block blok value block yang dibaca (default = blok utama 12).
     *   ⭐ Parameter ini WAJIB ada: nilai block di kartu MDD berada di sektor 3
     *   (blok 12/13/14) **dan** blok gate di sektor 5/6 (blok 20-22 / 24-26).
     *   Seed CRC hanya memakai counter pada blok 12 — blok lain memakai seed 0.
     *   Kalau blok tidak diteruskan, MAC yang ditulis dan yang diverifikasi
     *   memakai seed berbeda ⇒ CRC error palsu (temuan T-4).
     *
     * @throws CardException dengan kode 65488 / 20481 / 20485 / 4135
     */
    fun readBalance(timeoutMs: Int = 5000, block: Int = MifareLayout.MAIN_VALUE_BLOCK): Balance =
        // ⭐⭐⭐ ATOMIK: `findCard` → `authenticate` → `readBlock` jalan dalam
        // satu scope ⇒ poller (±400 ms) tidak bisa menyela di tengah dan
        // melepas kartu yang sedang diautentikasi (`dc_reset`).
        reader.withExclusiveAccess {
            readBalanceLocked(timeoutMs, block)
        }

    private fun readBalanceLocked(timeoutMs: Int, block: Int): Balance {
        // ⭐⭐⭐ `findCard` me-*select ulang* kartu (anti-collision) ⇒ state
        //   autentikasi di reader ikut ter-reset (vendor `dc_halt`/`dc_reset`
        //   saat recovery). Cache auth WAJIB di-invalidasi SEBELUM select ⇒
        //   `authenticateSector()` di bawah selalu mengulang autentikasi.
        invalidateAuth()
        val handle = reader.findCard(timeoutMs) ?: throw CardException.notFound()

        if (handle.tech != CardTech.MIFARE_CLASSIC) {
            throw CardException(CardException.WRONG_CARD_TYPE, "Kartu bukan MIFARE Classic")
        }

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
     * @param block blok value block yang ditulis (default = blok utama 12).
     *   ⭐ Diteruskan ke penandatanganan supaya seed CRC konsisten dengan
     *   seed verifikasi (temuan T-4).
     */
    fun topUp(
        amount: Int,
        timeoutMs: Int = 5000,
        block: Int = MifareLayout.MAIN_VALUE_BLOCK,
    ): Balance {
        require(amount > 0) { "Nominal top-up harus > 0" }

        // ⭐⭐⭐ ATOMIK: baca → tulis → verifikasi-read-back dalam satu scope.
        return reader.withExclusiveAccess {
            val current = readBalanceLocked(timeoutMs, block)
            val updated = current.valueBlock
                .copy(balance = current.balance + amount)
                .signedWithCounter(counterPolicy.next(current.counter), block)

            writeAndVerify(current.handle, current.block, updated)

            Balance(current.handle, updated, current.block)
        }
    }

    /**
     * Kurangi saldo kartu.
     *
     * @param block blok value block yang ditulis (default = blok utama 12).
     *   ⭐ Diteruskan ke penandatanganan (temuan T-4).
     *
     * @throws CardException kode 4099 bila saldo tidak cukup
     */
    fun deduct(
        amount: Int,
        timeoutMs: Int = 5000,
        block: Int = MifareLayout.MAIN_VALUE_BLOCK,
    ): Balance {
        require(amount > 0) { "Nominal potong harus > 0" }

        // ⭐⭐⭐ ATOMIK: baca → tulis → verifikasi-read-back dalam satu scope.
        return reader.withExclusiveAccess {
            val current = readBalanceLocked(timeoutMs, block)

            if (current.balance < amount) {
                throw CardException.insufficientFund(
                    "Saldo ${current.balance} tidak cukup untuk ${amount}"
                )
            }

            val updated = current.valueBlock
                .copy(balance = current.balance - amount)
                .signedWithCounter(counterPolicy.next(current.counter), block)

            writeAndVerify(current.handle, current.block, updated)

            Balance(current.handle, updated, current.block)
        }
    }

    // ── internal ──────────────────────────────────────────────────────────

    /**
     * ⭐⭐⭐ **Invalidasi cache autentikasi.**
     *
     * WAJIB dipanggil setiap kali kartu **di-select ulang** (setiap
     * `findCard`) dan setelah setiap penulisan blok.
     *
     * ⛔ BUG LAPANGAN (D2 Mini, 7 Des 2026): top-up gagal padahal registrasi
     *    kartu BERHASIL. `ValueBlockActivator` selesai dengan auth sektor 3
     *    sukses, lalu `CardService.topUp()` → `readBalance()` → `findCard()`
     *    (re-select / anti-collision) ⇒ **state autentikasi di reader ikut
     *    ter-reset** (vendor `dc_halt`/`dc_reset` saat recovery). Tapi cache
     *    `authenticatedSector` di lapisan ini tidak pernah di-reset ⇒
     *    `authenticateSector()` cache-hit ⇒ auth DILEWATI ⇒ `dc_read_hex`
     *    tanpa autentikasi ⇒ status `FFFF` ⇒ top-up gagal.
     *
     * ✅ Aturan: **setiap `findCard` = kartu baru ter-select = auth diulang.**
     */
    private fun invalidateAuth() {
        authenticatedSector = null
    }

    private fun authenticateSector(handle: CardHandle, sector: Int) {
        if (authenticatedSector == sector) return

        val ok = reader.authenticate(handle, sector, keys.keyFor(sector))
        if (!ok) {
            authenticatedSector = null
            throw CardException.authFailed("Autentikasi sector $sector gagal")
        }
        authenticatedSector = sector
    }

    /**
     * ⭐ Autentikasi ulang **tanpa melempar error** — dipakai setelah tulis.
     *
     * Menulis value block bisa mem-invalidasi state autentikasi di reader.
     * Bila autentikasi ulang gagal, read-after-write tetap dijalankan: read
     * hanya bisa sukses kalau state auth reader masih valid — jadi kegagalan
     * auth tidak perlu jadi error tersendiri (penulisan sudah terjadi).
     */
    private fun refreshAuth(handle: CardHandle, sector: Int) {
        invalidateAuth()
        val ok = try {
            reader.authenticate(handle, sector, keys.keyFor(sector))
        } catch (e: Exception) {
            false
        }
        if (ok) authenticatedSector = sector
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

        // ⭐ Tulis bisa mem-invalidasi state autentikasi di reader ⇒ cache
        //   di-reset + autentikasi diulang SEBELUM read-after-write.
        refreshAuth(handle, MifareLayout.sectorOf(block))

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
