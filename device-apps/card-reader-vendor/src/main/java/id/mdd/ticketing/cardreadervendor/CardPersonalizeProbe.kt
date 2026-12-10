package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE PERSONALISASI KARTU (10 Des 2026).
 *
 * ⭐⭐⭐ LATAR BELAKANG (terbukti 10 Des 2026)
 * -------------------------------------------
 * - `mddTicketingActivate` **membaca kunci kartu dari blok 4**.
 * - Kartu venue `CB77F59F` ⇒ blok 4 = kunci venue (5 byte non-nol) ⇒
 *   native `Activate` OK ⇒ `keyValidated = true`.
 * - Kartu persona `2BD2FA9E` ⇒ blok 4/5/6 **nol** ⇒ native `0x5001`.
 * - Vendor: `ActivationMCardApp` → "INJECT KEY → Master Card" ⇒ menulis
 *   kunci venue ke kartu.
 *
 * ⇒ **Resep personalisasi** = tulis isi blok 4 kartu venue ke blok 4 kartu
 *   baru, lalu **buka sesi native BARU** (kunci berubah ⇒ sesi lama tak
 *   berlaku) ⇒ `Activate` + `ValidateKey` harus lulus.
 *
 * ⭐⭐⭐ MODE
 * ---------
 * - `PERSONALIZE_SAVE_TEMPLATE` — baca blok 4 kartu venue (kartu **venue**
 *   harus di reader), simpan ke storage privat app (mode 600). READ-ONLY
 *   terhadap kartu.
 * - `PERSONALIZE_APPLY` — terapkan template ke kartu yang sedang di reader:
 *   backup blok 4 → tulis → read-back → bandingkan → **restore bila gagal**
 *   → buka sesi native baru → laporkan `ok`/`keyValidated`.
 *   ⛔ **TIDAK** pernah memanggil server / mendaftarkan kartu.
 */
object CardPersonalizeProbe {

    private const val TAG = "CardPersonalize"

    /** Nama file template kunci venue di storage privat app. */
    private const val TEMPLATE_FILE = "master_card_key.bin"

    /** Panjang kunci kerja vendor (16 byte). */
    private const val WORKING_KEY_LEN = 16

    /** Blok area kunci yangDipersonalisasi. */
    private const val KEY_BLOCK = 4

    /** Sektor tempat blok 4 berada. */
    private const val KEY_SECTOR = 1

    /** Key A factory MIFARE (FF x 6). */
    private val KEY_A_FACTORY = ByteArray(6) { 0xFF.toByte() }

    private val running = AtomicBoolean(false)

