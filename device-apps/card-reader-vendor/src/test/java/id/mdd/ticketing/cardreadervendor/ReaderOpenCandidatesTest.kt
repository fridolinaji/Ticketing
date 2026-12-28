package id.mdd.ticketing.cardreadervendor

import id.mdd.ticketing.gate.hardware.ReaderConfig
import id.mdd.ticketing.gate.hardware.ReaderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST — Kandidat pembuka reader multi-mode.
 *
 * 28 Des 2026: reader Gate asli = **SPI on-board** (mode `COM`), sedangkan
 * tablet uji = USB (mode `AUSB`) ⇒ APK harus mencoba keduanya.
 */
class ReaderOpenCandidatesTest {

    private val usb = ReaderOpenCandidates.UsbDeviceRef(0x257B, 0xA001)

    @Test
    fun `mode com ada di kandidat walau tidak ada profil server`() {
        val attempts = ReaderOpenCandidates.build(
            profile = null,
            usbDevices = listOf(usb),
            boardPaths = listOf("/dev/dc_spi32765.0"),
        )

        val com = attempts.firstOrNull { it.mode == ReaderOpenCandidates.MODE_COM }
        assertTrue("harus ada kandidat mode COM (board reader)", com != null)
        assertEquals("/dev/dc_spi32765.0", com!!.argument)
        assertEquals(115_200, com.baud)
    }

    @Test
    fun `usb auto pick selalu ada sebagai kandidat`() {
        val attempts = ReaderOpenCandidates.build(null, listOf(usb), emptyList())
        assertTrue(attempts.any { it.mode == "AUSB" && it.argument == null })
    }

    @Test
    fun `usb per device memakai vid pid hex lowercase dengan suffix bulk`() {
        val attempts = ReaderOpenCandidates.build(null, listOf(usb), emptyList())
        assertTrue(attempts.any { it.argument == "257b:a001:bulk:bulk" })
    }

    @Test
    fun `profil com dari server menjadi kandidat pertama`() {
        val profile = ReaderConfig(
            mode = ReaderMode.COM,
            path = "/dev/dc_spi99999.0",
            baud = 115_200,
            vidPid = null,
        )
        val attempts = ReaderOpenCandidates.build(profile, listOf(usb), listOf("/dev/dc_spi32765.0"))

        assertEquals("COM", attempts.first().mode)
        assertEquals("/dev/dc_spi99999.0", attempts.first().argument)
    }

    @Test
    fun `profil usb vid pid dinormalisasi`() {
        val profile = ReaderConfig(
            mode = ReaderMode.USB_VIDPID,
            path = null,
            baud = 115_200,
            vidPid = "257B:A001",
        )
        val attempts = ReaderOpenCandidates.build(profile, emptyList(), emptyList())
        assertEquals("257b:a001:bulk:bulk", attempts.first().argument)
    }

    @Test
    fun `profil auto usb memakai argumen kosong`() {
        val profile = ReaderConfig(
            mode = ReaderMode.AUTO_USB,
            path = null,
            baud = 115_200,
            vidPid = null,
        )
        val attempts = ReaderOpenCandidates.build(profile, emptyList(), emptyList())
        assertEquals("AUSB", attempts.first().mode)
        assertEquals(null, attempts.first().argument)
    }

    @Test
    fun `kandidat tidak duplikat`() {
        val attempts = ReaderOpenCandidates.build(
            null,
            listOf(usb, usb),
            listOf("/dev/dc_spi32765.0", "/dev/dc_spi32765.0"),
        )
        assertEquals(attempts.size, attempts.distinct().size)
    }

    @Test
    fun `hint vendor tetap ada walau discovery kosong`() {
        val attempts = ReaderOpenCandidates.build(null, emptyList(), emptyList())
        assertTrue(
            "hint board vendor harus ada sebagai cadangan terakhir",
            attempts.any { it.mode == "COM" && it.label.startsWith("com-hint:") },
        )
    }

    @Test
    fun `normalisasi argumen usb tidak merusak yang sudah punya suffix`() {
        assertEquals(
            "257b:a001:bulk:bulk",
            ReaderOpenCandidates.normalizeUsbArg("257b:a001:bulk:bulk"),
        )
        assertEquals("1a86:7523:bulk:bulk", ReaderOpenCandidates.normalizeUsbArg("1A86:7523"))
    }
}
