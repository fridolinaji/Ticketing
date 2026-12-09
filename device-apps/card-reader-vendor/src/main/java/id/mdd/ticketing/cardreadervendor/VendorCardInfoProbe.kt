package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE INFO KARTU (read-only) — Sesi C Tahap 6B, 9 Des 2026
 *
 * ⭐ TUJUAN
 * ---------
 * Membaca **informasi persona kartu** lewat JNI native
 * `mddTicketingCardInfoJNI` — nilai yang dipakai native saat membandingkan
 * expiry kartu terhadap `cSessionId` (waktu sekarang).
 *
 * Penolakan top-up `0x100f` (4111 `ERROR_CARD_EXPIRED`) berarti nilai
 * expiry kartu lebih kecil dari `cSessionId`. Probe ini memberitahu kita
 * **nilai persisnya** — tanpa perlu menebak layout blok persona.
 *
 * ⭐⭐⭐ 100% READ-ONLY
 * --------------------
 * - Nol `dc_write_hex`, nol `mifareWriteBlock`, nol `mddTicketingSetPerso`.
 * - Hanya `findCard` + `mddTicketingCardInfoJNI` + `mddTicketingGetRegDbJNI`.
 * - Tidak ada yang diubah di kartu maupun di server.
 *
 * ⭐ ATURAN MUTLAK
 * -----------------
 * - **Satu stack native per proses** — memakai `MddNativeEngine` app.
 * - `activateDebug` hanya sekali per sesi (sudah diatur `VendorCardSession`).
 * - Secret tidak dicetak; nilai kartu yang dicetak hanya yang non-sensitive
 *   (expiry, saldo, tipe) — UID & nomor kartu disamarkan sebagian.
 *
 * PEMAKAIAN:
 * ```
 * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.CARD_INFO_PROBE
 * ```
 */
object VendorCardInfoProbe {

    private const val TAG = "VendorCardInfo"

    /** Payload venue (hex terenkripsi) di storage privat app. */
    private const val PAYLOAD_VENUE = "vendor_dr.hex"

    /** Anti-probe-ganda. */
    private val running = AtomicBoolean(false)

