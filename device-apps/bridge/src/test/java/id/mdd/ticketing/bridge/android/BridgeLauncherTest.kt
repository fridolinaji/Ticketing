package id.mdd.ticketing.bridge.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ⭐ P0-1 — Bridge harus bisa sampai ke perangkat (APK).
 *
 * Test ini mengunci hal-hal yang **tidak terlihat di kode aplikasi** tapi
 * menentukan apakah bridge benar-benar jalan di tablet:
 *
 *  1. Mode bridge hanya boleh `gate` / `loket` (kasus lain → default `gate`) ✓
 *  2. Origin yang boleh memanggil bridge diparse dengan benar ✓
 *  3. ⭐ **APK gate & loket WAJIB depend ke modul `:bridge`** — kalau tidak,
 *     service bridge tidak akan pernah ter-merge ke APK ⇒ tombol "Buka Gerbang"
 *     & "Cetak Struk" mati di lapangan ✗
 *  4. ⭐ Manifest library bridge WAJIB mendaftarkan service + receiver + permission ✓
 */
class BridgeLauncherTest {

    @Test
    fun `mode gate dan loket diterima`() {
        assertEquals("gate", BridgeLauncher.resolveMode("gate"))
        assertEquals("loket", BridgeLauncher.resolveMode("loket"))
    }

    @Test
    fun `mode dinormalisasi dan default aman`() {
        assertEquals("loket", BridgeLauncher.resolveMode("LOKET"))
        assertEquals("loket", BridgeLauncher.resolveMode("  Loket "))
        assertEquals("gate", BridgeLauncher.resolveMode(null))
        assertEquals("gate", BridgeLauncher.resolveMode(""))
        assertEquals("gate", BridgeLauncher.resolveMode("bogus"))
    }

    @Test
    fun `origin diparse dan dibersihkan`() {
        val origins = BridgeLauncher.parseOrigins("http://127.0.0.1:8137, https://127.0.0.1:8137 ,")

        assertEquals(2, origins.size)
        assertTrue(origins.contains("http://127.0.0.1:8137"))
        assertTrue(origins.contains("https://127.0.0.1:8137"))
    }

    @Test
    fun `origin kosong menghasilkan daftar kosong`() {
        assertTrue(BridgeLauncher.parseOrigins(null).isEmpty())
        assertTrue(BridgeLauncher.parseOrigins("").isEmpty())
        assertTrue(BridgeLauncher.parseOrigins(" , , ").isEmpty())
    }

    // ── Guardrail APK ───────────────────────────────────────────────

    private fun deviceAppsDir(): File {
        // Direktori test: device-apps/bridge/src/test/java/... → naik ke device-apps/
        var dir = File(".").absoluteFile

        while (dir.parentFile != null) {
            if (File(dir, "settings.gradle.kts").exists()) return dir
            dir = dir.parentFile
        }

        throw IllegalStateException("device-apps/ tidak ditemukan dari ${File(".").absolutePath}")
    }

    @Test
    fun `apk gate dan loket wajib depend ke modul bridge`() {
        val apps = deviceAppsDir()

        listOf("gate", "loket").forEach { app ->
            val gradle = File(apps, "$app/build.gradle.kts")

            assertTrue("$app/build.gradle.kts tidak ada", gradle.exists())

            val text = gradle.readText()

            assertTrue(
                "⭐ APK $app TIDAK depend ke :bridge — bridge tidak akan ikut ter-merge " +
                    "ke APK ⇒ buka gerbang & cetak struk MUSTAHIL di tablet.",
                text.contains("project(\":bridge\")"),
            )
        }
    }

    @Test
    fun `manifest library bridge wajib daftarkan service receiver dan permission`() {
        val manifest = File(deviceAppsDir(), "bridge/src/main/AndroidManifest.xml")

        assertTrue("manifest library bridge tidak ada", manifest.exists())

        val text = manifest.readText()

        assertTrue("service bridge tidak terdaftar", text.contains("BridgeForegroundService"))
        assertTrue("receiver autostart tidak terdaftar", text.contains("BridgeBootReceiver"))
        assertTrue("permission boot tidak ada", text.contains("RECEIVE_BOOT_COMPLETED"))
        assertTrue("permission foreground service tidak ada", text.contains("FOREGROUND_SERVICE"))
        assertTrue("permission internet tidak ada", text.contains("android.permission.INTERNET"))
    }

    @Test
    fun `modul bridge terdaftar di settings gradle`() {
        val settings = File(deviceAppsDir(), "settings.gradle.kts").readText()

        assertTrue("include(\":bridge\") tidak ada di settings.gradle.kts", settings.contains("include(\":bridge\")"))
    }
}
