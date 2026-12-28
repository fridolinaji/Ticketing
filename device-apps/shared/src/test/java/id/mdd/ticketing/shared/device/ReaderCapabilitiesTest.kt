package id.mdd.ticketing.shared.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST — KEMAMPUAN PEMBACA KARTU PERANGKAT.
 *
 * 28 Des 2026: laporan klien "kode 5 / Kartu tidak ditemukan" di APK Gate.
 * Salah satu akar yang belum tersentuh: **asumsi transport reader**.
 * Gate memakai reader DECARD USB `257B:A001`; perangkat Gate yang sesungguhnya
 * diklaim punya **reader built-in** ⇒ bisa jadi tidak ada USB reader sama sekali
 * ⇒ APK Gate tidak akan pernah bisa membaca kartu di sana.
 *
 * ⇒ APK harus bisa **melapor kemampuannya sendiri** (diagnostik) dan
 *   memilih transport yang benar secara runtime — bukan menebak.
 */
class ReaderCapabilitiesTest {

    private fun usb(
        vid: Int,
        pid: Int,
        product: String = "Smart Card Reader",
        manufacturer: String = "DC.Ltd",
        permission: Boolean = true,
        isDecard: Boolean = false,
    ) = UsbDeviceInfo(
        vendorId = vid,
        productId = pid,
        productName = product,
        manufacturerName = manufacturer,
        hasPermission = permission,
        isDecardReader = isDecard,
    )

    @Test
    fun `perangkat tanpa readerusb dan tanpa nfc tidak punya transport aktif`() {
        val caps = ReaderCapabilities(
            usbDevices = emptyList(),
            decardReaderPresent = false,
            decardPermissionGranted = false,
            nfc = null,
            serialPorts = emptyList(),
        )
        assertNull("tidak ada transport aktif", caps.activeTransport)
        assertFalse(caps.canReadCard)
    }

    @Test
    fun `reader decard usb tanpa permission tidak dianggap siap`() {
        val caps = ReaderCapabilities(
            usbDevices = listOf(usb(0x257B, 0xA001, permission = false, isDecard = true)),
            decardReaderPresent = true,
            decardPermissionGranted = false,
            nfc = null,
        )
        assertNull("izin USB belum diberikan ⇒ reader BELUM siap", caps.activeTransport)
    }

    @Test
    fun `reader decard usb dengan permission jadi transport utama`() {
        val caps = ReaderCapabilities(
            usbDevices = listOf(usb(0x257B, 0xA001, permission = true, isDecard = true)),
            decardReaderPresent = true,
            decardPermissionGranted = true,
            nfc = NfcCapability(adapterPresent = true, enabled = true, readerModeSupported = false),
        )
        assertEquals(ReaderTransport.DECARD_USB, caps.activeTransport)
        assertTrue(caps.canReadCard)
    }

    @Test
    fun `tanpa usb reader tapi nfc reader mode didukung jadi transport nfc`() {
        val caps = ReaderCapabilities(
            usbDevices = emptyList(),
            decardReaderPresent = false,
            decardPermissionGranted = false,
            nfc = NfcCapability(adapterPresent = true, enabled = true, readerModeSupported = true),
            serialPorts = emptyList(),
        )
        assertEquals(ReaderTransport.NFC_BUILTIN, caps.activeTransport)
        assertTrue(caps.canReadCard)
    }

    @Test
    fun `nfc adapter ada tapi reader mode tidak didukung bukan transport`() {
        val caps = ReaderCapabilities(
            usbDevices = emptyList(),
            decardReaderPresent = false,
            decardPermissionGranted = false,
            // ⭐ persis kondisi tablet T2mini: adapter ada, reader mode FALSE
            nfc = NfcCapability(adapterPresent = true, enabled = true, readerModeSupported = false),
        )
        assertNull(caps.activeTransport)
    }

    @Test
    fun `ringkasan diagnostik menyebut usb nfc dan transport aktif`() {
        val caps = ReaderCapabilities(
            usbDevices = listOf(usb(0x257B, 0xA001, permission = true, isDecard = true)),
            decardReaderPresent = true,
            decardPermissionGranted = true,
            nfc = NfcCapability(adapterPresent = true, enabled = false, readerModeSupported = false),
            serialPorts = listOf("/dev/ttyS2"),
        )
        val text = caps.summary()
        assertTrue(text.contains("257b:a001"))
        assertTrue(text.contains("DECARD_USB"))
        assertTrue(text.contains("/dev/ttyS2"))
        assertTrue(text.contains("readerModeSupported=false"))
    }

    @Test
    fun `pesan error jujur menyebut apa saja yang sudah dicek`() {
        val caps = ReaderCapabilities(
            usbDevices = listOf(usb(0x05C6, 0x9039, product = "ADB Interface")),
            decardReaderPresent = false,
            decardPermissionGranted = false,
            nfc = NfcCapability(adapterPresent = true, enabled = true, readerModeSupported = false),
            serialPorts = emptyList(),
        )
        val message = caps.noTransportMessage()
        // ⭐ HARUS menyebut penyebab, bukan sekadar "kartu tidak ditemukan"
        assertFalse(message.contains("Kartu tidak ditemukan"))
        assertTrue(message.contains("DECARD_USB"))
        assertTrue(message.contains("NFC_BUILTIN"))
    }
}
