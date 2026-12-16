package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ Test CRC-A MIFARE + pembentuk frame write (15 Des 2026, Fase 1).
 *
 * Latar belakang: plan "Buka Blokir Provisioning Kartu Stock" hypothesises
 * jalur tulis via raw APDU. CRC-A adalah bagian dari frame itu, dan kalau
 * CRC-A salah, kartu menjawab `6982` — yang akan disalahartikan sebagai
 * "kartu menolak write".
 *
 * Vektor uji dihitung INDEPENDEN (implementasi bitwise vs table-driven,
 * keduanya konsisten untuk panjang 0..40 byte) — bukan diambil dari sumber
 * lain, supaya test benar-benar menguji implementasi.
 *
 * Referensi: ISO/IEC 14443-3 Type A — CRC_A polynomial 0x1021, init 0x6363,
 * tanpa refleksi, tanpa XOR akhir.
 */
class MifareCrcATest {

    @Test
    fun `crcA dari data kosong adalah nilai inisialisasi`() {
        assertEquals(0x6363, MifareCrcA.crcA(ByteArray(0)))
    }

    @Test
    fun `crcA dari 16 byte nol sesuai vektor`() {
        assertEquals(0x7649, MifareCrcA.crcA(ByteArray(16)))
    }

    @Test
    fun `crcA dari 12345678 sesuai vektor`() {
        val data = byteArrayOf(0x12, 0x34, 0x56, 0x78)
        assertEquals(0xB419, MifareCrcA.crcA(data))
    }

    @Test
    fun `crcA dari frame write MIFARE 0xA2 sesuai vektor`() {
        val frame = byteArrayOf(0xA2.toByte(), 0x05.toByte()) + ByteArray(16)
        assertEquals(0xCAFB, MifareCrcA.crcA(frame))
    }

    @Test
    fun `crcA frame trailer 0xA2 sesuai vektor`() {
        val frame = byteArrayOf(0xA2.toByte(), 0x07) + ByteArray(16) { 0x11 }
        assertEquals(0xBB39, MifareCrcA.crcA(frame))
    }

    @Test
    fun `crcA tidak sama dengan CRC-32`() {
        // Penjaga: kalau implementasi diam-diam memakai CRC-32 (polynomial 0xEDB88320,
        // refleksi, init 0xFFFFFFFF), test ini menangkapnya.
        // binascii.crc32(16 byte nol) = 0x2144DF1C
        assertTrue(
            "CRC-A 16 byte nol tidak boleh sama dengan CRC-32",
            MifareCrcA.crcA(ByteArray(16)) != 0x2144DF1C,
        )
    }

    @Test
    fun `crcA hanya memakai byte rendah 16 bit`() {
        val v = MifareCrcA.crcA(ByteArray(16) { 0xAB.toByte() })
        assertTrue("CRC-A harus di 0..0xFFFF, dapat $v", v in 0..0xFFFF)
    }

    @Test
    fun `buildMifareWrite menghasilkan frame A2 dengan CRC di akhir`() {
        val frame = MifareCrcA.buildMifareWrite(4, ByteArray(16))
        assertEquals("A204", frame.substring(0, 4).uppercase())
        // 4 hex (A2 + blok) + 32 hex (16 byte data) + 4 hex (CRC-A)
        assertEquals(4 + 32 + 4, frame.length)
        // dua byte terakhir = CRC-A dari frame tanpa CRC
        val body = frame.dropLast(4)
        val crc = MifareCrcA.crcA(hexToBytes(body))
        assertEquals("%04X".format(crc), frame.substring(frame.length-4).uppercase())
    }

    @Test
    fun `buildPcscWrite menghasilkan APDU FF D6 dengan panjang 16 data`() {
        val apdu = MifareCrcA.buildPcscWrite(4, ByteArray(16))
        assertEquals("FFD6000410", apdu.substring(0,10).uppercase())
        assertEquals(10 + 32, apdu.length)
    }

    @Test
    fun `buildPcscRead menghasilkan APDU FF B0 dengan panjang 16`() {
        val apdu = MifareCrcA.buildPcscRead(7)
        assertEquals("FFB0000710", apdu.uppercase())
    }

    @Test
    fun `buildPcscAuth menghasilkan APDU FF 86 dengan tipe kunci dan blok`() {
        // keyType 0x60 = Key A, 0x61 = Key B (encoding PCSC MIFARE)
        val apdu = MifareCrcA.buildPcscAuth(4, 0x60)
        // "FF 86 00 00 05 01 00" (14 hex) + <blok> + <tipe kunci> + "00"
        assertEquals("FF860000050100", apdu.substring(0, 14).uppercase())
        assertEquals("04", apdu.substring(14, 16).uppercase())
        assertEquals("60", apdu.substring(16, 18).uppercase())
        assertEquals("00", apdu.substring(18, 20).uppercase())
    }

    @Test
    fun `buildPcscLoadKey menghasilkan APDU FF 82 dengan 6 byte kunci`() {
        val apdu = MifareCrcA.buildPcscLoadKey(ByteArray(6) { 0xFF.toByte() })
        // "FF 82 00 00 06" (10 hex) + 6 byte kunci (12 hex)
        assertEquals("FF82000006", apdu.substring(0, 10).uppercase())
        assertEquals(10 + 12, apdu.length)
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