    class ProbeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val mode = intent.getStringExtra("mode")
            Thread { run(context, mode) }.start()
        }
    }

    fun run(context: Context, mode: String?) {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "probe: sedang berjalan — abaikan pemicu tambahan")
            return
        }
        try {
            when (mode) {
                "save" -> saveTemplate(context.applicationContext)
                "apply" -> applyTemplate(context.applicationContext)
                else -> {
                    Log.e(TAG, "probe: mode tidak dikenal ($mode) — pakai 'save' atau 'apply'")
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "probe: gagal total: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            running.set(false)
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // MODE 1: SIMPAN TEMPLATE dari kartu venue (read-only terhadap kartu)
    // ─────────────────────────────────────────────────────────────────
    private fun saveTemplate(app: Context) {
        val engine = MddNativeEngine.shared(app)
        if (!engine.activateLibrary()) {
            Log.e(TAG, "save: engine native gagal aktif")
            return
        }
        val snapshot = engine.readCard(timeoutMs = 5000)
        if (snapshot == null) {
            Log.w(TAG, "save: tidak ada kartu di reader")
            return
        }
        val uidHex = snapshot.uid.joinToString("") { "%02X".format(it) }
        if (!authSector(KEY_A_FACTORY, KEY_SECTOR)) {
            Log.e(TAG, "save: auth sektor $KEY_SECTOR (Key A) gagal")
            return
        }
        val key = runCatching { engine.readBlock(KEY_BLOCK) }.getOrNull()
        if (key == null || key.size < WORKING_KEY_LEN) {
            Log.e(TAG, "save: blok $KEY_BLOCK tidak terbaca")
            return
        }
        val template = key.copyOfRange(0, WORKING_KEY_LEN)
        val nonZero = template.count { (it.toInt() and 0xFF) != 0 }
        if (nonZero == 0) {
            Log.w(TAG, "save: blok $KEY_BLOCK kartu ini KOSONG — tidak disimpan")
            return
        }
        val f = File(app.filesDir, TEMPLATE_FILE)
        f.writeBytes(template)
        runCatching { f.setReadable(false, false); f.setReadable(true, true) }
        runCatching { f.setWritable(false, false); f.setWritable(true, true) }
        Log.i(
            TAG,
            "save: template disimpan uid=$uidHex fp=${VendorPayloadForge.fingerprint(template)} " +
                "nonZero=$nonZero file=${f.absolutePath}",
        )
    }

    // ─────────────────────────────────────────────────────────────────
    // MODE 2: TERAPKAN template ke kartu di reader (WRITE + verifikasi)
    // ─────────────────────────────────────────────────────────────────
    private fun applyTemplate(app: Context) {
        val templateFile = File(app.filesDir, TEMPLATE_FILE)
        if (!templateFile.exists()) {
            Log.e(TAG, "apply: template tidak ada — jalankan mode 'save' dulu")
            return
        }
        val template = templateFile.readBytes()
        if (template.size != WORKING_KEY_LEN) {
            Log.e(TAG, "apply: template rusak (panjang=${template.size})")
            return
        }
        Log.i(TAG, "apply: template fp=${VendorPayloadForge.fingerprint(template)}")

        val engine = MddNativeEngine.shared(app)
        if (!engine.activateLibrary()) {
            Log.e(TAG, "apply: engine native gagal aktif")
            return
        }
        val snapshot = engine.readCard(timeoutMs = 5000)
        if (snapshot == null) {
            Log.w(TAG, "apply: tidak ada kartu di reader")
            return
        }
        val uidHex = snapshot.uid.joinToString("") { "%02X".format(it) }
        Log.i(TAG, "apply: target uid=$uidHex")

        if (!authSector(KEY_A_FACTORY, KEY_SECTOR)) {
            Log.e(TAG, "apply: auth sektor $KEY_SECTOR (Key A) gagal — write dibatalkan")
            return
        }

        // ── before-image (backup) ──────────────────────────────────────
        val before = runCatching { engine.readBlock(KEY_BLOCK) }.getOrNull()
        if (before == null || before.size < WORKING_KEY_LEN) {
            Log.e(TAG, "apply: blok $KEY_BLOCK tidak terbaca — write dibatalkan")
            return
        }
        val before16 = before.copyOfRange(0, WORKING_KEY_LEN)
        Log.i(
            TAG,
            "apply: BEFORE blok $KEY_BLOCK fp=${VendorPayloadForge.fingerprint(before16)} " +
                "nonZero=${before16.count { (it.toInt() and 0xFF) != 0 }}",
        )
        if (before16.contentEquals(template)) {
            Log.i(TAG, "apply: kartu sudah punya kunci venue — tidak perlu write")
            verifyNative(app, uidHex)
            return
        }

        // ── WRITE ───────────────────────────────────────────────────────
        val hex = template.joinToString("") { "%02X".format(it) }
        val writeRaw = runCatching { BasicOper.dc_write_hex(KEY_BLOCK, hex) }.getOrElse {
            Log.e(TAG, "apply: dc_write_hex error ${it.message}")
            return
        }
        Log.i(TAG, "apply: tulis blok $KEY_BLOCK status=${writeRaw.take(8)}")
        val writeOk = writeRaw.startsWith("0000")

        // ── read-back ───────────────────────────────────────────────────
        runCatching { BasicOper.dc_halt() }
        if (!authSector(KEY_A_FACTORY, KEY_SECTOR)) {
            Log.w(TAG, "apply: re-auth gagal setelah write")
        }
        val after = runCatching { engine.readBlock(KEY_BLOCK) }.getOrNull()
        val after16 = after?.copyOfRange(0, WORKING_KEY_LEN)
        val readBackOk = after16 != null && after16.contentEquals(template)
        Log.i(
            TAG,
            "apply: READ-BACK ${if (readBackOk) "COCOK" else "BEDA"} " +
                "fp=${after16?.let { VendorPayloadForge.fingerprint(it) }} " +
                "nonZero=${after16?.count { (it.toInt() and 0xFF) != 0 }}",
        )

        if (!writeOk || !readBackOk) {
            // ── RESTORE backup ───────────────────────────────────────────
            val restoreHex = before16.joinToString("") { "%02X".format(it) }
            val restoreRaw = runCatching { BasicOper.dc_write_hex(KEY_BLOCK, restoreHex) }
                .getOrElse { "ERR ${it.message}" }
            runCatching { BasicOper.dc_halt() }
            authSector(KEY_A_FACTORY, KEY_SECTOR)
            val restored = runCatching { engine.readBlock(KEY_BLOCK) }.getOrNull()
            val restoredOk = restored != null &&
                restored.copyOfRange(0, WORKING_KEY_LEN).contentEquals(before16)
            Log.i(
                TAG,
                "apply: RESTORE status=${restoreRaw.take(8)} verifikasi=" +
                    "${if (restoredOk) "COCOK" else "BEDA"}",
            )
            Log.e(TAG, "apply: HASIL = ❌ GAGAL (write tidak terverifikasi, backup dipulihkan)")
            return
        }

        Log.i(TAG, "apply: write + read-back SUKSES")
        verifyNative(app, uidHex)
    }

    /**
     * ⭐ Verifikasi apakah kunci yang baru ditulis **diterima native**.
     *
     * PENTING: sesi native **dibuka baru** — kunci kartu berubah ⇒ sesi
     * lama tidak berlaku.
     */
    private fun verifyNative(app: Context, uidHex: String) {
        val venueFile = File(app.filesDir, "vendor_dr.hex")
        if (!venueFile.exists()) {
            Log.e(TAG, "verify: payload venue tidak ada")
            return
        }
        val payload = venueFile.readText().trim()
        val engine = MddNativeEngine.shared(app)

        // ⭐ Sesi native BARU (kunci kartu sudah berubah).
        val session = engine.openVendorSession(payload)
        val cardKey = session.cardKey
        Log.i(
            TAG,
            "verify: sesi native ok=${session.ok} keyValidated=${session.keyValidated} " +
                "err=${session.error} cardKeyFp=${cardKey?.let { VendorPayloadForge.fingerprint(it) }}",
        )
        if (cardKey != null && cardKey.size == WORKING_KEY_LEN) {
            val hex = cardKey.joinToString("") { "%02X".format(it) }
            val valid = engine.validateKey(hex)
            Log.i(TAG, "verify: validateKey = $valid")
        }
        val ok = session.ok && session.keyValidated
        Log.i(
            TAG,
            "verify: HASIL = ${if (ok) "✅ RESEP TERKONFIRMASI (native menerima kunci)" else "❌ native menolak"}" +
                " uid=$uidHex",
        )
        Log.i(TAG, "verify: (probe ini TIDAK mendaftarkan kartu ke server)")
    }

    /**
     * Autentikasi satu sektor via DECARD (Key A), pola sama dengan
     * `VendorCardFullDumpProbe`.
     */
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
