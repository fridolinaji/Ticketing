package id.mdd.ticketing.shared.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ Uji engine kartu Kotlin — harus identik dengan implementasi PHP
 * (`ValueBlockCrcTest.php`) dan dengan native vendor.
 *
 * ⭐ Vektor di bawah DIHASILKAN oleh implementasi PHP (otoritatif) dan
 *    di-lock di sini — jadi parity PHP <-> Kotlin dijamin, bukanebak.
 */
class ValueBlockCrcTest {

    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** Vektor acuan: hasil dari `ValueBlockCrc::crc32Seeded()` (PHP). */
    @Test
    fun `crc32 seeded matches php reference vectors`() {
        val vectors = listOf(
            // ⭐ ORACLE NATIVE: mddTicketingGenerateCrc -> crc32(0, 0xFF x 12)
            Triple("ffffffffffffffffffffffff", 0, 0xBB99FF8A.toLong() and 0xFFFFFFFFL),
            Triple("03b8ab1905dbef26", 0, 0x5BF58DAE.toLong() and 0xFFFFFFFFL),
            Triple("3628dbbb26f7d861650c890d", 1, 0x1F16535B.toLong() and 0xFFFFFFFFL),
            Triple("1e8c333e66f230cd27c9d1ed806a3b04", 2, 0x8B89A0D1.toLong() and 0xFFFFFFFFL),
            Triple("f22bbfe0c1281c8a427c7f43e54e737fc5e73921", 3, 0xA3619A1F.toLong() and 0xFFFFFFFFL),
            Triple("477ab219bc78226a0608c222358ea34efa61bf03da3937e31e548b381a199251", 5, 0xA17B6642.toLong() and 0xFFFFFFFFL),
            Triple("26e2efeaf2dd693b", 255, 0xC13332CC.toLong() and 0xFFFFFFFFL),
            Triple("c749247ee0e1d5b1a91d9048", 0, 0xE8B36A99.toLong() and 0xFFFFFFFFL),
            Triple("900c7568625b9a211dfd32db58770742", 1, 0x86212A88.toLong() and 0xFFFFFFFFL),
            Triple("1571d8a1ce63bdb4619802abcc683c076a6ab527", 2, 0xADDD5B2C.toLong() and 0xFFFFFFFFL),
            Triple("bbd57c3193aa9ad062a5fc05b32f3f6008e04652104afe37f84044c02cbdf4fa", 3, 0xB82C8162.toLong() and 0xFFFFFFFFL),
            Triple("afc7226eda4ddb69", 5, 0x5C7A6A7F.toLong() and 0xFFFFFFFFL),
            Triple("645ba3237f57bbf91a3e5130", 255, 0xF61713EE.toLong() and 0xFFFFFFFFL),
            Triple("7ad6e245acc4cf465120f14c6c4d25ae", 0, 0xE68B301F.toLong() and 0xFFFFFFFFL),
            Triple("fea09a5702b8dd84d6d5cc74f4b7ab3775b02d41", 1, 0x6E5EC172.toLong() and 0xFFFFFFFFL),
            Triple("9bd5de33e967465807791adf2446dd67d8c59bfc4281e542aaf2b039ac5f489b", 2, 0x63664C31.toLong() and 0xFFFFFFFFL),
            Triple("c55a75e064436756", 3, 0x435926E1.toLong() and 0xFFFFFFFFL),
        )

        for ((data, seed, expected) in vectors) {
            assertEquals(
                "crc32Seeded($data, $seed)",
                expected,
                ValueBlockCrc.crc32Seeded(hex(data), seed),
            )
        }
    }

    @Test
    fun `seed zero matches native oracle on 0xff x 12`() {
        // Vektor native: 0xBB99FF8A
        assertEquals(0xBB99FF8A.toLong() and 0xFFFFFFFFL, ValueBlockCrc.crc32Seeded(ByteArray(12) { 0xFF.toByte() }, 0))
    }

    @Test
    fun `seed uses counter from value block`() {
        val block = ByteArray(16)

        block[8] = 0x05
        assertEquals(5, ValueBlockCrc.seedFor(block))

        block[8] = 0xFF.toByte()
        assertEquals(0, ValueBlockCrc.seedFor(block))

        assertEquals(0, ValueBlockCrc.seedFor(block, 13))
    }

