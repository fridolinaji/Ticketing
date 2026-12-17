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
 *
 * ⭐⭐⭐ FASE 7 — FEE **PER GATE**:
 * 1 terminal bisa melayani BEBERAPA wahana ⇒ tiap wahana punya `kode_gate`
 * sendiri (bucket sendiri) dan harganya bisa BEDA. Dulu cache cuma punya
 * 1 `fee` global ⇒ harga salah untuk wahana lain ⇒ saldo kartu bisa
 * dipotong dari bucket yang salah.
 *
 * `kode_gate = 0` = bucket "belum dialokasikan" ⇒ **TIDAK** boleh dipakai
 * sebagai fee gerbang (hasilnya 0).
 */
object GateFeeCache {

    private const val PREFS = "gate_fee_cache"
    private const val KEY_FEE = "product_price"
    private const val KEY_PREFIX_FEE_GATE = "fee_gate_"

    private const val TAG = "GateFeeCache"

    /**
     * ⭐ Store fee per gate — abstraksi agar bisa diuji tanpa Android runtime.
     */
    interface Store {
        fun readInt(key: String, fallback: Int): Int
        fun writeInt(key: String, value: Int)
    }

    /**
     * ⭐ Store in-memory — dipakai unit test JVM (tanpa Context).
     */
    class MemoryStore : Store {
        private val values = mutableMapOf<String, Int>()

        override fun readInt(key: String, fallback: Int): Int = values[key] ?: fallback

        override fun writeInt(key: String, value: Int) {
            values[key] = value
        }
    }

    /**
     * ⭐ Store SharedPreferences (Android).
     */
    class PrefsStore(private val context: Context) : Store {
        override fun readInt(key: String, fallback: Int): Int =
            context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(key, fallback)

        override fun writeInt(key: String, value: Int) {
            context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putInt(key, value)
                .apply()
        }
    }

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
        fee = PrefsStore(context).readInt(KEY_FEE, 0)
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
        PrefsStore(context).writeInt(KEY_FEE, newFee)
        Log.i(TAG, "harga gate disimpan = $newFee")
    }

    // ── FASE 7 — per `kode_gate` ─────────────────────────────────────

    /**
     * ⭐ Simpan fee untuk 1 `kode_gate`.
     *
     * Aturan:
     *  - `kode_gate <= 0` ⇒ **diabaikan** (bucket "belum dialokasikan"
     *    bukan gate operasional ⇒ tak boleh jadi harga gerbang).
     *  - `fee <= 0` ⇒ **diabaikan** (harga belum diketahui ≠ gratis).
     *  - Tiap gate independen — fee valid tidak menimpa fee gate lain.
     *  - Fee default (global) **ikut diperbarui** ⇒ jalur device lama
     *    (`fee` global) tetap punya harga ⇒ gerbang offline tetap jalan.
     */
    fun save(store: Store, kodeGate: Int, fee: Int) {
        if (kodeGate <= 0) {
            Log.w(TAG, "kode gate tidak valid ($kodeGate) — cache tidak diubah")
            return
        }
        if (fee <= 0) {
            Log.w(TAG, "harga gate $kodeGate tidak valid ($fee) — cache tidak diubah")
            return
        }
        store.writeInt(KEY_PREFIX_FEE_GATE + kodeGate, fee)

        // ⭐ Fee default = harga terakhir yang diketahui (path device lama).
        store.writeInt(KEY_FEE, fee)
    }

    /**
     * ⭐ Fee untuk 1 `kode_gate` — 0 = belum diketahui (fail-closed).
     */
    fun feeOf(store: Store, kodeGate: Int): Int {
        if (kodeGate <= 0) {
            return 0
        }
        return store.readInt(KEY_PREFIX_FEE_GATE + kodeGate, 0)
    }

    /**
     * ⭐ Fee default (global) — dipakai device lama / fallback.
     */
    fun defaultFee(store: Store): Int = store.readInt(KEY_FEE, 0)

    /**
     * ⭐⭐⭐ FASE 7 — gate yang sedang dilayani device ini.
     *
     * Diisi dari `gate/sync` → `kode_gate` (gate milik terminal). 0 = belum
     * diketahui / ambigu ⇒ caller pakai fee default.
     */
    @Volatile
    var activeKodeGate: Int = 0
        private set

    /**
     * ⭐ Set gate aktif device (dari sync).
     */
    fun setActiveGate(kodeGate: Int) {
        if (kodeGate > 0) {
            activeKodeGate = kodeGate
        }
    }

    /**
     * ⭐ Fee untuk gate yang sedang dilayani device.
     *
     * Gate aktif belum diketahui ⇒ **fee default** (device lama).
     * Gate aktif diketahui tapi fee-nya 0 ⇒ **0** (fail-closed: "harga
     * belum diketahui" ⇒ gerbang menolak potong, bukan potong gratis).
     */
    fun activeFee(store: Store): Int {
        if (activeKodeGate > 0) {
            return feeOf(store, activeKodeGate)
        }
        return defaultFee(store)
    }
}