    /** Broadcast receiver pemicu on-demand dari ADB. */
    class ProbeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Thread { run(context) }.start()
        }
    }

    fun run(context: Context) {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "probe: sedang berjalan — abaikan pemicu tambahan")
            return
        }
        try {
            runInner(context.applicationContext)
        } catch (t: Throwable) {
            Log.e(TAG, "probe: gagal total: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            running.set(false)
        }
    }

    private fun runInner(app: Context) {
        // ── 1) Payload venue ───────────────────────────────────────────
        val venueFile = File(app.filesDir, PAYLOAD_VENUE)
        if (!venueFile.exists()) {
            Log.e(TAG, "probe: payload venue tidak ada: ${venueFile.absolutePath}")
            return
        }
        val rawPayload = venueFile.readText().trim()
        Log.i(TAG, "probe: payload venue terbaca, panjang hex=${rawPayload.length}")

        // ── 2) Engine (SATU stack native per proses) ───────────────────
        val engine = MddNativeEngine.shared(app)
        if (!engine.activateLibrary()) {
            Log.e(TAG, "probe: engine native gagal aktif")
            return
        }
        Log.i(TAG, "probe: engine aktif")

        // ── 3) Deteksi kartu ───────────────────────────────────────────
        val snapshot = engine.readCard(timeoutMs = 5000)
        if (snapshot == null) {
            Log.w(TAG, "probe: tidak ada kartu di reader — probe dihentikan")
            return
        }
        Log.i(
            TAG,
            "probe: kartu terdeteksi uid=%s… tipe=%d".format(
                snapshot.uid.joinToString("") { "%02X".format(it) }.take(6),
                snapshot.cardType,
            ),
        )

        // ── 4) Payload + sesi vendor ───────────────────────────────────
        // Resolver 2 tahap: ambil kunci kartu dari sesi yang gagal
        // validasi, lalu forge payload dengan kunci kartu tsb.
        val seed = runCatching { android.os.Build.SERIAL.orEmpty() }.getOrDefault("")
        val venuePayload = VendorPayloadResolver.resolve(app.filesDir, seed, engine)
        if (venuePayload == null) {
            Log.e(TAG, "probe: payload venue tidak tersedia")
            return
        }
        val session = engine.openVendorSession(venuePayload)
        Log.i(TAG, "probe: sesi ok=${session.ok} error=${session.error}")
        if (!session.ok) {
            Log.w(TAG, "probe: sesi vendor gagal — info kartu tidak bisa dibaca")
            return
        }

        // ── 5) Baca info persona kartu (READ-ONLY) ────────────────────
        val info = engine.withMddLib { mdd ->
            val strArr = arrayOfNulls<String>(1)
            val strArr2 = arrayOfNulls<String>(1)
            val balance = IntArray(1)
            val point = IntArray(1)
            val ignored = IntArray(1)
            val cardExpiry = IntArray(1)
            val ticketExpiry = IntArray(1)
            val deposit = IntArray(1)
            val minBalance = IntArray(1)
            val err = IntArray(1)
            val ok = runCatching {
                mdd.mddTicketingCardInfoJNI(
                    strArr, balance, point, ignored,
                    cardExpiry, ticketExpiry, strArr2,
                    deposit, minBalance, err,
                )
            }.getOrDefault(false)
            CardInfo(
                ok = ok,
                errorCode = err[0],
                cardNumber = strArr[0].orEmpty(),
                name = strArr2[0].orEmpty(),
                cardExpiry = cardExpiry[0],
                ticketExpiry = ticketExpiry[0],
                balance = balance[0],
                point = point[0],
                deposit = deposit[0],
                minBalance = minBalance[0],
            )
        }

        if (info == null) {
            Log.e(TAG, "probe: mddMoneyLib tidak aktif")
            return
        }
        if (!info.ok) {
            Log.e(TAG, "probe: mddTicketingCardInfoJNI gagal err=0x%04x".format(info.errorCode))
            return
        }

        val nowSec = (System.currentTimeMillis() / 1000L).toInt()
        val expiry = info.cardExpiry.toLong() and 0xFFFFFFFFL
        val ticketExpiry = info.ticketExpiry.toLong() and 0xFFFFFFFFL
        val expired = expiry in 1..nowSec.toLong()

        Log.i(TAG, "probe: ⭐ cardNumber=${maskNumber(info.cardNumber)} name=${info.name}")
        Log.i(TAG, "probe: ⭐ cardExpirity=$expiry (${iso(expiry)})")
        Log.i(TAG, "probe: ⭐ ticketExpirity=$ticketExpiry (${iso(ticketExpiry)})")
        Log.i(TAG, "probe: ⭐ now(cSessionId)=$nowSec → kartu EXPIRED=$expired")
        Log.i(
            TAG,
            "probe: saldo=${info.balance} point=${info.point} deposit=${info.deposit} minBalance=${info.minBalance}",
        )

        // ── 6) REG DB (16 digit: epoch issued + 6 nol) ─────────────────
        val regDb = engine.withMddLib { mdd ->
            val out = arrayOfNulls<String>(1)
            val ints = IntArray(1)
            val ok = runCatching { mdd.mddTicketingGetRegDbJNI(out, ints) }.getOrDefault(false)
            if (ok) out[0].orEmpty() else ""
        }
        Log.i(TAG, "probe: regDb=$regDb")

        engine.releaseCard()
    }

    /** Samarkan nomor kartu: sisakan 4 digit terakhir saja. */
    private fun maskNumber(value: String): String {
        if (value.isBlank()) return "(kosong)"
        return if (value.length <= 4) "*".repeat(value.length) else "…" + value.takeLast(4)
    }

    /** Epoch detik → teks `yyyy-MM-dd HH:mm:ss` WIB. */
    private fun iso(epochSec: Long): String {
        if (epochSec <= 0L) return "tidak valid"
        // ⚠️ Tablet Android 7.1.1 (API 25) — `java.time` butuh API 26
        // kecuali core library desugaring aktif. Pakai SimpleDateFormat.
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("Asia/Jakarta")
        return fmt.format(java.util.Date(epochSec * 1000L))
    }

    /** Hasil baca info kartu. */
    private data class CardInfo(
        val ok: Boolean,
        val errorCode: Int,
        val cardNumber: String,
        val name: String,
        val cardExpiry: Int,
        val ticketExpiry: Int,
        val balance: Int,
        val point: Int,
        val deposit: Int,
        val minBalance: Int,
    )
}
