package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ DIAGNOSTIK STATE PERSONA KARTU (read-only) — Sesi C Tahap 7, 9 Des 2026
 *
 * ⭐ LATAR
 * -------
 * Trace native pada top-up (hasil instrumentasi driver `m1Auth`/`m1ReadBlock`):
 * ```
 * m1Auth  sector 0..4  keyFp=CE8BEE   (= FF×6, semua BERHASIL)
 * m1ReadBlock 1, 2, 4, 5, 8, 9, 12, 14, 16, 18
 * (TIDAK ada m1WriteBlock / m1ValueOps)
 * ```
 * ⇒ `0x5001` **bukan** dari auth sektor — melainkan dari **validasi setelah
 * semua blok terbaca** (persona / expiry / MAC).
 *
 * Probe ini memetakan state persona kartu lewat API native yang READ-ONLY:
 * `mddTicketingGetCardType`, `mddTicketingGetClear`, `mddTicketingGetRegDb`,
 * `mddTicketingHistory`, plus `mddTicketingActivate` (output lengkap).
 * Tidak ada WRITE apa pun.
 *
 * PEMAKAIAN:
 * ```
 * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.PERSONA_DIAG_PROBE
 * ```
 */
object VendorPersonaDiagProbe {

    private const val TAG = "PersonaDiag"

    private val running = AtomicBoolean(false)

    class ProbeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Thread { run(context, intent) }.start()
        }
    }

    fun run(context: Context, intent: Intent? = null) {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "probe: sedang berjalan")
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
        val engine = MddNativeEngine.shared(app)
        if (!engine.activateLibrary()) {
            Log.e(TAG, "probe: engine native gagal aktif")
            return
        }
        val seed = runCatching { android.os.Build.SERIAL.orEmpty() }.getOrDefault("")
        val payload = VendorPayloadResolver.resolve(app.filesDir, seed, engine)
        if (payload == null) {
            Log.e(TAG, "probe: payload venue tidak tersedia")
            return
        }
        val session = engine.openVendorSession(payload)
        Log.i(TAG, "probe: sesi ok=${session.ok} error=${session.error}")
        if (!session.ok) return

        engine.withMddLib { mdd ->
            // ── 1. Card type ────────────────────────────────────────────
            runCatching {
                val out = IntArray(4)
                val inArr = IntArray(4)
                val ok = mdd.mddTicketingGetCardType(out, inArr)
                Log.i(TAG, "probe: GetCardType ok=$ok out=${out.joinToString(",")} in=${inArr.joinToString(",")}")
            }.onFailure { Log.w(TAG, "probe: GetCardType exception ${it.message}") }

            // ── 2. Clear flags ──────────────────────────────────────────
            runCatching {
                val out = IntArray(4)
                val ok = mdd.mddTicketingGetClear(out)
                Log.i(TAG, "probe: GetClear ok=$ok out=${out.joinToString(",")}")
            }.onFailure { Log.w(TAG, "probe: GetClear exception ${it.message}") }

            // ── 3. RegDB ────────────────────────────────────────────────
            runCatching {
                val str = arrayOfNulls<String>(1)
                val out = IntArray(4)
                val ok = mdd.mddTicketingGetRegDbJNI(str, out)
                Log.i(TAG, "probe: GetRegDb ok=$ok regDb=${str[0]} out=${out.joinToString(",")}")
            }.onFailure { Log.w(TAG, "probe: GetRegDb exception ${it.message}") }

            // ── 4. History ──────────────────────────────────────────────
            runCatching {
                val str = arrayOfNulls<String>(1)
                val out = IntArray(4)
                val ok = mdd.mddTicketingHistory(str, out)
                Log.i(TAG, "probe: History ok=$ok out=${out.joinToString(",")} str=${str[0]}")
            }.onFailure { Log.w(TAG, "probe: History exception ${it.message}") }

            // ── 5. Card info (expiry/type/balance) ─────────────────────
            runCatching {
                val str = arrayOfNulls<String>(1)
                val str2 = arrayOfNulls<String>(1)
                val balance = IntArray(1)
                val point = IntArray(1)
                val ignored = IntArray(1)
                val cardExp = IntArray(1)
                val ticketExp = IntArray(1)
                val deposit = IntArray(1)
                val minBal = IntArray(1)
                val err = IntArray(1)
                val ok = mdd.mddTicketingCardInfoJNI(
                    str, balance, point, ignored,
                    cardExp, ticketExp, str2,
                    deposit, minBal, err,
                )
                Log.i(
                    TAG,
                    "probe: CardInfo ok=$ok name=${str[0]} name2=${str2[0]} saldo=${balance[0]} " +
                        "cardExp=${cardExp[0]} (${iso(cardExp[0].toLong() and 0xFFFFFFFFL)}) " +
                        "ticketExp=${ticketExp[0]} deposit=${deposit[0]} minSaldo=${minBal[0]} err=${err[0]}",
                )
            }.onFailure { Log.w(TAG, "probe: CardInfo exception ${it.message}") }

            // ── 6. Activate (output lengkap) ────────────────────────────
            runCatching {
                val str = arrayOfNulls<String>(1)
                val out = IntArray(6)
                val ok = mdd.mddTicketingActivate(str, out)
                Log.i(TAG, "probe: Activate ok=$ok out=${out.joinToString(",")} str=${str[0]}")
            }.onFailure { Log.w(TAG, "probe: Activate exception ${it.message}") }
        }
        engine.releaseCard()
    }

    private fun iso(epochSec: Long): String {
        if (epochSec <= 0L) return "tidak valid"
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("Asia/Jakarta")
        return fmt.format(java.util.Date(epochSec * 1000L))
    }
}
