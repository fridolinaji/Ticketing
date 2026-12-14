package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.medicom.organicdrv.utilsLib
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE RE-PERSO KARTU (WRITE) — Sesi C Tahap 6B, 9 Des 2026
 *
 * ⭐ TUJUAN
 * ---------
 * Menulis **expiry persona yang valid** ke kartu venue, supaya top-up tidak
 * ditolak native dengan `0x100f` (4111 `ERROR_CARD_EXPIRED`).
 *
 * Alur **persis vendor** (`MifareTicketingV2.postPersoCardPOSTask`):
 *
 * ```
 * cSessionId = epoch detik SEKARANG
 * findCard → getCardType → getCardInfoNative → getRegDB
 * → hostCardExpirity  (dari host / dihitung di sini)
 * → mddTicketingSetPerso(name, regDb, cSessionId, hostCardExpirity,
 *                        version, deposit, minBalance, iArr)
 * → mddTicketingSetCardType(3)
 * → getCardInfoNative  (VERIFIKASI: expiry baru harus terbaca)
 * ```
 *
 * ⭐⭐⭐ MENGAPA NILAI EXPIRY DIBAWAHKAN (BUKAN DIHITUNG DI SERVER)
 * --------------------------------------------------------------
 * Vendor: `hostCardExpirity = cSessionId + Integer.parseInt(split[2])` di
 * mana `split[2] = card_expirity_epoch` dari host. Host MDD asli membalas
 * **epoch absolut** (`now + 364 hari`) ⇒ penjumlahan itu **overflow int32**.
 * Karena itu probe ini **menghitung sendiri** `hostCardExpirity` dan
 * **membaca balik** hasilnya (`mddTicketingCardInfoJNI`) — jadi formulanya
 * terbukti empiris, bukan asumsi.
 *
 * Default: `hostCardExpirity = cSessionId + 31536000` (now + 365 hari).
 * Bisa dioverride lewat intent extra `expiry` (epoch absolut) atau
 * `delta` (detik relatif).
 *
 * ⭐⭐⭐ ATURAN MUTLAK
 * -------------------
 * - **WRITE ke kartu fisik** — hanya dijalankan atas izin eksplisit.
 * - Satu stack native per proses (engine app).
 * - `activateDebug` hanya sekali per sesi.
 * - Setelah SetPerso, kartu **wajib** dibaca ulang untuk verifikasi.
 * - Tidak menyentuh server (delta ditentukan lokal).
 *
 * PEMAKAIAN:
 * ```
 * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.POST_PERSONO_PROBE
 * # opsional: --es delta 31536000   (atau --ei expiry <epoch>)
 * ```
 */
object VendorPostPersoProbe {

    private const val TAG = "VendorPostPerso"

    /** Payload venue (hex terenkripsi) di storage privat app. */
    private const val PAYLOAD_VENUE = "vendor_dr.hex"

    /** Default masa berlaku kartu: 365 hari. */
    private const val DEFAULT_DELTA_SEC = 31_536_000L

    /** Anti-probe-ganda. */
    private val running = AtomicBoolean(false)

