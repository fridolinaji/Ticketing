package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE PERSONALISASI TRAILER — "INJECT KEY" (10 Des 2026).
 *
 * ⭐⭐⭐ HIPOTESIS (berdasarkan bukti)
 * ---------------------------------
 * 1. Kartu persona `2BD2FA9E` = kartu **blank/stock**:
 *    - auth sektor 1 dengan Key A `FF`×6 → **true** (factory)
 *    - auth dengan kunci **turunan venue** → **false** (belum personalisasi)
 * 2. Kartu venue `CB77F59F` (yang berhasil top-up native) **sudah
 *    personalisasi** ⇒ native auth-nya pakai kunci turunan venue.
 * 3. Native lib **berhasil menulis** (SetPerso → blok 1 + blok 6) ⇒ jalur
 *    tulis ADA, tapi hanya dengan kunci yang benar (kunci turunan).
 * 4. `dc_write_hex` dengan `FF`×6 → `FFFF` ⇒ kartu menolak tulis dengan
 *    factory key.
 *
 * ⇒ **Personalisasi kartu stock = tulis kunci turunan venue ke TRAILER
 *   sektor (Key A)**, lalu kunci turunan itu bisa dipakai untuk menulis
 *   **blok 4 = kunci kartu (master card key)** yang dibaca native.
 *   Ini persis "INJECT KEY → Master Card" versi vendor.
 *
 * ⭐ URUTAN PROBE
 * ---------------
 * 1. Backup trailer sektor 1 (blok 7) → 16 byte.
 * 2. **Uji tulis no-op** ke blok 5 (isi tetap 0x00) → jalur tulis hidup?
 * 3. **Uji tulis no-op** ke trailer blok 7 (isi sama persis) → trailer
 *    boleh ditulis?
 * 4. Bila (3) hidup ⇒ tulis trailer dengan Key A = kunci turunan sektor 1
 *    (byte 0..5), sisanya dipertahankan.
 * 5. Auth sektor 1 dengan kunci turunan → harus **true**.
 * 6. Tulis blok 4 = template kunci venue → read-back → bandingkan.
 * 7. Sesi native BARU → `Activate` + `ValidateKey` → verdict.
 * 8. Bila ada langkah gagal ⇒ **restore trailer backup** (log工序).
 *
 * ⭐ Backup selalu ditulis ke log sebagai fingerprint (bukan nilai).
 */
object TrailerPersonalizeProbe {

    private const val TAG = "TrailerPersona"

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
        val venueFile = File(app.filesDir, PAYLOAD_VENUE)
        val templateFile = File(app.filesDir, TEMPLATE_FILE)
        if (!venueFile.exists() || !templateFile.exists()) {
            Log.e(TAG, "probe: payload venue atau template tidak ada")
            return
        }
        val payload = venueFile.readText().trim()
        val template = templateFile.readBytes()

