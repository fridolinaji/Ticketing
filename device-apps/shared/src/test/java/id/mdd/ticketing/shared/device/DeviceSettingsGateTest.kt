package id.mdd.ticketing.shared.device

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ⭐⭐⭐ FASE 5 — default pengaturan gerbang di [DeviceSettings].
 *
 * Default ini dipakai kalau operator tidak mengubah apa pun:
 * · port serial palang `/dev/ttyS2` — sama dengan `GATE_INTERFACE_PORT`
 *   di kontrak device vendor,
 * · channel relay 1 — sama dengan `GATE_INTERFACE_OUT` vendor,
 * · durasi palang terbuka 5 detik — cukup untuk orang/lewat, tidak terlalu lama.
 *
 * ⚠️ Device LOKET juga memakai kelas ini ⇒ field gerbang cuma "bawaan",
 * tidak dipakai loket sama sekali.
 */
class DeviceSettingsGateTest {

    @Test
    fun `default gerbang sesuai kontrak device vendor`() {
        val s = DeviceSettings()

        assertEquals("/dev/ttyS2", s.gateSerialPort)
        assertEquals(1, s.gateChannel)
        assertEquals(5_000L, s.gateOpenHoldMs)
    }

    @Test
    fun `field gerbang bisa diubah dan tidak menimpa field lain`() {
        val s = DeviceSettings(
            baseUrl = "http://10.0.2.2:8000/",
            tid = "GATE01",
            gateSerialPort = "/dev/ttyS1",
            gateChannel = 3,
            gateOpenHoldMs = 2_500L,
        )

        assertEquals("/dev/ttyS1", s.gateSerialPort)
        assertEquals(3, s.gateChannel)
        assertEquals(2_500L, s.gateOpenHoldMs)
        assertEquals("GATE01", s.tid)
        assertEquals("http://10.0.2.2:8000/", s.baseUrl)
    }
}
