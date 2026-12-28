package id.mdd.ticketing.gatediagnostic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TEST untuk logika pure APK diagnostik Gate.
 *
 * Aturan yang dikunci:
 *  1. Kandidat reader diurutkan: reader DECARD known -> smartcard/HID -> lainnya.
 *  2. Path `dc_open` memakai VID:PID yang TERDETEKSI (bukan hardcode).
 *  3. Tidak ada reader yang bisa dibuka => kesimpulan TIDAK boleh
 *     menyalahkan kartu ("kartu tidak ditemukan") tapi
 *     "reader tidak tersedia" (ini akar masalah laporan klien).
 */
class DiagnosticReportTest {

    private fun dev(
        vid: Int,
        pid: Int,
        cls: Int = 0x00,
        name: String = "dev",
        perm: Boolean = true,
    ) = DiagnosticReport.UsbDeviceInfo(
        vendorId = vid,
        productId = pid,
        productName = name,
        manufacturer = "m",
        deviceClass = cls,
        interfaceCount = 1,
        hasPermission = perm,
    )

    @Test
    fun `hex4 memakai format lowercase 4 digit`() {
        assertEquals("257b", DiagnosticReport.hex4(0x257B))
        assertEquals("a001", DiagnosticReport.hex4(0xA001))
        assertEquals("0000", DiagnosticReport.hex4(0))
        assertEquals("00ff", DiagnosticReport.hex4(0xFF))
    }

    @Test
    fun `reader DECARD known selalu jadi kandidat pertama`() {
        val devices = listOf(
            dev(0x1234, 0x5678, name = "lain"),
            dev(0x257B, 0xA001, name = "DECARD"),
        )
        val candidates = DiagnosticReport.candidateReaders(devices)
        assertEquals(2, candidates.size)
        assertEquals("257b:a001", candidates.first().vidPid)
    }

    @Test
    fun `kandidat smartcard dan HID naik urutan di atas device biasa`() {
        val devices = listOf(
            dev(0x1111, 0x1111, cls = 0x00, name = "biasa"),
            dev(0x2222, 0x2222, cls = DiagnosticReport.USB_CLASS_HID, name = "hid"),
            dev(0x3333, 0x3333, cls = DiagnosticReport.USB_CLASS_SMART_CARD, name = "smartcard"),
        )
        val order = DiagnosticReport.candidateReaders(devices).map { it.vidPid }
        assertEquals(
            listOf("3333:3333", "2222:2222", "1111:1111"),
            order,
        )
    }

    @Test
    fun `jumlah kandidat dibatasi`() {
        val devices = (1..20).map { dev(0x1000 + it, 0x2000 + it) }
        assertEquals(
            DiagnosticReport.MAX_OPEN_ATTEMPTS,
            DiagnosticReport.candidateReaders(devices).size,
        )
    }

    @Test
    fun `openPath memakai VID PID device yang terdeteksi`() {
        assertEquals(
            "257b:a001:bulk:bulk",
            DiagnosticReport.openPath(dev(0x257B, 0xA001)),
        )
        assertEquals(
            "1234:5678:bulk:bulk",
            DiagnosticReport.openPath(dev(0x1234, 0x5678)),
        )
    }

    @Test
    fun `kesimpulan tanpa reader yang bisa dibuka = reader tidak tersedia`() {
        val conclusion = DiagnosticReport.conclusion(
            devices = listOf(dev(0x1234, 0x5678)),
            attempts = listOf(
                DiagnosticReport.OpenAttempt(
                    vidPid = "1234:5678",
                    openResult = -1,
                    cardStatus = null,
                    uid = null,
                    error = "Exception",
                ),
            ),
            nfcPresent = false,
            nfcReaderSupported = false,
            serialPorts = emptyList(),
        )
        assertTrue(conclusion.contains("TIDAK ADA reader USB"))
        assertTrue(
            "kesimpulan TIDAK boleh menyalahkan kartu",
            !conclusion.contains("kartu tidak ditemukan"),
        )
    }

    @Test
    fun `kesimpulan reader terbuka tapi kartu tidak terbaca`() {
        val conclusion = DiagnosticReport.conclusion(
            devices = listOf(dev(0x257B, 0xA001)),
            attempts = listOf(
                DiagnosticReport.OpenAttempt(
                    vidPid = "257b:a001",
                    openResult = 180,
                    cardStatus = "1003|No card",
                    uid = null,
                ),
            ),
            nfcPresent = true,
            nfcReaderSupported = false,
            serialPorts = emptyList(),
        )
        assertTrue(conclusion.contains("TERBUKA"))
        assertTrue(conclusion.contains("TIDAK terbaca"))
    }

    @Test
    fun `kesimpulan kartu terbaca = reader bekerja`() {
        val conclusion = DiagnosticReport.conclusion(
            devices = listOf(dev(0x257B, 0xA001)),
            attempts = listOf(
                DiagnosticReport.OpenAttempt(
                    vidPid = "257b:a001",
                    openResult = 180,
                    cardStatus = "0000|CB77F59F",
                    uid = "CB77F59F",
                ),
            ),
            nfcPresent = true,
            nfcReaderSupported = true,
            serialPorts = listOf("/dev/ttyS2"),
        )
        assertTrue(conclusion.contains("BEKERJA"))
        assertTrue(conclusion.contains("CB77F59F"))
        assertTrue(conclusion.contains("ttyS2"))
    }
}
