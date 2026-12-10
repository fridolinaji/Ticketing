package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE KUNCI MASTER CARD SEBAGAI KEY B (10 Des 2026).
 *
 * ⭐⭐⭐ MODEL MDD "MASTER CARD"
 * -----------------------------
 * - Kartu **Master Card** = kartu yang **memegang master key venue**
 *   (isi blok 4). Kartu venue `CB77F59F` adalah Master Card.
 * - Kartu stock perlu diisi blok 4 dengan **isi Master Card** supaya jadi
 *   kartu venue.
 * - Penulisan ke kartu stock dilakukan dengan **master key** ⇒ master key
 *   itu adalah **Key B** kartu stock (Key A-nya = factory `FF`×6).
 *
 * ⇒ Kandidat yang BELUM PERNAH dicoba: **isi blok 4 kartu venue
 *   (template)** dipakai sebagai **Key B** (6 byte pertama) atau key utuh.
 *
 * ⭐⭐⭐ URUTAN
 * -----------
 * 1. `SetKey(MK,MC,WK)` + `LoadKey()` → sesi native (state native siap).
 * 2. Kandidat auth (Key B dulu — counter terpisah dari Key A):
 *    template[0..6] / template[0..16] / template dengan padding.
 * 3. Yang auth-nya sukses ⇒ uji tulis no-op blok 5.
 * 4. Tulis blok 4 = template → read-back → sesi native BARU → ValidateKey.
 * 5. Jalankan port aktivasi produksi (`SetPerso` + `SetCardType`) → verdict.
 *
 * ⭐ Tidak pernah mendaftarkan kartu ke server.
 */
object TemplateKeyWriteProbe {

    private const val TAG = "TemplateKeyWrite"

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

        // ⭐ Siapkan state native (SetKey + LoadKey + sesi)
        if (mk.isNotBlank() && mc.isNotBlank() && wk.isNotBlank()) {
            engine.setVendorMasterKey(mk, mc, wk)
            engine.loadVendorKey()
        }
        val s0 = engine.openVendorSession(payload)
        Log.i(TAG, "probe: SESI 0 ok=${s0.ok} keyValidated=${s0.keyValidated} err=${s0.error}")

        // ── Kandidat auth ──────────────────────────────────────────────
        val tmpl6 = template.copyOfRange(0, 6)
        val candidates = LinkedHashMap<String, ByteArray>()
        candidates["template-6B"] = tmpl6
        candidates["template-16B"] = template
        // varian: 6 byte terakhir template
        if (template.size >= 6) {
            candidates["template-last6"] = template.copyOfRange(template.size - 6, template.size)
        }

        var working: Triple<String, ByteArray, Int>? = null
        // Key B dulu (counter terpisah), lalu Key A
        for (keyType in intArrayOf(DecardSectorAuth.KEY_TYPE_B, DecardSectorAuth.KEY_TYPE_A)) {
            for ((label, key) in candidates) {
                val ok = authSector(key, 1, keyType)
                val kind = if (keyType == DecardSectorAuth.KEY_TYPE_A) "A" else "B"
                Log.i(TAG, "probe: auth sektor 1 [$label] Key$kind = $ok")
                if (!ok) continue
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
                    "probe: UJI TULIS no-op blok $TEST_BLOCK [$label/Key$kind] " +
                        "status=${status.take(10)}",
                )
                if (status.startsWith("0000") && working == null) {
                    working = Triple(label, key, keyType)
                }
            }
        }

        if (working == null) {
            Log.e(
                TAG,
                "probe: TIDAK ADA jalur tulis — template master card key pun ditolak",
            )
            return
        }
        val label = working.first
        val key = working.second
        val keyType = working.third
        Log.i(TAG, "probe: JALUR TULIS HIDUP → [$label] keyType=$keyType")

        // ── Tulis blok 4 = template ────────────────────────────────────
        val hex = template.joinToString("") { "%02X".format(it) }
        val kStatus = runCatching { BasicOper.dc_write_hex(KEY_BLOCK, hex) }
            .getOrElse { "ERR ${it.message}" }
        Log.i(TAG, "probe: tulis blok $KEY_BLOCK status=${kStatus.take(10)}")
        runCatching { BasicOper.dc_halt() }
        authSector(key, 1, keyType)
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

        // ── Aktivasi produksi + validasi ───────────────────────────────
        val s1 = engine.openVendorSession(payload)
        Log.i(
            TAG,
            "probe: SESI 1 ok=${s1.ok} keyValidated=${s1.keyValidated} err=${s1.error}",
        )
        val port = MddNativeActivationPort(
            context = app,
            engine = engine,
            payloadProvider = { payload },
            cardNameProvider = { "TKL-CARD" },
        )
        val activated = runCatching { port.activateNative("") }.getOrElse { false }
        Log.i(TAG, "probe: AKTIVASI PRODUKSI = $activated")
        val s2 = engine.openVendorSession(payload)
        Log.i(
            TAG,
            "probe: SESI 2 ok=${s2.ok} keyValidated=${s2.keyValidated} err=${s2.error}",
        )
        Log.i(
            TAG,
            "probe: HASIL = ${if (s2.ok && s2.keyValidated) "✅ KARTU STOCK TERSUBLIHASI" else "❌ validasi kunci masih gagal"} uid=$uidHex",
        )
    }

    private fun authSector(key: ByteArray, sector: Int, keyType: Int): Boolean {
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
