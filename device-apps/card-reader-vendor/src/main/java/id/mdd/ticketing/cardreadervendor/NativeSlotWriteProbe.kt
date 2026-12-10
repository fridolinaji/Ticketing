package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE TULIS DENGAN SLOT KUNCI NATIVE (10 Des 2026).
 *
 * ⭐⭐⭐ TEMUAN PENTING
 * --------------------
 * Setelah `mddTicketingSetKey(MK, MC, WK)` + `mddTicketingLoadKey()`:
 * **sesi native pada kartu STOCK berhasil** (`ok=true`, sebelumnya `0x5001`)
 * dan native **membaca blok 4** (isi nol). `ValidateKey` gagal karena
 * blok 4 masih kosong ⇒ **hanya blok 4 yang perlu diisi**.
 *
 * ⇒ Native sudah bisa mengautentikasi kartu stock ⇒ **kunci yang dipakai
 * native ada di slot reader**. Kalau kita menulis **tanpa menimpa slot itu**
 * (native leave as-is), kartu mungkin menerima tulis.
 *
 * ⭐⭐⭐ LANGKAH
 * ------------
 * 1. Buka sesi native (native pasang + auth ⇒ slot reader terisi).
 * 2. **Langsung** `dc_write_hex` (tanpa auth tambahan) → status.
 * 3. Coba `dc_authentication` pada semua kombinasi (Key A/Key B × slot 0..3)
 *    **tanpa memuat kunci baru** (pakai kunci yang dipasang native) →
 *    tiap yang berhasil ⇒ uji tulis no-op blok 5.
 * 4. Bila tulis hidup ⇒ tulis blok 4 = kunci venue → read-back →
 *    sesi native BARU → `ValidateKey` → verdict.
 */
object NativeSlotWriteProbe {

    private const val TAG = "NativeSlotWrite"

    private const val PAYLOAD_VENUE = "vendor_dr.hex"
    private const val TEMPLATE_FILE = "master_card_key.bin"
    private const val KEY_BLOCK = 4
    private const val TEST_BLOCK = 5
    private const val WORKING_KEY_LEN = 16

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

        // ── 1) Sesi native (memasang kunci ke reader) ─────────────────
        val session = engine.openVendorSession(payload)
        Log.i(
            TAG,
            "probe: SESI NATIVE ok=${session.ok} keyValidated=${session.keyValidated} " +
                "err=${session.error} cardKeyFp=${session.cardKey?.let { VendorPayloadForge.fingerprint(it) }}",
        )

        // ── 2) Tulis langsung (tanpa auth tambahan) ────────────────────
        val direct = runCatching {
            BasicOper.dc_write_hex(TEST_BLOCK, "00".repeat(16))
        }.getOrElse { "ERR ${it.message}" }
        Log.i(
            TAG,
            "probe: tulis langsung (slot apa adanya) status=${direct.take(10)} " +
                "→ ${if (direct.startsWith("0000")) "LIVOS" else "ditolak"}",
        )

        // ── 3) Auth tanpa memuat kunci baru (kunci native) ────────────
        var workingSlot: Pair<Int, Int>? = null
        for (keyType in intArrayOf(DecardSectorAuth.KEY_TYPE_A, DecardSectorAuth.KEY_TYPE_B)) {
            for (slot in 0..3) {
                val ok = runCatching {
                    BasicOper.dc_authentication(keyType, slot).startsWith("0000")
                }.getOrElse { false }
                if (!ok) continue
                val kind = if (keyType == DecardSectorAuth.KEY_TYPE_A) "A" else "B"
                Log.i(TAG, "probe: auth tanpa muat kunci → Key$kind slot$slot = true")
                val blk5 = runCatching { engine.readBlock(TEST_BLOCK) }.getOrNull()
                    ?.copyOfRange(0, 16) ?: ByteArray(16)
                val status = runCatching {
                    BasicOper.dc_write_hex(
                        TEST_BLOCK,
                        blk5.joinToString("") { "%02X".format(it) },
                    )
                }.getOrElse { "ERR ${it.message}" }
                Log.i(
                    TAG,
                    "probe: UJI TULIS no-op blok $TEST_BLOCK (Key$kind slot$slot) " +
                        "status=${status.take(10)}",
                )
                if (status.startsWith("0000") && workingSlot == null) {
                    workingSlot = keyType to slot
                }
            }
        }

        if (workingSlot == null) {
            Log.e(
                TAG,
                "probe: tetap tidak ada jalur tulis — kartu stock menolak tulis dgn " +
                    "kunci yang dipasang native juga",
            )
            return
        }
        val (keyType, slot) = workingSlot
        Log.i(TAG, "probe: JALUR TULIS HIDUP → KeyType=$keyType slot=$slot")

        // ── 4) Tulis blok 4 = kunci venue ─────────────────────────────
        val hex = template.joinToString("") { "%02X".format(it) }
        val kStatus = runCatching { BasicOper.dc_write_hex(KEY_BLOCK, hex) }
            .getOrElse { "ERR ${it.message}" }
        Log.i(TAG, "probe: tulis blok $KEY_BLOCK status=${kStatus.take(10)}")
        runCatching { BasicOper.dc_halt() }
        runCatching { BasicOper.dc_authentication(keyType, slot) }
        val after = runCatching { engine.readBlock(KEY_BLOCK) }.getOrNull()
            ?.copyOfRange(0, WORKING_KEY_LEN)
        val keyOk = after != null && after.contentEquals(template)
        Log.i(
            TAG,
            "probe: blok $KEY_BLOCK read-back = ${if (keyOk) "COCOK" else "BEDA"} " +
                "fp=${after?.let { VendorPayloadForge.fingerprint(it) }}",
        )
        if (!keyOk) {
            Log.e(TAG, "probe: tulis kunci venue GAGAL")
            return
        }

        // ── 5) Sesi native BARU → validasi ───────────────────────────
        val s2 = engine.openVendorSession(payload)
        Log.i(
            TAG,
            "probe: SESI NATIVE 2 ok=${s2.ok} keyValidated=${s2.keyValidated} err=${s2.error}",
        )
        Log.i(
            TAG,
            "probe: HASIL = ${if (s2.ok && s2.keyValidated) "✅ RESEP TERKONFIRMASI" else "❌ native menolak"}",
        )
    }
}
