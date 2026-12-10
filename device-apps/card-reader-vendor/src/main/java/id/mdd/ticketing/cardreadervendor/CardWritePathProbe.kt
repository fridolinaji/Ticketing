package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE JALUR TULIS KARTU (10 Des 2026).
 *
 * ⭐ Untuk apa
 * -----------
 * `dc_write_hex(4)` → `FFFF` padahal auth Key A `FF`×6 + read sukses.
 * Access bits (decoder MDD kita) bilang write dengan Key A diizinkan.
 * ⇒ Dua kemungkinan:
 *   (a) jalur tulis **memang rusak** untuk kartu ini, atau
 *   (b) **Key A yang benar bukan `FF`×6** (MDD menaruh kunci di byte 0..5
 *       trailer yang nilainya `00`×6 pada kartu venue) ⇒ auth FF×6其实
 *       "Lolos" karena reader MDD, tapi write ditolak kartu.
 *
 * ⭐ Probe ini menguji keduanya:
 * 1. Ambil trailer sektor 1 (blok 7) → kandidat Key A = byte 0..5 trailer.
 * 2. Auth sektor 1 dengan kandidat itu → verdict.
 * 3. Auth sektor 1 dengan `FF`×6 → verdict.
 * 4. **Uji tulis no-op** ke blok 5 (isi 0x00, sama seperti isinya sekarang)
 *    ⇒ replied: jalur tulis hidup / mati (tidak mengubah kartu).
 * 5. Bila (4) hidup ⇒ tulis template ke blok 4 → read-back → sesi native.
 *
 * ⭐ Tidak ada nilai kunci/konten yang dicetak — hanya verdict + fingerprint.
 */
object CardWritePathProbe {

    private const val TAG = "CardWritePath"

    private const val PAYLOAD_VENUE = "vendor_dr.hex"
    private const val TEMPLATE_FILE = "master_card_key.bin"
    private const val KEY_BLOCK = 4
    private const val TEST_BLOCK = 5
    private const val WORKING_KEY_LEN = 16

    private val KEY_A_FACTORY = ByteArray(6) { 0xFF.toByte() }

    private val running = AtomicBoolean(false)

