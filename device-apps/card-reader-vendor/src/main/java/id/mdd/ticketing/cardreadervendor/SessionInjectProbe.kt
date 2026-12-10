package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE INJEKSI MASTER KEY DALAM SESI (10 Des 2026).
 *
 * ⭐⭐⭐ TEMUAN YANG MEMBUKA JALAN
 * -------------------------------
 * `mddTicketingSetKey(MK, MC, WK)` + `mddTicketingLoadKey()` ⇒ **sesi native
 * BERHASIL pada kartu stock** (`ok=true`; sebelumnya `0x5001`).
 *
 * ⇒ Hipotesis: `SetKey` = pasang master key venue, dan kalau dipanggil
 * **setelah kartu terpilih & ter-autentikasi**, ia juga **menulis master card
 * key ke blok 4** (= yang dibaca native saat `Activate`).
 *
 * ⭐ LANGKAH
 * ---------
 * 1. `SetKey` + `LoadKey` → buka sesi native → log `ok`/`keyValidated`.
 * 2. `SetKey` + `LoadKey` **lagi** (kartu sudah terpilih) → baca blok 4.
 * 3. Sesi native BARU → `Activate` + `ValidateKey` → log.
 * 4. Jalankan **port aktivasi produksi** (`MddNativeActivationPort`) ⇒
 *    `SetPerso` + `SetCardType(3)` → baca balik blok 1 (nama persona) &
 *    blok 6 (regDb) → log.
 * 5. Sesi native BARU → `ValidateKey` → verdict akhir.
 *
 * ⭐ Probe ini memakai jalur produksi; TIDAK mendaftarkan kartu ke server.
 */
object SessionInjectProbe {

    private const val TAG = "SessionInject"

    private const val PAYLOAD_VENUE = "vendor_dr.hex"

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
        val uidHex = snapshot.uid.joinToString("") { "%02X".format(it) }
        Log.i(TAG, "probe: uid=$uidHex")

        // ── 1) Injeksi master key + sesi native ────────────────────────
        Log.i(TAG, "probe: setVendorMasterKey=${engine.setVendorMasterKey(mk, mc, wk)}")
        Log.i(TAG, "probe: loadVendorKey=${engine.loadVendorKey()}")
        val s1 = engine.openVendorSession(payload)
        Log.i(
            TAG,
            "probe: SESI 1 ok=${s1.ok} keyValidated=${s1.keyValidated} err=${s1.error} " +
                "cardKeyFp=${s1.cardKey?.let { VendorPayloadForge.fingerprint(it) }}",
        )

        // ── 2) Injeksi lagi (kartu sudah terpilih) + baca blok 4 ───────
        Log.i(TAG, "probe: setVendorMasterKey(2)=${engine.setVendorMasterKey(mk, mc, wk)}")
        Log.i(TAG, "probe: loadVendorKey(2)=${engine.loadVendorKey()}")
        val blk4 = runCatching { engine.readBlock(4) }.getOrNull()
        Log.i(
            TAG,
            "probe: blok 4 fp=${blk4?.let { VendorPayloadForge.fingerprint(it) }} " +
                "nonZero=${blk4?.count { (it.toInt() and 0xFF) != 0 }}",
        )

        // ── 3) Sesi native BARU → validasi kunci ──────────────────────
        val s2 = engine.openVendorSession(payload)
        Log.i(
            TAG,
            "probe: SESI 2 ok=${s2.ok} keyValidated=${s2.keyValidated} err=${s2.error}",
        )

        // ── 4) Aktivasi produksi (SetPerso + SetCardType) ─────────────
        val port = MddNativeActivationPort(
            context = app,
            engine = engine,
            payloadProvider = { payload },
            cardNameProvider = { "TKL-CARD" },
        )
        val activated = runCatching { port.activateNative("") }.getOrElse {
            Log.e(TAG, "probe: aktivasi exception ${it.message}")
            false
        }
        Log.i(TAG, "probe: AKTIVASI PRODUKSI = $activated")

        // ── 5) Baca balik persona (blok 1) & regDb (blok 6) ───────────
        val blk1 = runCatching { engine.readBlock(1) }.getOrNull()
        val blk6 = runCatching { engine.readBlock(6) }.getOrNull()
        val personaText = blk1?.take(16)
            ?.map { (it.toInt() and 0xFF).toChar() }
            ?.joinToString("")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        Log.i(
            TAG,
            "probe: blok 1 (persona) = ${personaText?.take(16) ?: "-"} " +
                "nonZero=${blk1?.count { (it.toInt() and 0xFF) != 0 }}",
        )
        Log.i(
            TAG,
            "probe: blok 6 (regDb) nonZero=${blk6?.count { (it.toInt() and 0xFF) != 0 }} " +
                "fp=${blk6?.let { VendorPayloadForge.fingerprint(it) }}",
        )

        // ── 6) Verdict akhir ───────────────────────────────────────────
        val s3 = engine.openVendorSession(payload)
        Log.i(
            TAG,
            "probe: SESI 3 ok=${s3.ok} keyValidated=${s3.keyValidated} err=${s3.error} " +
                "cardKeyFp=${s3.cardKey?.let { VendorPayloadForge.fingerprint(it) }}",
        )
        val personalisasiBerhasil = s3.ok && s3.keyValidated
        Log.i(
            TAG,
            "probe: HASIL AKHIR = ${if (personalisasiBerhasil) "✅ KARTU STOCK TERSUBLIHASI (validasi kunci LOLOS)" else "❌ validasi kunci masih gagal"} " +
                "uid=$uidHex",
        )
    }
}
