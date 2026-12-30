package id.mdd.ticketing.bridge.card

import android.content.Context
import id.mdd.ticketing.cardreadervendor.MddNativeActivationPort
import id.mdd.ticketing.cardreadervendor.SectorKeyProvider
import id.mdd.ticketing.cardreadervendor.MddCardReader
import id.mdd.ticketing.cardreadervendor.MddEngine
import id.mdd.ticketing.cardreadervendor.MddNativeEngine
import id.mdd.ticketing.cardreadervendor.NativeCardEngine
import id.mdd.ticketing.shared.card.CardKeys
import id.mdd.ticketing.shared.card.CompositeCardReader
import id.mdd.ticketing.shared.card.ProbeableCardReader
import id.mdd.ticketing.shared.card.MifareLayout

/**
 * ⭐⭐⭐ KOMPOSISI PRODUKSI — merakit [CardService] dari adapter reader.
 *
 * ⭐⭐⭐ Kenapa factory ini penting
 * ------------------------------
 *Selama ini `CardService` **tidak pernah dikonstruksi** di produksi
 * (gap yang tercatat di vault §3.10). Tanpa factory ini, logika kartu kita
 * punya tapi tidak pernah terpakai.
 *
 * ⭐ Rantai dependensi (semua ke satu arah):
 * ```
 * MddNativeEngine   → libmdd-lib.so + libnative-lib.so   (I/O & ticketing)
 *        ↓ CardReader
 * MddCardReader     → adapter ke interface CardReader milik kita
 *        ↓
 * MifareCardSession → logika value block + MAC + counter (KITA)
 *        ↓
 * CardService       → orchestrasi + cek UID (KITA)
 * ```
 *
 * ⭐ Kunci sektor venue = **kunci default (factory) MIFARE** (`FF` x 6) dari
 * [SectorKeyProvider.venueFactoryKeys] — **bukan** hardcode di file ini, dan
 * **bukan** master key produksi. Nilai tidak pernah dicetak ke log.
 *
 * ⭐ Bukti lapangan 7 Des 2026 (sweep sektor 0..15 x keyType A/B pada kartu
 * venue): kunci factory **LOLOS di semua sektor** ⇒ kartu venue belum
 * dipersonalisasi di level kunci sektor ⇒ satu kunci (default) cukup.
 *
 * ⭐ `SectorKeyProvider` tinggal di `card-reader-vendor` — di situlah
 * `libloket-lib.so` berada (dipakai jalur **legacy LOKET** / probe).
 */
object CardServiceFactory {