        val seed = android.os.Build.SERIAL.orEmpty()
        val plain = runCatching {
            VendorPayloadForge.decrypt(payload, VendorPayloadForge.buildKey(seed))
        }.getOrElse {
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

        val sector = 1
        val trailerBlock = 7

        // ── 1) Auth factory + backup trailer ──────────────────────────
        if (!authSector(KEY_A_FACTORY, sector)) {
            Log.e(
                TAG,
                "probe: auth Key A(FF×6) sektor $sector gagal — " +
                    "kemungkinan counter error habis → cabut & pasang ulang kartu",
            )
            return
        }
        val trailer = runCatching { engine.readBlock(trailerBlock) }.getOrNull()
        if (trailer == null || trailer.size < 16) {
            Log.e(TAG, "probe: trailer blok $trailerBlock tidak terbaca")
            return
        }
        val backup = trailer.copyOfRange(0, 16)
        Log.i(
            TAG,
            "probe: BACKUP trailer fp=${VendorPayloadForge.fingerprint(backup)} " +
                "access=${MifareAccessBits.accessBitsHex(backup)}",
        )

        // ── 2) Uji tulis no-op blok 5 ─────────────────────────────────
        val blk5 = runCatching { engine.readBlock(TEST_BLOCK) }.getOrNull()
            ?.copyOfRange(0, 16) ?: ByteArray(16)
        val noOp5 = runCatching {
            BasicOper.dc_write_hex(TEST_BLOCK, blk5.joinToString("") { "%02X".format(it) })
        }.getOrElse { "ERR ${it.message}" }
        Log.i(TAG, "probe: UJI TULIS no-op blok $TEST_BLOCK status=${noOp5.take(10)}")
        runCatching { BasicOper.dc_halt() }
        if (!authSector(KEY_A_FACTORY, sector)) {
            Log.e(TAG, "probe: re-auth gagal setelah uji tulis — STOP")
            return
        }

        // ── 3) Uji tulis no-op trailer ────────────────────────────────
        val noOpTrailer = runCatching {
            BasicOper.dc_write_hex(
                trailerBlock,
                backup.joinToString("") { "%02X".format(it) },
            )
        }.getOrElse { "ERR ${it.message}" }
        Log.i(
            TAG,
            "probe: UJI TULIS no-op trailer blok $trailerBlock status=${noOpTrailer.take(10)}",
        )
        runCatching { BasicOper.dc_halt() }
        if (!authSector(KEY_A_FACTORY, sector)) {
            Log.e(TAG, "probe: re-auth gagal setelah uji tulis trailer — STOP")
            return
        }
        val trailerAfterNoOp = runCatching { engine.readBlock(trailerBlock) }.getOrNull()
            ?.copyOfRange(0, 16)
        val trailerOk = trailerAfterNoOp != null && trailerAfterNoOp.contentEquals(backup)
        Log.i(
            TAG,
            "probe: trailer setelah no-op = ${if (trailerOk) "SAMA (tulis trailer DIPERBOLEHKAN)" else "BEDA (tulis trailer DITOLAK)"}",
        )
        if (!trailerOk) {
            Log.e(TAG, "probe: JALUR TULIS TRAILER TIDAK TERSEDIA → STOP")
            return
        }

        // ── 4) Tulis trailer dengan Key A turunan venue ───────────────
        val derived = runCatching {
            VendorKeyDerivation.deriveSectorKey(mk, mc, wk, uid, sector)
        }.getOrNull()
        if (derived == null || derived.size < 6) {
            Log.e(TAG, "probe: kunci turunan gagal dihitung")
            return
        }
        val newTrailer = backup.copyOf()
        for (i in 0 until 6) newTrailer[i] = derived[i]
        val writeStatus = runCatching {
            BasicOper.dc_write_hex(
                trailerBlock,
                newTrailer.joinToString("") { "%02X".format(it) },
            )
        }.getOrElse { "ERR ${it.message}" }
        Log.i(TAG, "probe: tulis trailer (Key A turunan) status=${writeStatus.take(10)}")
        runCatching { BasicOper.dc_halt() }

        // ── 5) Auth dengan kunci turunan ──────────────────────────────
        val derivedAuth = authSector(derived, sector)
        Log.i(TAG, "probe: auth sektor $sector dgn kunci TURUNAN = $derivedAuth")
        if (!derivedAuth) {
            // restore
            restoreTrailer(engine, trailerBlock, backup, derived, sector)
            Log.e(TAG, "probe: gagal auth turunan → trailer dipulihkan")
            return
        }

        // ── 6) Tulis blok 4 = kunci venue ─────────────────────────────
        val hex = template.joinToString("") { "%02X".format(it) }
        val keyWrite = runCatching { BasicOper.dc_write_hex(KEY_BLOCK, hex) }
            .getOrElse { "ERR ${it.message}" }
        Log.i(TAG, "probe: tulis blok $KEY_BLOCK status=${keyWrite.take(10)}")
        runCatching { BasicOper.dc_halt() }
        authSector(derived, sector)
        val after = runCatching { engine.readBlock(KEY_BLOCK) }.getOrNull()
            ?.copyOfRange(0, WORKING_KEY_LEN)
        val keyOk = after != null && after.contentEquals(template)
        Log.i(
            TAG,
            "probe: blok $KEY_BLOCK read-back = ${if (keyOk) "COCOK" else "BEDA"} " +
                "fp=${after?.let { VendorPayloadForge.fingerprint(it) }}",
        )
        if (!keyOk) {
            restoreTrailer(engine, trailerBlock, backup, derived, sector)
            Log.e(TAG, "probe: tulis kunci venue gagal → trailer dipulihkan")
            return
        }

        // ── 7) Sesi native BARU ───────────────────────────────────────
        val session = engine.openVendorSession(payload)
        Log.i(
            TAG,
            "probe: SESI NATIVE ok=${session.ok} keyValidated=${session.keyValidated} " +
                "err=${session.error} cardKeyFp=${session.cardKey?.let { VendorPayloadForge.fingerprint(it) }}",
        )
        val ok = session.ok && session.keyValidated
        Log.i(
            TAG,
            "probe: HASIL = ${if (ok) "✅ RESEP TERKONFIRMASI (kartu stock bisa dipersonalisasi)" else "❌ native menolak"}",
        )
    }

    private fun restoreTrailer(
        engine: MddNativeEngine,
        trailerBlock: Int,
        backup: ByteArray,
        derived: ByteArray,
        sector: Int,
    ) {
        runCatching { BasicOper.dc_halt() }
        if (!authSector(derived, sector)) authSector(KEY_A_FACTORY, sector)
        val status = runCatching {
            BasicOper.dc_write_hex(
                trailerBlock,
                backup.joinToString("") { "%02X".format(it) },
            )
        }.getOrElse { "ERR ${it.message}" }
        Log.i(TAG, "probe: RESTORE trailer status=${status.take(10)}")
        runCatching { BasicOper.dc_halt() }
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
