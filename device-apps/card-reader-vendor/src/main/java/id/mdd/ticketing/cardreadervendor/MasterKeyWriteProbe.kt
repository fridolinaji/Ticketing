package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE MASTER KEY VENDOR (10 Des 2026).
 *
 * ⭐⭐⭐ HIPOTESIS
 * -------------
 * MDD punya API kunci sendiri di native lib:
 * - `mddTicketingSetKey(MK, MC, WK)` — pasang **master key vendor**
 * - `mddTicketingLoadKey()` — muat ke reader/SAM
 *
 * "INJECT KEY → Master Card" = **pakai master key untuk menulis master card
 * key ke kartu stock**. Kalau master key venue dipasang, kartu stock
 * seharusnya bisa ditanyakan/tulis.
 *
 * ⭐⭐⭐ LANGKAH
 * -----------
 * 1. `SetKey(MK, MC, WK)` → `LoadKey()` → log.
 * 2. **Sesi native** dengan payload venue → apakah `Activate`/`ValidateKey`
 *    kini LULUS di kartu stock? ( jackpot: personalisasi tanpa write )
 * 3. Auth sektor 1 dgn beberapa kunci → no-op write blok 5 →活路?
 * 4. Bila tulis hidup ⇒ personalisasi (trailer + blok 4) ⇒ sesi native.
 *
 * ⭐⭐⭐ CATATAN
 * -----------
 * `SetKey` sebelumnya pernah merusak state kunci native **karena dipanggil
 * dengan isi salah**. Di sini isinya = triple venue **asli** (dari payload),
 * jadi nilainya benar.
 */
object MasterKeyWriteProbe {

    private const val TAG = "MasterKeyWrite"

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

        // ── 1) Pasang master key vendor ───────────────────────────────
        val setKeyOk = runCatching {
            engine.setVendorMasterKey(mk, mc, wk)
        }.getOrElse { "ERR ${it.message}" }
        Log.i(TAG, "probe: setVendorMasterKey = $setKeyOk")
        runCatching { engine.loadVendorKey() }
            .onFailure { Log.w(TAG, "probe: loadVendorKey gagal: ${it.message}") }

        // ── 2) Sesi native — Personalisasi tanpa write? ───────────────
        val session = engine.openVendorSession(payload)
        Log.i(
            TAG,
            "probe: SESI NATIVE ok=${session.ok} keyValidated=${session.keyValidated} " +
                "err=${session.error} cardKeyFp=${session.cardKey?.let { VendorPayloadForge.fingerprint(it) }}",
        )
        if (session.ok && session.keyValidated) {
            Log.i(TAG, "probe: HASIL = ✅ PERSONALISASI BERHASIL (tanpa write manual)")
            return
        }

        // ── 3) Auth + no-op write dengan beberapa kunci ───────────────
        val derived = runCatching {
            VendorKeyDerivation.deriveSectorKey(mk, mc, wk, uid, 1)
        }.getOrNull()
        val mkB = hexToBytes(mk)
        val mcB = hexToBytes(mc)
        val wkB = hexToBytes(wk)

        val candidates = LinkedHashMap<String, ByteArray>()
        candidates["factory-FFx6"] = KEY_A_FACTORY
        if (derived != null) candidates["turunan-venue-sektor1"] = derived
        candidates["MK-6byte"] = mkB.copyOfRange(0, 6)
        candidates["MC-6byte"] = mcB.copyOfRange(0, 6)
        candidates["WK-6byte"] = wkB.copyOfRange(0, 6)
        candidates["MK-16byte"] = mkB
        candidates["MC-16byte"] = mcB
        candidates["WK-16byte"] = wkB

        var working: Triple<String, ByteArray, Int>? = null
        for ((label, key) in candidates) {
            for (keyType in intArrayOf(DecardSectorAuth.KEY_TYPE_A, DecardSectorAuth.KEY_TYPE_B)) {
                val ok = authSector(key, 1, keyType)
                if (!ok) continue
                val kind = if (keyType == DecardSectorAuth.KEY_TYPE_A) "A" else "B"
                Log.i(TAG, "probe: auth sektor 1 [$label] Key$kind = true")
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
                } else {
                    runCatching { BasicOper.dc_halt() }
                }
            }
        }

        if (working == null) {
            Log.e(
                TAG,
                "probe: TIDAK ADA jalur tulis — kartu stock menolak tulis dgn semua " +
                    "kunci yang bisa kita punya (termasuk master key vendor)",
            )
            return
        }
        val label = working.first
        val key = working.second
        val keyType = working.third
        Log.i(TAG, "probe: JALUR TULIS HIDUP → [$label] keyType=$keyType")

        // ── 4) Personalisasi ──────────────────────────────────────────
        if (derived == null) {
            Log.e(TAG, "probe: kunci turunan tidak tersedia — STOP")
            return
        }
        val newTrailer = ByteArray(16)
        val trailer = runCatching { engine.readBlock(7) }.getOrNull()
        if (trailer == null || trailer.size < 16) {
            Log.e(TAG, "probe: trailer tidak terbaca — STOP")
            return
        }
        trailer.copyOfRange(0, 16).copyInto(newTrailer)
        for (i in 0 until 6) newTrailer[i] = derived[i]
        val wStatus = runCatching {
            BasicOper.dc_write_hex(7, newTrailer.joinToString("") { "%02X".format(it) })
        }.getOrElse { "ERR ${it.message}" }
        Log.i(TAG, "probe: tulis trailer status=${wStatus.take(10)}")
        runCatching { BasicOper.dc_halt() }

        val derivedAuth = authSector(derived, 1, DecardSectorAuth.KEY_TYPE_A)
        Log.i(TAG, "probe: auth Key A turunan = $derivedAuth")
        if (!derivedAuth) {
            runCatching { BasicOper.dc_halt() }
            authSector(key, 1, keyType)
            val r = runCatching {
                BasicOper.dc_write_hex(7, trailer.copyOfRange(0, 16).joinToString("") { "%02X".format(it) })
            }.getOrElse { "ERR ${it.message}" }
            Log.i(TAG, "probe: RESTORE trailer status=${r.take(10)}")
            return
        }

        val hex = template.joinToString("") { "%02X".format(it) }
        val kStatus = runCatching { BasicOper.dc_write_hex(KEY_BLOCK, hex) }
            .getOrElse { "ERR ${it.message}" }
        Log.i(TAG, "probe: tulis blok $KEY_BLOCK status=${kStatus.take(10)}")
        runCatching { BasicOper.dc_halt() }
        authSector(derived, 1, DecardSectorAuth.KEY_TYPE_A)
        val after = runCatching { engine.readBlock(KEY_BLOCK) }.getOrNull()
            ?.copyOfRange(0, WORKING_KEY_LEN)
        val keyOk = after != null && after.contentEquals(template)
        Log.i(TAG, "probe: blok $KEY_BLOCK read-back = ${if (keyOk) "COCOK" else "BEDA"}")

        if (keyOk) {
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

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
