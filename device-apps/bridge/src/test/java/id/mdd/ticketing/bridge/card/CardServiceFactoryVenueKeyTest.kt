package id.mdd.ticketing.bridge.card

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ Test komposisi produksi [CardServiceFactory] — kunci sektor venue.
 *
 * Produksi HARUS memakai kunci default (factory) MIFARE `FF` x 6 di semua
 * sektor (bukti lapangan 7 Des 2026), dan TIDAK boleh memakai kunci legacy
 * produk LOKET (`static_key1`/`static_key2` dari `libloket-lib.so`).
 */
class CardServiceFactoryVenueKeyTest {

    /** Kunci default (factory) MIFARE Classic — 6 byte `0xFF`. */
    private val factoryKey: ByteArray = ByteArray(6) { 0xFF.toByte() }

    @Test
    fun `kunci produksi venue memakai kunci factory di semua sektor 0 sampai 15`() {
        val keys = CardServiceFactory.loadSectorKeys()

        for (sector in 0..15) {
            assertTrue(
                "sektor $sector harus memakai kunci factory MIFARE",
                keys.keyFor(sector).contentEquals(factoryKey),
            )
        }
    }

    @Test
    fun `produksi tidak memakai peta sektor legacy LOKET`() {
        val keys = CardServiceFactory.loadSectorKeys()

        assertTrue(
            "sectorKeys produksi harus kosong (default key cukup)",
            keys.sectorKeys.isEmpty(),
        )
    }
}