    @Test
    fun `mac is four bytes and covers twelve bytes`() {
        val block = ByteArray(16)
        val mac = ValueBlockCrc.mac(block)

        assertEquals(4, mac.size)

        val expected = ValueBlockCrc.crc32Seeded(block.copyOfRange(0, 12), 0)
        assertEquals((expected and 0xFF).toInt(), mac[0].toInt() and 0xFF)
        assertEquals(((expected ushr 8) and 0xFF).toInt(), mac[1].toInt() and 0xFF)
        assertEquals(((expected ushr 16) and 0xFF).toInt(), mac[2].toInt() and 0xFF)
        assertEquals(((expected ushr 24) and 0xFF).toInt(), mac[3].toInt() and 0xFF)
    }

    @Test
    fun `withMac keeps sixteen bytes and verifies`() {
        val block = ByteArray(16) { (it * 7).toByte() }

        val signed = ValueBlockCrc.withMac(block)

        assertEquals(16, signed.size)
        assertTrue(ValueBlockCrc.verify(signed))
    }

    /**
     * ⭐⭐⭐ REGRESI — MAC big-endian pada kartu ber-persona vendor.
     *
     * Bukti (10 Des 2026, dump kartu `2BD2FA9E` di tablet T2mini):
     * ```
     * S03 B12   0000000000000000FFFFFFFFA56EE68C
     * ```
     * blk[0..11] = 00 x8 + FF x4, counter = 0xFF ⇒ seed = 0.
     * `crc32(seed=0, blk[0..11])` = 0xA56EE68C, dan kartu **menyimpannya
     * big-endian** (A5 6E E6 8C), sedangkan kartu venue (format yang kita
     * tulis) memakai little-endian.
     *
     * Dulu `verify()` hanya menerima little-endian ⇒ kartu vendor terbaca
     * "MAC tidak valid" ⇒ aktivasi ditolak sebagai "kartu misterius".
     */
    @Test
    fun `verify menerima MAC big-endian (kartu ber-persona vendor)`() {
        val vendorBlock = hex("0000000000000000ffffffffa56ee68c")

        assertTrue(
            "MAC big-endian harus dikenali",
            ValueBlockCrc.verify(vendorBlock),
        )
    }

    @Test
    fun `verify tetap menolak MAC yang bukan big-endian pun bukan little-endian`() {
        val block = hex("0000000000000000ffffffff01020304")

        assertFalse("MAC ngawur harus ditolak", ValueBlockCrc.verify(block))
    }

    @Test
    fun `verify rejects tampered block`() {
        val signed = ValueBlockCrc.withMac(ByteArray(16) { (it * 3).toByte() })

        val tampered = signed.copyOf()
        tampered[5] = (tampered[5].toInt() xor 0xFF).toByte()
        assertFalse(ValueBlockCrc.verify(tampered))

        val counterChanged = signed.copyOf()
        counterChanged[8] = ((counterChanged[8].toInt() + 1) and 0xFF).toByte()
        assertFalse(ValueBlockCrc.verify(counterChanged))
    }

    @Test
    fun `value block parse and serialize round trip`() {
        val raw = ByteArray(16) { (it * 11).toByte() }
        // ⭐ 100000 = 0x000186A0 -> little-endian: A0 86 01 00
        //    ATC    = 1              -> little-endian: 01 00 00 00
        //    (SEMUA byte HARUS direset, kalau tidak sisa byte lama ikut terbaca)
        raw[0] = 0xA0.toByte()
        raw[1] = 0x86.toByte()
        raw[2] = 0x01.toByte()
        raw[3] = 0x00.toByte()
        raw[4] = 0x01.toByte()
        raw[5] = 0x00.toByte()
        raw[6] = 0x00.toByte()
        raw[7] = 0x00.toByte()

        val vb = ValueBlock().parse(raw)
        assertEquals(100000, vb.balance)
        assertEquals(1, vb.atc)

        val signed = vb.signed()
        assertTrue(ValueBlockCrc.verify(signed.toRaw()))
        assertEquals(100000, signed.balance)
    }

    @Test
    fun `withBalance recomputes mac`() {
        val vb = ValueBlock().parse(ByteArray(16))
        val updated = vb.withBalance(75000)

        assertEquals(75000, updated.balance)
        assertTrue(ValueBlockCrc.verify(updated.toRaw()))
    }
}
