package id.mdd.ticketing.shared.device

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ⭐ Peta kredensial claim → `DeviceSettings` (Task 3.2 plan 22 Des 2026).
 *
 * Setelah claim berhasil, APK harus menyimpan:
 *  - `baseUrl`  → server ticketing
 *  - `mid`      → kode merchant (dipakai endpoint prepaid)
 *  - `tid`      → kode terminal
 *  - `deviceToken` → token device (40 alfanumerik)
 *  - `sharedKeyHex` → shared key (48 hex, uppercase)
 *  - `sn`       → identitas device
 *
 * ⭐ `kode_gate` TIDAK disimpan di `DeviceSettings` — runtime device
 *   mengambilnya dari server saat sync (sudah ada di GateApi).
 */
class ClaimCredentialsMappingTest {

    @Test
    fun `claim credentials memetakan ke device settings dengan benar`() {
        val credentials = ClaimCredentials(
            terminalCode = "GTE-01",
            deviceToken = "T".repeat(40),
            sharedKeyHex = "a1".repeat(24),
            sn = "ANDROID-abc",
            kodeGate = 3,
            mid = "taman-kyai-langgeng",
        )

        val previous = DeviceSettings(
            baseUrl = "https://lama/",
            bridgeMode = "loket",
            bridgePort = 9000,
        )

        val settings = credentials.toDeviceSettings("https://baru/", previous)

        assertEquals("https://baru/", settings.baseUrl)
        assertEquals("taman-kyai-langgeng", settings.mid)
        assertEquals("GTE-01", settings.tid)
        assertEquals("T".repeat(40), settings.deviceToken)
        assertEquals("ANDROID-abc", settings.sn)
        // ⭐ shared key uppercase — device & server harus bandingkan sama.
        assertEquals("A1".repeat(24), settings.sharedKeyHex)
    }

    @Test
    fun `claim credentials mempertahankan setting lain yang tidak tersentuh`() {
        val credentials = ClaimCredentials(
            terminalCode = "LOKET1",
            deviceToken = "X".repeat(40),
            sharedKeyHex = "B2".repeat(24),
            sn = "ANDROID-loket",
            kodeGate = 2,
            mid = "taman-kyai-langgeng",
        )

        val previous = DeviceSettings(
            baseUrl = "https://lama/",
            bridgeMode = "loket",
            bridgePort = 8143,
            deviceId = "dev-123",
        )

        val settings = credentials.toDeviceSettings("https://baru/", previous)

        assertEquals("loket", settings.bridgeMode)
        assertEquals(8143, settings.bridgePort)
        assertEquals("dev-123", settings.deviceId)
    }

    @Test
    fun `base url hasil mapping selalu berakhir dengan garis miring`() {
        val credentials = ClaimCredentials(
            terminalCode = "GTE-01",
            deviceToken = "T".repeat(40),
            sharedKeyHex = "A1".repeat(24),
            sn = "ANDROID-abc",
            kodeGate = 3,
            mid = "taman-kyai-langgeng",
        )

        val settings = credentials.toDeviceSettings("https://baru", DeviceSettings())

        assertEquals("https://baru/", settings.baseUrl)
    }
}
