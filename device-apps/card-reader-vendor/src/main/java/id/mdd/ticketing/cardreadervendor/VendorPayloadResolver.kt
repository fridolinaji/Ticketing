package id.mdd.ticketing.cardreadervendor

import android.util.Log
import java.io.File

/**
 * ⭐ Resolusi payload venue **2 tahap** untuk probe native.
 *
 * ⭐ Kenapa perlu 2 tahap?
 * -------------------
 * Payload venue asli (`vendor_dr.hex`) berisi `MDD_WK` untuk kartu-kartu
 * produksi venue. Kartu venue uji kita punya kunci kerja **berbeda**, jadi
 * `mddTicketingValidateKey` menolak sesi → `activateDebug` memasang `.bss`
 * yang tidak cocok.
 *
 * Solusinya (pola yang sama dengan `VenuePayloadProvider.resolve`):
 * 1. Buka sesi native dengan payload mentah → Even though validasi gagal,
 *    `VendorCardSession.Result.cardKey` **tetap berisi kunci kartu** (blok 4).
 * 2. Forge payload: ganti HANYA field `MDD_WK` dengan kunci kartu tsb.
 * 3. `releaseCard()` WAJIB supaya `activateDebug` sesi berikutnya menimpa
 *    `.bss` dengan benar.
 *
 * ⚠️ Tidak ada write ke kartu pada tahap ini — forge murni di memori.
 */
object VendorPayloadResolver {

    private const val TAG = "VendorPayloadResolver"

    /** Panjang kunci kerja vendor: 16 byte = 32 hex. */
    private const val WORKING_KEY_LEN = 16

    /**
     * @param filesDir storage privat aplikasi (berisi `vendor_dr.hex`).
     * @param seed seed device untuk aturan transport payload (`Build.SERIAL`).
     * @param engine engine native milik pemanggil (SATU stack per proses).
     * @return payload hex siap pakai, atau null kalau tidak ada payload.
     */
    fun resolve(
        filesDir: File,
        seed: String,
        engine: MddNativeEngine,
        masterKeyHex: String? = null,
    ): String? {
        val selected = VenuePayloadProvider.select(filesDir)
        if (selected == null) {
            Log.e(TAG, "resolve: tidak ada payload venue di ${filesDir.absolutePath}")
            return null
        }
        if (selected.forged) {
            Log.i(TAG, "resolve: payload sudah forged (${selected.source})")
            return selected.hex
        }

        val raw = selected.hex

        // ── Tahap 1: ambil kunci kartu dari sesi native ───────────────
        val cardKeyHex = try {
            engine.openVendorSession(raw).cardKey
                ?.takeIf { it.size == WORKING_KEY_LEN }
                ?.let { VenuePayloadProvider.bytesToHex(it) }
        } catch (t: Throwable) {
            Log.w(TAG, "resolve: sesi pengambil kunci gagal: ${t.message}")
            null
        } finally {
            // WAJIB: lepas kartu sebelum sesi native berikutnya.
            runCatching { engine.releaseCard() }
        }

        if (cardKeyHex == null) {
            Log.w(TAG, "resolve: kunci kartu tidak terbaca — pakai payload venue apa adanya")
            return raw
        }

        // ── Tahap 2: forge payload dengan kunci kartu ──────────────────
        val forged = VenuePayloadProvider.forge(raw, cardKeyHex, seed, masterKeyHex)
        if (forged == null) {
            Log.w(TAG, "resolve: forge gagal — pakai payload venue apa adanya")
            return raw
        }
        Log.i(TAG, "resolve: payload venue di-forge on-demand (MDD_WK diganti kunci kartu)")
        return forged
    }
}