    /** Broadcast receiver pemicu on-demand dari ADB. */
    class ProbeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Thread { run(context, intent) }.start()
        }
    }

    fun run(context: Context, intent: Intent? = null) {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "probe: sedang berjalan — abaikan pemicu tambahan")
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
        // ── 1) Payload venue ───────────────────────────────────────────
        val venueFile = File(app.filesDir, PAYLOAD_VENUE)
        if (!venueFile.exists()) {
            Log.e(TAG, "probe: payload venue tidak ada: ${venueFile.absolutePath}")
            return
        }
        val venuePayload = venueFile.readText().trim()
        Log.i(TAG, "probe: payload venue terbaca, panjang hex=${venuePayload.length}")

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
        Log.i(TAG, "probe: kartu terdeteksi tipe=${snapshot.cardType}")

        // ── 4) Payload + sesi vendor ───────────────────────────────────
        val seed = runCatching { android.os.Build.SERIAL.orEmpty() }.getOrDefault("")
        // ⭐ Overrides untuk eksperimen (intent extra):
        //   "mk"   = hex 32 → ganti MDD_MK di payload (mis. FF×6 = factory key)
        //   "mode" = "delta" (default, kontrak vendor) | "abs" (epoch absolut)
        //   "delta"= detik masa berlaku (default 31536000 = 365 hari)
        val masterKeyHex = intent?.getStringExtra("mk")?.trim()?.takeIf { it.isNotEmpty() }
        val mode = intent?.getStringExtra("mode")?.trim()?.lowercase() ?: "delta"
        val delta = intent?.getLongExtra("delta", DEFAULT_DELTA_SEC) ?: DEFAULT_DELTA_SEC
        if (masterKeyHex != null) {
            Log.i(TAG, "probe: master key override aktif (len=${masterKeyHex.length})")
        }
        Log.i(TAG, "probe: mode=$mode delta=$delta")
        val resolvedPayload = VendorPayloadResolver.resolve(app.filesDir, seed, engine, masterKeyHex)
        if (resolvedPayload == null) {
            Log.e(TAG, "probe: payload venue tidak tersedia")
            return
        }
        val session = engine.openVendorSession(resolvedPayload)
        Log.i(TAG, "probe: sesi ok=${session.ok} error=${session.error}")
        if (!session.ok) {
            Log.w(TAG, "probe: sesi vendor gagal — persona tidak dilanjutkan")
            return
        }

        // ── 5) Baca info kartu SEBELUM persona ────────────────────────
        val before = readCardInfo(engine)
        if (before == null) {
            Log.e(TAG, "probe: gagal baca info kartu")
            return
        }
        Log.i(TAG, "probe: SEBELUM persona: expiry=${before.expiryText} tipe=${before.cardType} saldo=${before.balance} name=${before.name}")
        Log.i(TAG, "probe: SEBELUM persona: regDb=${before.regDb}")

        // ── 6) Hitung nilai persona ────────────────────────────────────
        val cSessionId = (System.currentTimeMillis() / 1000L).toInt()
        val absoluteOverride = intent?.getLongExtra("expiry", 0L) ?: 0L
        // Kontrak vendor (`MifareTicketing.postPersoCard`):
        //   mddTicketingSetPerso(name, regDb, cSessionId, cardExpDelta, ...)
        //   log vendor: "cardExp(" + (cSessionId + cardExpDelta) + ')'
        //
        // ⭐⭐⭐ PARAM KE-4 `mddTicketingSetPerso` = **expiry ABSOLUT** (epoch detik),
        //   BUKAN delta relatif. Bukti lapangan 14 Des 2026 (kartu 54082C39):
        //   kirim delta 31536000 → native menulis 31536000 ke kartu
        //   → expiry terbaca "1971-01-01 07:00:00" (= 31536000 epoch) ❌
        //   kirim absolut (cSessionId + delta) → expiry = cSessionId + 31536000 ✅
        //   Kontrak vendor `MifareTicketingV2.postPersoCardPOSTask`:
        //   `mddTicketingSetPerso(name, regDb, cSessionId, this.hostCardExpirity, ...)`
        //   di mana `hostCardExpirity` = `cSessionId + delta` (absolut, dari host).
        //
        // ⚠️ Variabel dipertahankan namanya `cardExpDelta` demi kompatibilitas
        //    signature, tetapi **nilinya sudah absolut** (epoch detik).
        val cardExpDelta = when {
            absoluteOverride > 0L -> absoluteOverride.toInt()
            else -> (cSessionId.toLong() + delta).toInt()   // ⭐ absolut (cSessionId + delta)
        }
        // ⭐ `cardExpDelta` sudah absolut ⇒ expected = nilai itu sendiri
        //   (sebelumnya dijumlahkan lagi dengan cSessionId ⇒ log "diharapkan" salah).
        val expectedCardExp = (cardExpDelta.toLong() and 0xFFFFFFFFL)
        Log.i(TAG, "probe: cSessionId=$cSessionId cardExpDelta=$cardExpDelta → cardExp=$expectedCardExp (${iso(expectedCardExp)})")

        // ── regDB (issued) ─────────────────────────────────────────────
        // ⭐ PENTING: kartu yang expired harus di-"issued" ulang.
        // Bukti vendor: cardExpirity = regDb(issued) + 31.536.000 dtk (365 hari).
        // Kalau regDB lama dipertahankan, expiry hasil re-persona tetap =
        // issued_lama + 365 hari → masih expired. Jadi issued baru = cSessionId.
        //
        // Dua kemungkinan formula native:
        //   H1: expiry = param hostCardExpirity (absolut)   → now + 365 hari ✅
        //   H2: expiry = regDb(issued) + 365 hari            → now + 365 hari ✅
        // Dengan regDb baru + hostCardExpirity konsisten, KEDUA-duanya sama.
        val regDb = cSessionId.toString() + "000000"
        Log.i(TAG, "probe: regDb kartu lama=${before.regDb} → issued baru=$regDb")
        val regDbBytes = runCatching {
            utilsLib.HexStringToByteArray(regDb)
        }.getOrNull()
        if (regDbBytes == null) {
            Log.e(TAG, "probe: regDb tidak bisa jadi hex byte: $regDb")
            return
        }

        val cardName = before.name.ifBlank { "TKL-GUEST" }
        val version = 0
        val deposit = before.deposit
        val minBalance = before.minBalance

        // ── 7) TULIS persona (WRITE ke kartu) ─────────────────────────
        val setOk = engine.withMddLib { mdd ->
            val out = IntArray(1)
            val ok = runCatching {
                mdd.mddTicketingSetPerso(
                    cardName,
                    regDbBytes,
                    cSessionId,
                    cardExpDelta,
                    version,
                    deposit,
                    minBalance,
                    out,
                )
            }.getOrDefault(false)
            SetResult(ok, out[0])
        }
        if (setOk == null) {
            Log.e(TAG, "probe: mddMoneyLib tidak aktif")
            return
        }
        if (!setOk.ok) {
            Log.e(TAG, "probe: ⛔ mddTicketingSetPerso GAGAL err=0x%04x".format(setOk.errorCode))
            engine.releaseCard()
            return
        }
        Log.i(TAG, "probe: ⭐ mddTicketingSetPerso OK")

        // ── 8) Set card type (vendor: 3) ──────────────────────────────
        val typeOk = engine.withMddLib { mdd ->
            val out = IntArray(1)
            val ok = runCatching { mdd.mddTicketingSetCardType(3, out) }.getOrDefault(false)
            SetResult(ok, out[0])
        }
        Log.i(TAG, "probe: mddTicketingSetCardType(3) ok=${typeOk?.ok} err=0x%04x".format(typeOk?.errorCode ?: -1))

        // ── 9) VERIFIKASI: baca ulang info kartu ──────────────────────
        val after = readCardInfo(engine)
        if (after == null) {
            Log.e(TAG, "probe: gagal baca info kartu setelah persona")
            engine.releaseCard()
            return
        }
        Log.i(TAG, "probe: SESUDAH persona: expiry=${after.expiryText} tipe=${after.cardType} saldo=${after.balance}")
        Log.i(TAG, "probe: SESUDAH persona: regDb=${after.regDb}")

        val expected = expectedCardExp
        val actual = after.expiryEpoch
        Log.i(
            TAG,
            "probe: ⭐ verifikasi expiry: diharapkan=$expected aktual=$actual → " +
                if (actual == expected) "SAMA ✅" else "BEDA ❌",
        )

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

        val regDbOut = arrayOfNulls<String>(1)
        val regDbInts = IntArray(1)
        runCatching { mdd.mddTicketingGetRegDbJNI(regDbOut, regDbInts) }

        val cardTypeOut = IntArray(1)
        val cardTypeInts = IntArray(1)
        runCatching { mdd.mddTicketingGetCardType(cardTypeOut, cardTypeInts) }

        val expiryEpoch = cardExpiry[0].toLong() and 0xFFFFFFFFL
        CardInfo(
            cardNumber = strArr[0].orEmpty(),
            name = strArr2[0].orEmpty(),
            expiryEpoch = expiryEpoch,
            expiryText = iso(expiryEpoch),
            balance = balance[0],
            deposit = deposit[0],
            minBalance = minBalance[0],
            regDb = regDbOut[0].orEmpty(),
            cardType = cardTypeOut.getOrNull(0) ?: -1,
        )
    }

    /** Epoch detik → teks `yyyy-MM-dd HH:mm:ss` WIB. */
    private fun iso(epochSec: Long): String {
        if (epochSec <= 0L) return "tidak valid"
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("Asia/Jakarta")
        return fmt.format(java.util.Date(epochSec * 1000L))
    }

    /** Hasil pemanggilan native yang mengembalikan out-array. */
    private data class SetResult(val ok: Boolean, val errorCode: Int)

    /** Hasil baca info kartu. */
    private data class CardInfo(
        val cardNumber: String,
        val name: String,
        val expiryEpoch: Long,
        val expiryText: String,
        val balance: Int,
        val deposit: Int,
        val minBalance: Int,
        val regDb: String,
        val cardType: Int,
    )
}
