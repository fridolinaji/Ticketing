package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE CLEANUP SALDO UJI (Sesi C Tahap 8, 9 Des 2026)
 *
 * ⭐ KENAPA PROBE INI ADA
 * ----------------------
 * Sepanjang investigasi top-up native, kartu venue `CB77F59F` **ditulis
 * beberapa kali** oleh probe (tidak ada satu pun yang lewat server):
 *
 * ```
 * 50.000  ← top-up physical pertama (Tahap 7: re-persona + isi saldo)
 *   100  ← eksperimen penentu "MDD=OK tidak perlu" (Tahap 8)
 * ─────
 * 50.100  ← saldo fisik sekarang, TIDAK ada di ledger server
 * ```
 *
 * Aturan keras: **jangan meninggalkan saldo uji di data asli**. Saldo
 * fisik harus kembali 0 supaya uji E2E berikutnya mulai dari titik nol
 * yang bersih dan bisa dibandingkan dengan ledger server.
 *
 * ⭐ URUTAN WAJIB — SESI VENDOR DIBUKA **DULU**
 * ---------------------------------------------
 * Bukti lapangan (9 Des 2026, 15:35): memanggil JNI ticketing
 * (`mddTicketingCardInfoJNI` / `mddTicketingCardResetBalance`) **sebelum**
 * `openVendorSession` ⇒ crash:
 *
 * ```
 * Abort message: 'art/runtime/java_vm_ext.cc:470] JNI DETECTED ERROR IN
 *                  APPLICATION: jmethodID was NULL'
 * ```
 *
 * Penyebabnya sudah teridentifikasi: JNI ticketing memanggil balik ke Java
 * lewat method ID yang NULL di APK kita (pola `findCardJNI` yang sudah
 * terdokumentasi). Solusinya: **buka sesi vendor dulu** (`openVendorSession`
 * → `activateDebug` + `mddTicketingActivate`), baru panggil JNI ticketing.
 * Pola ini persis sama dengan `VendorNativeTopUpProbe` yang terbukti jalan.
 *
 * ⭐ JALUR YANG DIPAKAI = JALUR VENDOR
 * -------------------------------------
 * Kontrak vendor `MifareTicketingV2.refundCardTask`:
 * ```java
 * findCard(...); getCardType(...);
 * if (cardType != 3 && cardType != 4) → ERROR_WRONG_CARD_TYPE
 * mddLib.mddTicketingCardResetBalance(iArr)            // ← cash-out: saldo → 0
 * if (!cashOutOnly) mddLib.mddTicketingGetClear(iArr)  // ← clear ticket
 * ```
 *
 * Di sini `cashOutOnly = true` ⇒ **hanya saldo** yang di-nol-kan;
 * persona/expiry/regDb kartu TIDAK disentuh.
 *
 * ⭐ VERIFIKASI WAJIB (read-back)
 * -------------------------------
 * Sesudah reset, saldo **dibaca ulang** dari kartu lalu dibandingkan
 * dengan 0. Kalau ≠ 0 ⇒ dilaporkan sebagai kegagalan, bukan diasumsikan sukses.
 *
 * PEMAKAIAN:
 * ```
 * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.RESET_BALANCE_PROBE
 * ```
 */
object VendorResetBalanceProbe {

    private const val TAG = "VendorReset"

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

    private fun runInner(context: Context, intent: Intent?) {
        val app = context.applicationContext
        val engine = MddNativeEngine.shared(app)
        if (!engine.activateLibrary()) {
            Log.e(TAG, "probe: engine native gagal aktif")
            return
        }

        // ⭐ (1) Payload venue ASLI (tanpa forge) — sama seperti top-up probe.
        val venue = VenuePayloadProvider.venueFile(app.filesDir)
        if (venue == null) {
            Log.e(TAG, "probe: file payload venue tidak ada")
            return
        }

        // ⭐ (2) SESI VENDOR DIBUKA DULU — tanpa ini JNI ticketing crash.
        val session = engine.openVendorSession(venue.hex)
        Log.i(TAG, "probe: sesi ok=${session.ok} error=${session.error}")
        if (!session.ok) {
            Log.w(TAG, "probe: sesi belum siap - JNI ticketing tidak dipanggil")
            return
        }

        try {
            val before = readCardInfo(engine)
            Log.i(
                TAG,
                "probe: SEBELUM -> saldo=${before?.balance ?: -1} " +
                    "expiry=${before?.expiryEpoch ?: -1L}",
            )

            val beforeBalance = before?.balance ?: -1
            if (beforeBalance <= 0) {
                Log.i(TAG, "probe: saldo sudah $beforeBalance - tidak perlu reset")
                return
            }

            // ⭐ (3) Cash-out: saldo → 0 (persona/expiry TIDAK disentuh).
            val ok = engine.resetCardBalance()
            Log.i(TAG, "probe: resetCardBalance -> ok=$ok")

            // ⭐ (4) Read-back verifikasi.
            val after = readCardInfo(engine)
            val afterBalance = after?.balance ?: -1
            Log.i(
                TAG,
                "probe: SESUDAH -> saldo=$afterBalance expiry=${after?.expiryEpoch ?: -1L}",
            )

            if (afterBalance == 0) {
                Log.i(TAG, "probe: SUKSES - saldo fisik sudah 0 (dari $beforeBalance)")
            } else {
                Log.w(
                    TAG,
                    "probe: GAGAL - saldo fisik $afterBalance (bukan 0), sebelumnya $beforeBalance",
                )
            }
        } finally {
            runCatching { engine.releaseCard() }
        }
    }

    /**
     * Baca info kartu via JNI vendor `mddTicketingCardInfoJNI`.
     * Pola identik dengan `VendorNativeTopUpProbe.readCardInfo` (proven).
     */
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
            balance = balance[0],
        )
    }

    private data class CardInfo(
        val expiryEpoch: Long,
        val balance: Int,
    )
}