    class ProbeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Thread { run(context) }.start()
        }
    }

    fun run(context: Context) {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "probe: sedang berjalan")
            return
        }
        try {
            runInner(context.applicationContext)
        } catch (t: Throwable) {
            Log.e(TAG, "probe: gagal: ${t.javaClass.simpleName}: ${t.message}")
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
        val snapshot = engine.readCard(timeoutMs = 5000) ?: run {
            Log.w(TAG, "probe: tidak ada kartu di reader")
            return
        }
        val uidHex = snapshot.uid.joinToString("") { "%02X".format(it) }
        Log.i(TAG, "probe: uid=$uidHex")

        // ── 1) Trailer sektor 1 → kandidat kunci ───────────────────────
        if (!authSector(KEY_A_FACTORY, 1)) {
            Log.e(TAG, "probe: auth Key A(FF×6) sektor 1 gagal — STOP")
            return
        }
        val trailer = runCatching { engine.readBlock(7) }.getOrNull()
        if (trailer == null || trailer.size < 16) {
            Log.e(TAG, "probe: trailer sektor 1 (blok 7) tidak terbaca — STOP")
            return
        }
        val trailerKeyA = trailer.copyOfRange(0, 6)
        Log.i(
            TAG,
            "probe: trailer S1 KeyA(byte0..5) fp=${VendorPayloadForge.fingerprint(trailerKeyA)} " +
                "nonZero=${trailerKeyA.count { (it.toInt() and 0xFF) != 0 }} " +
                "access=${MifareAccessBits.accessBitsHex(trailer)}",
        )

        // ── 2) Auth dengan kandidat trailer ────────────────────────────
        val candAuth = authSector(trailerKeyA, 1)
        Log.i(TAG, "probe: auth sektor 1 dgn Key A trailer = $candAuth")

        // ── 3) Kembalikan ke Key A factory (pasti bisa) ────────────────
        if (!authSector(KEY_A_FACTORY, 1)) {
            Log.e(TAG, "probe: auth ulang Key A(FF×6) gagal — STOP")
            return
        }

        // ── 4) Uji tulis no-op ke blok 5 (isi tetap 0x00) ─────────────
        val testContent = runCatching { engine.readBlock(TEST_BLOCK) }.getOrNull()
            ?.copyOfRange(0, 16) ?: ByteArray(16)
        val noOpHex = testContent.joinToString("") { "%02X".format(it) }
        val noOpStatus = runCatching { BasicOper.dc_write_hex(TEST_BLOCK, noOpHex) }
            .getOrElse { "ERR ${it.message}" }
        Log.i(
            TAG,
            "probe: UJI TULIS no-op blok $TEST_BLOCK status=${noOpStatus.take(10)} " +
                "→ ${if (noOpStatus.startsWith("0000")) "JALUR TULIS HIDUP" else "JALUR TULIS MATI"}",
        )

        // ── 5) Tulis template ke blok 4 (kalau template ada) ───────────
        val templateFile = File(app.filesDir, TEMPLATE_FILE)
        if (!templateFile.exists()) {
            Log.w(TAG, "probe: template tidak ada — probe selesai")
            return
        }
        val template = templateFile.readBytes()
        val before = runCatching { engine.readBlock(KEY_BLOCK) }.getOrNull()
            ?.copyOfRange(0, WORKING_KEY_LEN)
        Log.i(
            TAG,
            "probe: BEFORE blok $KEY_BLOCK fp=${before?.let { VendorPayloadForge.fingerprint(it) }} " +
                "nonZero=${before?.count { (it.toInt() and 0xFF) != 0 }}",
        )
        val hex = template.joinToString("") { "%02X".format(it) }
        val status = runCatching { BasicOper.dc_write_hex(KEY_BLOCK, hex) }
            .getOrElse { "ERR ${it.message}" }
        Log.i(TAG, "probe: tulis blok $KEY_BLOCK status=${status.take(10)}")
        runCatching { BasicOper.dc_halt() }
        authSector(KEY_A_FACTORY, 1)
        val after = runCatching { engine.readBlock(KEY_BLOCK) }.getOrNull()
            ?.copyOfRange(0, WORKING_KEY_LEN)
        val ok = after != null && after.contentEquals(template)
        Log.i(
            TAG,
            "probe: READ-BACK ${if (ok) "COCOK" else "BEDA"} " +
                "fp=${after?.let { VendorPayloadForge.fingerprint(it) }}",
        )
        if (ok) {
            val payload = File(app.filesDir, PAYLOAD_VENUE).readText().trim()
            val session = engine.openVendorSession(payload)
            Log.i(
                TAG,
                "probe: SESI NATIVE ok=${session.ok} keyValidated=${session.keyValidated} " +
                    "err=${session.error}",
            )
            Log.i(
                TAG,
                "probe: HASIL = ${if (session.ok && session.keyValidated) "✅ RESEP TERKONFIRMASI" else "❌ native menolak"}",
            )
        }
    }

    private fun authSector(key: ByteArray, sector: Int): Boolean {
        val keyType = DecardSectorAuth.KEY_TYPE_A
        val keyIndex = DecardSectorAuth.keyIndexForSector(sector)
        val hex = key.joinToString("") { "%02X".format(it) }
        val loaded = runCatching { BasicOper.dc_load_key_hex(keyType, keyIndex, hex) }
            .getOrElse { return false }
        if (!loaded.startsWith("0000")) {
            runCatching { BasicOper.dc_halt() }
            return false
        }
        val authed = runCatching {
            BasicOper.dc_authentication(keyType, keyIndex).startsWith("0000")
        }.getOrElse { false }
        if (!authed) runCatching { BasicOper.dc_halt() }
        return authed
    }
}
