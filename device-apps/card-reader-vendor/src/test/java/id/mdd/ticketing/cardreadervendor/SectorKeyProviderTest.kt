package id.mdd.ticketing.cardreadervendor

import id.mdd.ticketing.shared.card.CardKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ⭐ Test ekstraksi kunci sektor literal dari `libloket-lib.so`.
 *
 * Test ini memakai file `.so` NYATA yang sudah ada di repo — bukan mock —
 * supaya kalau offset / pemetaan segment ELF salah, test langsung gagal.
 */
class SectorKeyProviderTest {

    /** Lokasi `.so` vendor relatif root repo device-apps. */
    private val libLoketSo: File = File(
        "../card-reader-vendor/src/main/jniLibs/armeabi-v7a/libloket-lib.so"
    )

    private fun soBytes(): ByteArray {
        assertTrue(
            "libloket-lib.so harus ada di ${libLoketSo.absolutePath}",
            libLoketSo.isFile,
        )
        return libLoketSo.readBytes()
    }

    @Test
    fun `ekstraksi menghasilkan dua kunci 6 byte`() {
        val keys = SectorKeyProvider.extractFromElf(soBytes())

        assertEquals(6, keys.key1.size)
        assertEquals(6, keys.key2.size)
    }

    @Test
    fun `kunci bukan all-FF karena itu berarti offset salah`() {
        val keys = SectorKeyProvider.extractFromElf(soBytes())

        assertFalse("static_key1 jangan all-FF", keys.key1.all { it == 0xFF.toByte() })
        assertFalse("static_key2 jangan all-FF", keys.key2.all { it == 0xFF.toByte() })
    }

    @Test
    fun `kunci satu dan dua berbeda`() {
        val keys = SectorKeyProvider.extractFromElf(soBytes())

        assertFalse("static_key1 harus beda dari static_key2", keys.key1.contentEquals(keys.key2))
    }

    @Test
    fun `ekstraksi deterministik untuk file yang sama`() {
        val bytes = soBytes()

        val a = SectorKeyProvider.extractFromElf(bytes)
        val b = SectorKeyProvider.extractFromElf(bytes)

        assertEquals(a, b)
    }

    @Test
    fun `file non-ELF ditolak dengan pesan jelas`() {
        val fake = ByteArray(64) { 0x00 }

        val error = runCatching { SectorKeyProvider.extractFromElf(fake) }.exceptionOrNull()

        assertNotNull("harus lempar error untuk data bukan ELF", error)
    }

    @Test
    fun `peta sektor venue - sektor 0 pakai key1 dan sektor 3 5 6 pakai key2`() {
        val keys = SectorKeyProvider.extractFromElf(soBytes())
        val cardKeys: CardKeys = SectorKeyProvider.venueKeys(keys)

        assertTrue("sektor 0 pakai key1", cardKeys.keyFor(0).contentEquals(keys.key1))
        assertTrue("sektor 3 pakai key2", cardKeys.keyFor(3).contentEquals(keys.key2))
        assertTrue("sektor 5 pakai key2", cardKeys.keyFor(5).contentEquals(keys.key2))
        assertTrue("sektor 6 pakai key2", cardKeys.keyFor(6).contentEquals(keys.key2))
        assertTrue("sektor 1 pakai key2", cardKeys.keyFor(1).contentEquals(keys.key2))
        assertTrue("sektor 2 pakai key2", cardKeys.keyFor(2).contentEquals(keys.key2))
        assertTrue("sektor 7 pakai key2", cardKeys.keyFor(7).contentEquals(keys.key2))
        assertTrue("sektor 8 pakai key2", cardKeys.keyFor(8).contentEquals(keys.key2))
    }

    @Test
    fun `sektor 4 tidak dipakai venue dan jatuh ke fallback key2`() {
        val keys = SectorKeyProvider.extractFromElf(soBytes())
        val cardKeys = SectorKeyProvider.venueKeys(keys)

        assertTrue("sektor 4 fallback ke key2", cardKeys.keyFor(4).contentEquals(keys.key2))
    }

    // ─────────────────────────────────────────────────────────────
    // Jalur APK (ZipFile) — dipakai device dengan extractNativeLibs=false
    // ─────────────────────────────────────────────────────────────
    @Test
    fun `kunci terbaca dari dalam APK via ZipFile`() {
        // ⭐ Bukti tablet T2mini: `/data/app/<pkg>/lib/arm/` KOSONG ⇒ `.so`
        //   tidak diekstrak ke disk. Sumber yang benar adalah isi APK.
        val apk = File("../loket/build/outputs/apk/debug/loket-debug.apk")
        if (!apk.isFile) {
            // APK belum di-build — lewati (test lain tetap pakai .so langsung).
            return
        }

        val entry = java.util.zip.ZipFile(apk).use { zip ->
            zip.getEntry("lib/armeabi-v7a/libloket-lib.so")
        }
        assertNotNull("APK harus memuat libloket-lib.so", entry)

        val elfBytes = java.util.zip.ZipFile(apk).use { zip ->
            zip.getInputStream(entry!!).use { it.readBytes() }
        }
        val fromApk = SectorKeyProvider.extractFromElf(elfBytes)
        val fromDisk = SectorKeyProvider.extractFromElf(soBytes())

        assertEquals(
            "kunci dari APK harus sama dengan kunci dari file .so",
            fromDisk,
            fromApk,
        )
    }
}
