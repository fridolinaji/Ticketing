package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE SET-EXPIRY VIA NATIVE (WRITE) — Sesi C Tahap 7, 9 Des 2026
 *
 * ⭐ TUJUAN
 * ---------
 * `mddTicketingSetPerso` gagal `0x5001` (`ERROR_MIFARE_AUTH`), padahal kartu
 * **bukan** kartu kosong (semua sektor auth `FF×6` ✅, dan `post_perso` vendor
 * juga memakai `DEFAULT_KEY_A = FF×6`). Jadi ada jalur native lain untuk
 * menulis masa berlaku: **`mddTicketingGateSetExpirity`**, yang diekspos vendor
 * lewat `readerLib.readerMddTicketingSetExpirity`.
 *
 * Kontrak parameter disalin dari pemakaian vendor `mddTicketingGateTopup`:
 * ```
 * mddTicketingGateTopup(kodeGate, quantity, cSessionId, hostCardExtendExpirity, 1, iArr)
 * ```
 * ⇒ untuk expiry: `p1=kodeGate`, `p2=quantity`, `p3=cSessionId`,
 *   `p4=expiry baru (epoch absolut)`, `p5=1`, `status[]` = out.
 *
 * Probe ini mencoba **beberapa kombinasi p1/p2** dan setelah tiap percobaan
 * **membaca balik** info kartu (expiry kartu, expiry tiket, saldo, tipe) —
 * supaya efeknya terverifikasi, bukan diasumsikan. Jika tidak ada yang mengubah
 * expiry, kartu **tidak tersentuh** pada bagian persona.
 *
 * PEMAKAIAN:
 * ```
 * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.SET_EXPIRY_PROBE
 * # opsional: --ei expiry <epoch absolut>
 * ```
 */
object VendorExpiryProbe {

    private const val TAG = "VendorExpiry"

    private val running = AtomicBoolean(false)

    /** Default: sekarang + 365 hari. */
    private const val DEFAULT_DELTA_SEC = 31536000L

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
            runInner(context.applicationContext, intent)
        } catch (t: Throwable) {
            Log.e(TAG, "probe: gagal total: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            running.set(false)
        }
    }

    private fun runInner(app: Context, intent: Intent?) {
        val engine = MddNativeEngine.shared(app)
        if (!engine.activateLibrary()) {
            Log.e(TAG, "probe: engine native gagal aktif")
            return
        }
        val seed = runCatching { android.os.Build.SERIAL.orEmpty() }.getOrDefault("")
        val resolvedPayload = VendorPayloadResolver.resolve(app.filesDir, seed, engine)
        if (resolvedPayload == null) {
            Log.e(TAG, "probe: payload venue tidak tersedia")
            return
        }
        val session = engine.openVendorSession(resolvedPayload)
        Log.i(TAG, "probe: sesi ok=${session.ok} error=${session.error}")
        if (!session.ok) {
            Log.w(TAG, "probe: sesi vendor gagal")
            return
        }

        val before = readCardInfo(engine)
        if (before == null) {
            Log.e(TAG, "probe: gagal baca info kartu")
            return
        }
        Log.i(
            TAG,
            "probe: SEBELUM → cardExpiry=${before.expiryText} ticketExpiry=${before.ticketExpiryText} " +
                "tipe=${before.cardType} saldo=${before.balance} name=${before.name}",
        )

        val cSessionId = (System.currentTimeMillis() / 1000L).toInt()
        val absoluteOverride = intent?.getLongExtra("expiry", 0L) ?: 0L
        val newExpiry = if (absoluteOverride > 0L) {
            absoluteOverride.toInt()
        } else {
            (cSessionId.toLong() + DEFAULT_DELTA_SEC).toInt()
        }
        Log.i(TAG, "probe: cSessionId=$cSessionId expiryBaru=$newExpiry (${iso(newExpiry.toLong() and 0xFFFFFFFFL)})")

        // Kombinasi (p1, p2) yang dicoba — sesuai pola `mddTicketingGateTopup`.
        val combos = listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1)
        for ((p1, p2) in combos) {
            val status = IntArray(1)
            val ok = engine.withMddLib { mdd ->
                runCatching {
                    mdd.mddTicketingGateSetExpirity(p1, p2, cSessionId, newExpiry, 1, status)
                }.getOrDefault(false)
            } ?: false
            Log.i(TAG, "probe: GateSetExpirity(p1=$p1 p2=$p2) -> ok=$ok status=0x%04x".format(status[0]))
            val after = readCardInfo(engine)
            if (after == null) {
                Log.w(TAG, "probe: gagal baca info kartu setelah percobaan")
                continue
            }
            Log.i(
                TAG,
                "probe: SESUDAH  → cardExpiry=${after.expiryText} ticketExpiry=${after.ticketExpiryText} " +
                    "tipe=${after.cardType} saldo=${after.balance}",
            )
            if (after.expiryEpoch != before.expiryEpoch || after.ticketExpiryEpoch != before.ticketExpiryEpoch) {
                Log.i(TAG, "probe: ⭐ EXPIRY BERUBAH pada kombinasi p1=$p1 p2=$p2")
                engine.releaseCard()
                return
            }
        }
        Log.w(TAG, "probe: tidak ada kombinasi yang mengubah expiry")
        engine.releaseCard()
    }

    /** Baca info persona kartu (read-only). */
    private fun readCardInfo(engine: MddNativeEngine): CardInfo? = engine.withMddLib { mdd ->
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
        if (!ok) return@withMddLib null
        CardInfo(
            name = strArr2[0].orEmpty(),
            expiryEpoch = cardExpiry[0].toLong() and 0xFFFFFFFFL,
            ticketExpiryEpoch = ticketExpiry[0].toLong() and 0xFFFFFFFFL,
            balance = balance[0],
            cardType = -1,
        )
    }

    private data class CardInfo(
        val name: String,
        val expiryEpoch: Long,
        val ticketExpiryEpoch: Long,
        val balance: Int,
        val cardType: Int,
    ) {
        val expiryText: String get() = iso(expiryEpoch)
        val ticketExpiryText: String get() = iso(ticketExpiryEpoch)
    }

    private fun iso(epochSec: Long): String {
        if (epochSec <= 0L) return "tidak valid"
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("Asia/Jakarta")
        return fmt.format(java.util.Date(epochSec * 1000L))
    }
}
