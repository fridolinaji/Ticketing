package id.mdd.ticketing.gate.domain

import android.content.Context
import android.util.Log

/**
 * ⭐⭐⭐ CACHE BIAYA GATE — harga masuk wahana.
 *
 * ⭐ sourced dari `gate/sync` → `product_price` (integer rupiah).
 *
 * ⭐⭐⭐ KENAPA HARUS DI-CACHE LOKAL:
 * Gerbang **tidak boleh menunggu server** untuk memotong saldo. Kalau
 * tablet offline (lalu lintas jaringan/SNI di area padat), harga tetap
 * harus diketahui supaya:
 * ```
 *   baca kartu → cek saldo >= fee → potong → buka palang
 * ```
 * bisa berjalan penuh tanpa internet.
 *
 * ⚠️ **ANGKA EXACT** — harga adalah integer rupiah (bukan float, bukan
 * string desimal). Nilai 0 berarti "harga belum diketahui" ⇒ caller
 * **wajib** menolak memotong (fail-closed), bukan potong 0.
 */
object GateFeeCache {

    private const val PREFS = "gate_fee_cache"
    private const val KEY_FEE = "product_price"

    private const val TAG = "GateFeeCache"

    /** Harga gate terakhir yang diketahui (integer rupiah). 0 = belum diketahui. */
    @Volatile
    var fee: Int = 0
        private set

    /**
     * ⭐ Muat harga tersimpan dari storage (dipanggil saat app start).
     *
     * @return harga tersimpan, atau 0 kalau belum pernah disimpan.
     */
    fun load(context: Context): Int {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        fee = prefs.getInt(KEY_FEE, 0)
        Log.i(TAG, "harga gate dari cache = $fee")
        return fee
    }

    /**
     * ⭐ Simpan harga baru (dipanggil setelah `gate/sync` sukses).
     *
     * @param newFee harga dalam integer rupiah. Nilai <= 0 diabaikan
     *   (tidak menimpa harga yang valid dengan 0).
     */
    fun save(context: Context, newFee: Int) {
        if (newFee <= 0) {
            Log.w(TAG, "harga gate tidak valid ($newFee) — cache tidak diubah")
            return
        }
        fee = newFee
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_FEE, newFee)
            .apply()
        Log.i(TAG, "harga gate disimpan = $newFee")
    }
}
