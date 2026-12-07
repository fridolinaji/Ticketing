package id.mdd.ticketing.cardreadervendor

import id.mdd.ticketing.shared.card.CardKeys
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ⭐ Test sumber kunci sektor **venue ticketing** (jalur produksi).
 *
 * Bukti lapangan 7 Des 2026 (tablet D2 Mini asli, reader DECARD): sweep 32
 * kombinasi (sektor 0..15 x keyType A/B) pada kartu venue → kunci default
 * (factory) MIFARE `FF` x 6 **LOLOS di semua sektor**, sedangkan kunci legacy
 * produk LOKET gagal ⇒ kartu venue belum dipersonalisasi di level kunci
 * sektor.
 *
 * Test ini mengunci kesimpulan itu di kode: produksi HARUS memakai kunci
 * factory untuk seluruh sektor, dan TIDAK boleh memakai kunci legacy LOKET.
 */
class VenueSectorKeyTest {

    /** Kunci default (factory) MIFARE Classic — 6 byte `0xFF`. */
    private val factoryKey: ByteArray = ByteArray(6) { 0xFF.toByte() }

    /** Lokasi `.so` vendor relatif root repo device-apps. */
    private val libLoketSo: File = File(
        "../card-reader-vendor/src/main/jniLibs/armeabi-v7a/libloket-lib.so"
    )

    @Test
    fun `kunci venue memakai kunci factory di semua sektor 0 sampai 15`() {
        val keys: CardKeys = SectorKeyProvider.venueFactoryKeys()

        for (sector in 0..15) {
            assertTrue(
                "sektor $sector harus memakai kunci factory MIFARE",
                keys.keyFor(sector).contentEquals(factoryKey),
            )
        }
    }

    @Test
    fun `default key venue sama dengan kunci factory MIFARE`() {
        val keys = SectorKeyProvider.venueFactoryKeys()

        assertTrue(
            "defaultKey venue harus FF x 6",
            keys.defaultKey.contentEquals(factoryKey),
        )
    }

    @Test
    fun `peta sektor venue kosong karena default key saja sudah cukup`() {
        val keys = SectorKeyProvider.venueFactoryKeys()

        assertTrue("sectorKeys venue sengaja kosong", keys.sectorKeys.isEmpty())
    }

    @Test
    fun `kunci venue bukan kunci legacy produk LOKET`() {
        assertTrue("libloket-lib.so harus ada di ${libLoketSo.absolutePath}", libLoketSo.isFile)

        val legacy = SectorKeyProvider.extractFromElf(libLoketSo.readBytes())
        val venue = SectorKeyProvider.venueFactoryKeys()

        assertFalse(
            "kunci venue tidak boleh sama dengan static_key1 LOKET",
            venue.defaultKey.contentEquals(legacy.key1),
        )
        assertFalse(
            "kunci venue tidak boleh sama dengan static_key2 LOKET",
            venue.defaultKey.contentEquals(legacy.key2),
        )
    }

    @Test
    fun `setiap pemanggilan mengembalikan salinan kunci sendiri`() {
        val first = SectorKeyProvider.venueFactoryKeys()
        val second = SectorKeyProvider.venueFactoryKeys()

        first.defaultKey[0] = 0x00

        assertTrue(
            "mutasi satu instance tidak boleh merusak instance lain",
            second.defaultKey.contentEquals(factoryKey),
        )
    }
}
