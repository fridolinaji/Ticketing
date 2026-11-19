package id.mdd.ticketing.bridge.autostart

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ F6.11 — Keputusan autostart bridge (dipisah dari Android agar bisa diuji).
 */
class BridgeAutostartTest {

    @Test
    fun `boot completed memulai bridge`() {
        assertTrue(BridgeAutostart.shouldStart(BridgeAutostart.ACTION_BOOT_COMPLETED))
    }

    @Test
    fun `locked boot completed memulai bridge`() {
        assertTrue(BridgeAutostart.shouldStart(BridgeAutostart.ACTION_LOCKED_BOOT_COMPLETED))
    }

    @Test
    fun `update aplikasi memulai bridge`() {
        assertTrue(BridgeAutostart.shouldStart(BridgeAutostart.ACTION_MY_PACKAGE_REPLACED))
    }

    @Test
    fun `aksi lain tidak memulai bridge`() {
        assertFalse(BridgeAutostart.shouldStart("android.intent.action.BATTERY_LOW"))
    }

    @Test
    fun `aksi null tidak memulai bridge`() {
        assertFalse(BridgeAutostart.shouldStart(null))
    }
}
