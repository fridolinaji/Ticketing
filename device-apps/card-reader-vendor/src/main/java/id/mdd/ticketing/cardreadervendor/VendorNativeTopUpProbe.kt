package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE TOP-UP NATIVE dengan `cSessionId` kendali (Sesi C Tahap 7, 9 Des 2026)
 *
 * ⭐ KENAPA PROBE INI ADA
 * ----------------------
 * Kontrak vendor `MifareTicketingV2.topupBalanceCardTask`:
 * ```java
 * cSessionId = (int) (new Date().getTime() / 1000);
 * findCard(...); getCardInfoNative(...);
 * if (cardType != 3 && cardType != 4) → ERROR_WRONG_CARD_TYPE
 * if (cardNumberInquiry != lastCard.cardNumber) → ERROR_INVALID_CARD
 * mddLib.mddTicketingBalanceTopupJNI(cSessionId, amount, iArr2, strArr, iArr)
 * ```
 * ⇒ **native membandingkan `cardExpirity` (dari blok persona kartu) terhadap
 * `cSessionId`** ⇒ penolakan `0x100f` (`ERROR_CARD_EXPIRED`).
 *
 * ⭐ Eksperimen: jalankan top-up dengan `cSessionId` = **sebelum** expiry kartu,
 * untuk membuktikan bahwa **seluruh jalur tulis nativeurfungsif** (auth sektor +
 * tulis value block + MAC) pada kartu ini. kalau berhasil ⇒ blocker只剩下
 * "kartuvenue ini sudah kedaluwarsa", bukan masalah kode.
 *
 * ⭐ TIDAK ada write di luar value block (tidak ada persona/re-expiry).
 *
 * PEMAKAIAN:
 * ```
 * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.NATIVE_TOPUP_PROBE
 * # opsional: --ei amount 50000   --ei session_offset -3600
 * ```
 */
object VendorNativeTopUpProbe {

    private const val TAG = "VendorTopUp"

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
        // ⭐ Mode payload: "venue" (ASLI, tanpa forge) atau "forged" (default).
        // ⭐ PENTING: native MENULIS dengan kunci sektor turunan dari WK payload.
        //   Kalau WK di-forge ke kunci kartu, turunan ≠ Key B di kartu ⇒ 0x5001.
        //   Since kartu CB77F59F sudah persona (Key B = turunan venue asli),
        //   payload **venue asli** wajib dipakai.
        val useVenue = intent?.getStringExtra("payload") == "venue"
        val payload: String = if (useVenue) {
            val venue = VenuePayloadProvider.venueFile(app.filesDir)
            if (venue == null) {
                Log.e(TAG, "probe: file payload venue tidak ada")
                return
            }
            Log.i(TAG, "probe: pakai payload venue ASLI (tanpa forge)")
            venue.hex
        } else {
            VendorPayloadResolver.resolve(app.filesDir, seed, engine) ?: run {
                Log.e(TAG, "probe: payload venue tidak tersedia")
                return
            }
        }
        val session = engine.openVendorSession(payload)
        Log.i(
            TAG,
            "probe: sesi ok=${session.ok} error=${session.error} " +
                "cardKeyFp=${session.cardKey?.let { VendorPayloadForge.fingerprint(it) }}",
        )
        if (!session.ok) {
            Log.w(TAG, "probe: lanjut lanjut (native mungkin sudah punya triple)")
        }

        val amount = intent?.getIntExtra("amount", 50000) ?: 50000
        val offset = intent?.getIntExtra("session_offset", -3600) ?: -3600

        val before = readCardInfo(engine)
        if (before == null) {
            Log.e(TAG, "probe: gagal baca info kartu")
            engine.releaseCard()
            return
        }
        Log.i(
            TAG,
            "probe: SEBELUM → expiry=${before.expiryEpoch} (${iso(before.expiryEpoch)}) " +
                "ticketExpiry=${before.ticketExpiryEpoch} saldo=${before.balance} tipe=${before.cardType}",
        )

        // ⭐ Sesi dicoba dengan 2 cSessionId:
        //   (1) SEKARANG  → kontrol (harus ditolak 0x100f kalau kartu expired)
        //   (2) SEBELUM expiry kartu → uji tulis native
        val now = (System.currentTimeMillis() / 1000L).toInt()
        val candidates = listOf(now, (before.expiryEpoch.toInt() + offset))
        for (cSessionId in candidates) {
            val blocks = IntArray(1)
            val strings = arrayOfNulls<String>(1)
            val status = IntArray(1)
            val ok = engine.withMddLib { mdd ->
                runCatching {
                    mdd.mddTicketingBalanceTopupJNI(cSessionId, amount, blocks, strings, status)
                }.getOrDefault(false)
            } ?: false
            Log.i(
                TAG,
                "probe: TOPUP cSessionId=$cSessionId (${iso(cSessionId.toLong())}) amount=$amount " +
                    "→ ok=$ok status=0x%04x blocks=%s str=%s".format(
                        status[0], blocks.joinToString(","), strings[0],
                    ),
            )
            if (ok) {
                val after = readCardInfo(engine)
                Log.i(
                    TAG,
                    "probe: SESUDAH → expiry=${after?.expiryEpoch} saldo=${after?.balance} tipe=${after?.cardType}",
                )
                break
            }
        }
        engine.releaseCard()
    }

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
            expiryEpoch = cardExpiry[0].toLong() and 0xFFFFFFFFL,
            ticketExpiryEpoch = ticketExpiry[0].toLong() and 0xFFFFFFFFL,
            balance = balance[0],
            cardType = -1,
        )
    }

    private data class CardInfo(
        val expiryEpoch: Long,
        val ticketExpiryEpoch: Long,
        val balance: Int,
        val cardType: Int,
    )

    private fun iso(epochSec: Long): String {
        if (epochSec <= 0L) return "tidak valid"
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("Asia/Jakarta")
        return fmt.format(java.util.Date(epochSec * 1000L))
    }
}
