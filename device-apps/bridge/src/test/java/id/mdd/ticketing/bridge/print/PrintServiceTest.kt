package id.mdd.ticketing.bridge.print

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ F6.10 — Cetak struk (ESC/POS).
 *
 * Yang dikunci: **bingkai ESC/POS** yang standar. Isi struk final masih
 * menunggu contoh struk asli dari klien (field work).
 */
class PrintServiceTest {

    private fun contains(haystack: ByteArray, needle: ByteArray): Boolean {
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }

    @Test
    fun `struk diawali ESC @ (reset printer) dan ESC a (align)`() {
        val bytes = PrintService().buildReceipt(listOf("TICKETING WAHANA", "TKL-2026-000123"))

        assertTrue("harus ada ESC @ (1B 40)", contains(bytes, byteArrayOf(0x1B, 0x40)))
        assertTrue("harus ada ESC a (1B 61)", contains(bytes, byteArrayOf(0x1B, 0x61)))
    }

    @Test
    fun `isi struk memuat baris yang diminta`() {
        val bytes = PrintService().buildReceipt(listOf("BARIS SATU", "BARIS DUA"))

        val text = String(bytes, Charsets.UTF_8)

        assertTrue(text.contains("BARIS SATU"))
        assertTrue(text.contains("BARIS DUA"))
    }

    @Test
    fun `potong kertas memakai GS V`() {
        val bytes = PrintService().buildCut()

        assertEquals(3, bytes.size)
        assertEquals(0x1D.toByte(), bytes[0])
        assertEquals(0x56.toByte(), bytes[1])
    }

    @Test
    fun `feed titik memakai ESC J`() {
        val bytes = PrintService().buildFeed(120)

        assertEquals(3, bytes.size)
        assertEquals(0x1B.toByte(), bytes[0])
        assertEquals(0x4A.toByte(), bytes[1])
        assertEquals(120.toByte(), bytes[2])
    }
}
