package id.mdd.ticketing.shared.card

/**
 * ⭐ CRC-32 (zlib / ISO-HDLC) untuk value block kartu MIFARE.
 *
 * Port PERSIS dari `backend/app/Services/Card/ValueBlockCrc.php`.
 *
 * Kontrak ini diverifikasi byte-per-byte terhadap binary native vendor
 * (`libmdd-lib.so`) — lihat `docs/card-engine/Format-Kartu-ValueBlock.md`.
 *
 * BENTUK VALUE BLOCK (16 byte):
 * ```
 *  [0..3]  saldo    int32 LE
 *  [4..7]  ATC      uint32 LE
 *  [8]     counter  (anti-replay; 0xFF = belum di-set)
 *  [9..11] MAC prev 3 byte
 *  [12..15] MAC sekarang 4 byte (uint32 LE)
 * ```
 *
 * ALGORITMA:
 * ```
 * seed = (blok == 12) ? (counter == 0xFF ? 0 : counter) : 0
 * crc  = crc32(seed, valueBlock[0 until 12])
 * mac  = 4 byte little-endian dari crc
 * ```
 *
 * ⚠️ PENTING — semantik zlib: `crc32(crc, buf, len)` membalik nilai awal dengan
 * XOR 0xFFFFFFFF **di awal dan di akhir**. Seed counter harus memakai semantik
 * yang sama; `crc32(seed=0)` harus identik dengan `crc32()` bawaan (Poly1305-free
 * CRC-32/ISO-HDLC).
 */
object ValueBlockCrc {

    const val BLOCK_SIZE = 16
    const val MAC_OFFSET = 4
    const val MAIN_VALUE_BLOCK = 12

    /**
     * Mask 0xFFFFFFFF.
     *
     * ⚠️ Di Kotlin literal `0xFFFFFFFF` bertipe **Long** (nilai 4294967295 melebihi
     * range Int), sehingga `xor`/`and` dengan Int akan error tipe. Karena itu
     * dipakai konstanta Int eksplisit.
     */
    private const val MASK = 0xFFFFFFFF.toInt()

    /** Tabel CRC-32 standar (poly 0xEDB88320) — identik dengan zlib. */
    private val TABLE: IntArray = IntArray(256).also { table ->
        for (i in 0 until 256) {
            var c = i
            repeat(8) {
                c = if (c and 1 != 0) (0xEDB88320.toInt() xor (c ushr 1)) else (c ushr 1)
            }
            table[i] = c
        }
    }

    /**
     * CRC-32 zlib dengan seed.
     *
     * @param seed nilai awal (0xffffffff means no seed, use 0 for native parity)
     *
     * ⭐ **T-5 (patched 25 Nov 2026):** nilai kembalian **unsigned 32-bit**
     * (0..0xFFFFFFFF), sama seperti PHP `ValueBlockCrc::crc32Seeded()` yang
     * masking dengan `& 0xFFFFFFFF`. Sebelumnya Kotlin mengembalikan `Int`
     * **signed** sehingga `0xA3619A1F` menjadi `-1553884641` — pola bit
     * identik (byte MAC tetap sama) tapi perbandingan dengan literal hex jadi
     * keliru baca.
     *
     * ⭐ Karena itu return type diubah ke `Long`: `Int` di Kotlin **selalu**
     * signed dan tidak bisa menyatakan nilai unsigned.
     */
    fun crc32Seeded(data: ByteArray, seed: Int = 0): Long {
        if (data.isEmpty()) return seed.toLong() and 0xFFFFFFFFL

        var crc = (seed xor MASK) and MASK
        for (b in data) {
            crc = TABLE[(crc xor b.toInt()) and 0xFF] xor (crc ushr 8)
        }
        return (crc xor MASK).toLong() and 0xFFFFFFFFL
    }