    /**
     * ⭐ Bangun [CardService] dengan reader MDD (USB DECARD).
     *
     * ⭐ **Jalur native**: kalau [engine] adalah [MddNativeEngine], engine itu
     * diteruskan ke [CardService] sebagai jalur tulis **native** — top up
     * jalan di dalam sesi kartu vendor (`libmdd-lib.so`).
     *
     * ⚠️ Payload venue **tidak** boleh di-hardcode di sini. Ia disuntik dari
     *    luar lewat [nativePayloadProvider] (sumber: key ceremony / file
     *    payload di perangkat) ⇒ file `loket/` & `gate/` tidak perlu diubah.
     *    Kalau provider `null` (atau payload kosong) ⇒ [CardService] tetap
     *    jalan **jalur DECARD** (fallback aman).
     *
     * @param context konteks aplikasi.
     * @param engine engine ticketing vendor; default = [MddNativeEngine].
     * @param nativePayloadProvider supplier payload venue (hex).
     * @return service siap pakai.
     */
    fun createWithMdd(
        context: Context,
        engine: MddEngine = MddNativeEngine(context.applicationContext),
        nativePayloadProvider: (() -> String?)? = null,
        /**
         * ⭐⭐⭐ Kandidat transport kedua — NFC built-in (opsional).
         *
         * 28 Des 2026: perangkat Gate klien diklaim punya reader built-in yang
         * belum tentu USB DECARD ⇒ rantai transport memakai beberapa kandidat.
         * Nol ⇒ hanya DECARD_USB (perilaku lama, tetap proven).
         */
        nfcReader: ProbeableCardReader? = null,
    ): CardService {
        val keys = loadSectorKeys()
        val payloadSupplier = nativePayloadProvider ?: { null }

        // ⭐⭐⭐ Port aktivasi NATIVE VENDOR (Task 8, 10 Des 2026).
        //
        // Penulisan value block blok 12 lewat `dc_write_hex` **terbukti GAGAL
        // `FFFF` di SEMUA kartu** — termasuk kartu venue `CB77F59F` yang
        // top-up native-nya **berhasil**. Jadi aktivasi kartu WAJIB lewat
        // native vendor (`mddTicketingSetPerso`).
        //
        // ⚠️ Port ini memakai **payload venue apa adanya** — TIDAK pernah
        //    forge `MDD_WK` di jalur tulis (forge ⇒ `0x5001`).
        val nativePort = (engine as? MddNativeEngine)?.let { nativeEngine ->
            MddNativeActivationPort(
                context = context.applicationContext,
                engine = nativeEngine,
                payloadProvider = payloadSupplier,
            )
        }

        // ⭐⭐⭐ PEMBACA KARTU DINAMIS (28 Des 2026, Aji): jangan hardcode
        // jenis reader — susun **rantai transport** sesuai device yang dipakai.
        //
        // Urutan:
        //  1. DECARD_USB (proven di tablet Loket) — **prioritas** ⇒ perangkat
        //     yang sudah bekerja TIDAK berubah perilakunya (nol regresi).
        //  2. NFC_BUILTIN (kalau perangkat mendukung reader mode MIFARE).
        //
        // Kandidat yang tidak tersedia otomatis dilewati.
        //
        // ⭐⭐⭐ 31 Des 2026 — BUG: baris ini mendefinisikan **variabel lokal**
        // `nfcReader` yang MENYEMBUNYIKAN parameter fungsi ⇒ parameter
        // selalu diabaikan ⇒ kandidat NFC tidak pernah ditambahkan.
        // ⇒ variabel lokal DIHAPUS; parameter yang dipakai.
        val reader = CompositeCardReader(
            buildList {
                add(MddCardReader(engine))
                nfcReader?.let { add(it) }
            },
        )

        return CardService(
            reader = reader,
            keys = keys,
            // ⭐ `MddEngine` (interface) tidak punya `openVendorSession` /
            //   `topUpWithOutcome` ⇒ cast ke kontrak native-nya.
            nativeEngine = engine as? NativeCardEngine,
            nativePayloadProvider = payloadSupplier,
            // ⭐ Aktivasi lewat native (kalau engine native tersedia);
            //   kalau tidak ⇒ fallback `ValueBlockActivator` (internal).
            nativeActivationPort = nativePort,
        )
    }

    /**
     * ⭐ Kunci sektor **venue ticketing** (jalur produksi).
     *
     * ⭐ Sumber = kunci default (factory) MIFARE `FF` x 6, dibuktikan empiris
     * di lapangan 7 Des 2026: sweep 32 kombinasi (sektor 0..15 x keyType
     * A/B) pada kartu venue → kunci factory **LOLOS di semua 16 sektor**.
     * Kartu venue belum dipersonalisasi di level kunci sektor ⇒ satu kunci
     * (default) cukup, tanpa peta per sektor.
     *
     * ⚠️ Kunci legacy produk LOKET (`static_key1`/`static_key2` dari
     * `libloket-lib.so`) **tidak dipakai** di produksi — gagal auth pada
     * kartu venue.
     *
     * ⚠️ Nilai kunci **tidak pernah** dicetak ke log.
     */
    fun loadSectorKeys(): CardKeys = SectorKeyProvider.venueFactoryKeys()

    /**
     * ⭐ Sector tempat value block utama berada.
     *
     * Blok 12 → sektor 3 (12 / 4). Dipakai saat prepping operasi tulis
     * supaya auth dilakukan sekali untuk seluruh value block.
     */
    val MAIN_SECTOR: Int = MifareLayout.sectorOf(MifareLayout.MAIN_VALUE_BLOCK)
}
