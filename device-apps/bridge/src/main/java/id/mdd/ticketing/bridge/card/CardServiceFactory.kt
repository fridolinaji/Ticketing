package id.mdd.ticketing.bridge.card

import android.content.Context
import id.mdd.ticketing.cardreadervendor.SectorKeyProvider
import id.mdd.ticketing.cardreadervendor.MddCardReader
import id.mdd.ticketing.cardreadervendor.MddEngine
import id.mdd.ticketing.cardreadervendor.MddNativeEngine
import id.mdd.ticketing.shared.card.CardKeys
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
 * ⭐ Kunci sektor diambil dari `libloket-lib.so` (`SectorKeyProvider`) —
 * **bukan** hardcode, dan **bukan** master key produksi. Nilai tidak pernah
 * dicetak ke log.
 *
 * ⭐ `SectorKeyProvider` tinggal di `card-reader-vendor` — di situlah
 * `libloket-lib.so` berada, jadi tidak perlu dependensi silang ke modul NFC.
 */
object CardServiceFactory {

    /**
     * ⭐ Bangun [CardService] dengan reader MDD (USB DECARD).
     *
     * @param context konteks aplikasi.
     * @param engine engine ticketing vendor; default = [MddNativeEngine].
     * @return service siap pakai.
     * @throws IllegalStateException kalau kunci sektor tidak bisa dimuat.
     */
    fun createWithMdd(
        context: Context,
        engine: MddEngine = MddNativeEngine(context.applicationContext),
    ): CardService {
        val keys = loadSectorKeys(context)
        return CardService(reader = MddCardReader(engine), keys = keys)
    }

    /**
     * ⭐ Muat kunci sektor dari `libloket-lib.so` milik APK.
     *
     * ⭐ Mapping (hasil reverse engineering `loketIsMyCard` @ `0xda4`):
     * - `static_key1` → sektor **0**
     * - `static_key2` → sektor **1, 2, 3, 5, 6, 7, 8**
     *
     * (Sektor 4 & 15 tidak dipakai — tipikal kartu ticketing 1K/4K.)
     *
     * ⚠️ Nilai kunci **tidak pernah** dicetak. Kegagalan = exception
     * (fail-fast), bukan diam-diam pakai default 0xFF.
     */
    fun loadSectorKeys(context: Context): CardKeys {
        val extracted = SectorKeyProvider.loadFromApk(context)

        val map = HashMap<Int, ByteArray>()
        map[0] = extracted.key1
        for (sector in intArrayOf(1, 2, 3, 5, 6, 7, 8)) {
            map[sector] = extracted.key2
        }

        return CardKeys(
            sectorKeys = map,
            defaultKey = extracted.key1,
        )
    }

    /**
     * ⭐ Sector tempat value block utama berada.
     *
     * Blok 12 → sektor 3 (12 / 4). Dipakai saat prepping operasi tulis
     * supaya auth dilakukan sekali untuk seluruh value block.
     */
    val MAIN_SECTOR: Int = MifareLayout.sectorOf(MifareLayout.MAIN_VALUE_BLOCK)
}