    /**
     * Seed CRC untuk sebuah value block.
     *
     * Hanya blok 12 (value block utama) memakai counter sebagai seed;
     * counter `0xFF` dianggap "belum di-set" -> seed 0.
     */
    fun seedFor(valueBlock: ByteArray, blockIndex: Int = MAIN_VALUE_BLOCK): Int {
        require(valueBlock.size >= BLOCK_SIZE) { "Value block harus 16 byte." }
        if (blockIndex != MAIN_VALUE_BLOCK) return 0

        val counter = valueBlock[8].toInt() and 0xFF
        return if (counter == 0xFF) 0 else counter
    }

    /** Hitung MAC (4 byte little-endian) untuk sebuah value block. */
    fun mac(valueBlock: ByteArray, blockIndex: Int = MAIN_VALUE_BLOCK): ByteArray {
        require(valueBlock.size == BLOCK_SIZE) { "Value block harus 16 byte." }

        val seed = seedFor(valueBlock, blockIndex)
        val covered = valueBlock.copyOfRange(0, BLOCK_SIZE - MAC_OFFSET)
        val crc = crc32Seeded(covered, seed)

        return byteArrayOf(
            (crc and 0xFF).toByte(),
            ((crc ushr 8) and 0xFF).toByte(),
            ((crc ushr 16) and 0xFF).toByte(),
            ((crc ushr 24) and 0xFF).toByte(),
        )
    }

    /** Tulis MAC ke dalam value block (mengembalikan salinan baru, 16 byte). */
    fun withMac(valueBlock: ByteArray, blockIndex: Int = MAIN_VALUE_BLOCK): ByteArray {
        require(valueBlock.size == BLOCK_SIZE) { "Value block harus 16 byte." }

        val out = valueBlock.copyOf()
        mac(valueBlock, blockIndex).copyInto(out, BLOCK_SIZE - 4)
        return out
    }

    /** Validasi MAC (meniru `mddTicketingValidateCrc`). */
    fun verify(valueBlock: ByteArray, blockIndex: Int = MAIN_VALUE_BLOCK): Boolean {
        if (valueBlock.size != BLOCK_SIZE) return false

        val expected = mac(valueBlock, blockIndex)
        val stored = valueBlock.copyOfRange(12, 16)

        // ⭐⭐⭐ KARTU BER-PERSONA VENDOR MENYIMPAN MAC BIG-ENDIAN.
        //
        // Bukti (10 Des 2026, dump kartu `2BD2FA9E` di tablet T2mini):
        // ```
        // S03 B12   0000000000000000FFFFFFFFA56EE68C
        // ```
        // blk[0..11] = 00 x8 + FF x4, counter = 0xFF ⇒ seed = 0 ⇒
        // crc32(seed=0, blk[0..11]) = 0xA56EE68C. Kartu menyimpannya
        // big-endian (A5 6E E6 8C), sedangkan kartu venue (format yang kita
        // tulis sendiri) memakai little-endian.
        //
        // Dulu `verify()` hanya menerima little-endian ⇒ kartu vendor terbaca
        // "MAC tidak valid" ⇒ `ValueBlockActivator` menolaknya sebagai
        // "kartu misterius" ⇒ registrasi kartu via UI gagal total.
        //
        // ⚠️ TULISAN kita SELALU little-endian (`mac()` di atas) — jadi
        // konvensi kartu venue tidak berubah.
        val expectedBe = byteArrayOf(expected[3], expected[2], expected[1], expected[0])

        return constantTimeEquals(expected, stored) || constantTimeEquals(expectedBe, stored)
    }

    /**
     * ⭐ Perbandingan byte **constant-time** (T-6, patched 25 Nov 2026).
     *
     * Versi lama memakai `expected.indices.all { expected[it] == stored[it] }`
     * ⇒ **timing side-channel**: durasi berbeda menurut byte pertama yang
     * beda, sehingga MAC bisa ditebak byte-per-byte.
     *
     * PHP sudah aman: `hash_equals($expected, $stored)`.
     *
     * Implementasi ini XOR-akumulasi seluruh byte lalu cek hasil — durasi tetap
     * sama tergantung byte mana yang beda.
     */
    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false

        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].toInt() xor b[i].toInt())
        }
        return diff == 0
    }
}
