package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE AUTH KUNCI TURUNAN (10 Des 2026).
 *
 * ⭐ Untuk apa
 * -----------
 * `dc_write_hex(4)` ditolak `FFFF` padahal auth Key A `FF`×6 + read sukses
 * dan access bits (menurut decoder kita) mengizinkan tulis. Hipotesis:
 * **kartu persona personalisasi di level TRAILER** (Key A sektor = kunci
 * turunan venue), sehingga:
 * - auth dengan kunci turunan venue → **berhasil**, dan
 * - write dengan kunci turunan → **berhasil**.
 *
 * ⭐ Probe ini:
 * 1. auth sektor 1 & 3 dengan Key A `FF`×6 → verdict
 * 2. auth sektor 1 & 3 dengan **kunci turunan venue**
 *    (`VendorKeyDerivation.deriveSectorKey`) → verdict
 * 3. bila turunan berhasil ⇒ **write** blok 4 memakai kunci turunan,
 *    read-back, dan buka sesi native baru untuk verifikasi.
 *
 * ⭐ Semua output = verdict/fingerprint. Tidak ada nilai kunci yang dicetak.
 */
object DerivedKeyAuthProbe {

    private const val TAG = "DerivedKeyAuth"

    private const val PAYLOAD_VENUE = "vendor_dr.hex"
    private const val TEMPLATE_FILE = "master_card_key.bin"
    private const val KEY_BLOCK = 4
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
        val venueFile = File(app.filesDir, PAYLOAD_VENUE)
        if (!venueFile.exists()) {
            Log.e(TAG, "probe: payload venue tidak ada")
            return
        }
        val payload = venueFile.readText().trim()
        val seed = android.os.Build.SERIAL.orEmpty()
        val key24 = VendorPayloadForge.buildKey(seed)
        val plain = runCatching { VendorPayloadForge.decrypt(payload, key24) }.getOrElse {
            Log.e(TAG, "probe: dekripsi payload gagal")
            return
        }
        val fields = VendorPayloadForge.parseFields(plain)
        val mk = fields["MDD_MK"].orEmpty()
        val mc = fields["MDD_MC"].orEmpty()
        val wk = fields["MDD_WK"].orEmpty()
        if (mk.isBlank() || mc.isBlank() || wk.isBlank()) {
            Log.e(TAG, "probe: field MK/MC/WK tidak lengkap")
            return
        }

        val engine = MddNativeEngine.shared(app)
        if (!engine.activateLibrary()) {
            Log.e(TAG, "probe: engine native gagal aktif")
            return
        }
        val snapshot = engine.readCard(timeoutMs = 5000) ?: run {
            Log.w(TAG, "probe: tidak ada kartu di reader")
            return
        }
        val uid = snapshot.uid
        val uidHex = uid.joinToString("") { "%02X".format(it) }
        Log.i(TAG, "probe: uid=$uidHex")

        for (sector in intArrayOf(1, 3)) {
            val factoryAuth = authSector(KEY_A_FACTORY, sector)
            Log.i(TAG, "probe: sektor $sector auth Key A(FF×6) = $factoryAuth")
            val derived = runCatching {
                VendorKeyDerivation.deriveSectorKey(mk, mc, wk, uid, sector)
            }.getOrNull()
            if (derived == null) {
                Log.w(TAG, "probe: sektor $sector turunan gagal dihitung")
                continue
            }
            Log.i(TAG, "probe: sektor $sector kunci turunan fp=${VendorPayloadForge.fingerprint(derived)}")
            val derivedAuth = authSector(derived, sector)
            Log.i(TAG, "probe: sektor $sector auth kunci TURUNAN = $derivedAuth")
            if (derivedAuth && sector == 1) {
                writeWithDerived(app, engine, derived, uidHex)
            }
        }
        Log.i(TAG, "probe: selesai")
    }

    /** Tulis template kunci venue ke blok 4 memakai kunci turunan. */
    private fun writeWithDerived(
        app: Context,
        engine: MddNativeEngine,
        derived: ByteArray,
        uidHex: String,
    ) {
        val templateFile = File(app.filesDir, TEMPLATE_FILE)
        if (!templateFile.exists()) {
            Log.w(TAG, "write: template tidak ada")
            return
        }
        val template = templateFile.readBytes()
        val before = runCatching { engine.readBlock(KEY_BLOCK) }.getOrNull()
        val before16 = before?.copyOfRange(0, WORKING_KEY_LEN)
        Log.i(
            TAG,
            "write: BEFORE fp=${before16?.let { VendorPayloadForge.fingerprint(it) }} " +
                "nonZero=${before16?.count { (it.toInt() and 0xFF) != 0 }}",
        )
        val hex = template.joinToString("") { "%02X".format(it) }
        val status = runCatching { BasicOper.dc_write_hex(KEY_BLOCK, hex) }
            .getOrElse { "ERR ${it.message}" }
        Log.i(TAG, "write: dc_write_hex($KEY_BLOCK) status=${status.take(10)}")
        runCatching { BasicOper.dc_halt() }
        authSector(derived, 1)
        val after = runCatching { engine.readBlock(KEY_BLOCK) }.getOrNull()
        val after16 = after?.copyOfRange(0, WORKING_KEY_LEN)
        val ok = after16 != null && after16.contentEquals(template)
        Log.i(
            TAG,
            "write: READ-BACK ${if (ok) "COCOK" else "BEDA"} " +
                "fp=${after16?.let { VendorPayloadForge.fingerprint(it) }}",
        )
        if (ok) {
            // Sesi native BARU → activate + validate
            val payload = File(app.filesDir, PAYLOAD_VENUE).readText().trim()
            val session = engine.openVendorSession(payload)
            Log.i(
                TAG,
                "write: SESI NATIVE ok=${session.ok} keyValidated=${session.keyValidated} " +
                    "err=${session.error} cardKeyFp=${session.cardKey?.let { VendorPayloadForge.fingerprint(it) }}",
            )
            Log.i(
                TAG,
                "write: HASIL = ${if (session.ok && session.keyValidated) "✅ RESEP TERKONFIRMASI" else "❌ native menolak"}" +
                    " uid=$uidHex",
            )
        } else {
            Log.e(TAG, "write: GAGAL (tidak ada perubahan permanen — write ditolak kartu)")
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
