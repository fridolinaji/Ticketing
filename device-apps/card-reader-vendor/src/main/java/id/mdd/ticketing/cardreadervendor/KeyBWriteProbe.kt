package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE WRITE DENGAN KEY B (10 Des 2026).
 *
 * ⭐⭐⭐ KENAPA
 * ----------
 * Uji tulis no-op ke blok 5 (blok data biasa) dengan Key A `FF`×6 →
 * **`FFFF`**. Auth berhasil, read berhasil, access bits (decoder MDD)
 * mengizinkan tulis. ⇒ Kartu stock **menolak semua tulis dengan Key A
 * factory** ⇒ tulis harus memakai **Key B** (MDD menyembunyikan kunci:
 * Key B benar-benar ada di trailer byte 8..13, dan MDD punya master key-nya).
 *
 * ⭐⭐⭐ YANG DIUJI
 * ---------------
 * 1. Auth sektor 1 dengan Key A `FF`×6 → baca trailer → ambil Key B.
 * 2. Auth sektor 1 dengan **Key B** (trailer byte 8..13).
 * 3. Auth sektor 1 dengan Key B **factory `FF`×6**.
 * 4. Auth sektor 1 dengan **kunci turunan venue** sebagai Key B.
 * 5. Kandidat yang auth-nya berhasil ⇒ **uji tulis no-op** ke blok 5
 *    (isi 0x00, tidak mengubah kartu) ⇒ jalUR TULIS HIDUP?
 * 6. Bila tulis hidup ⇒ tulis trailer (Key A ← kunci turunan venue) lalu
 *    blok 4 ← kunci venue → sesi native → verdict.
 *
 * ⭐⭐⭐ CATATAN PENTING
 * --------------------
 * MIFARE punya **counter terpisah untuk Key A dan Key B** ⇒ gagal auth
 * Key B **tidak** memblokir Key A. Tapi 3× gagal auth Key A memblokir Key A
 * sampai kartu di-power-cycle.
 */
object KeyBWriteProbe {

    private const val TAG = "KeyBWrite"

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

        if (!authSector(KEY_A_FACTORY, sector, DecardSectorAuth.KEY_TYPE_A)) {
            Log.e(
                TAG,
                "probe: auth Key A(FF×6) sektor $sector gagal — counter error habis? " +
                    "cabut & pasang ulang kartu",
            )
            return
        }
        val trailer = runCatching { engine.readBlock(trailerBlock) }.getOrNull()
        if (trailer == null || trailer.size < 16) {
            Log.e(TAG, "probe: trailer tidak terbaca")
            return
        }
        val backup = trailer.copyOfRange(0, 16)
        val trailerKeyB = trailer.copyOfRange(8, 14)
        Log.i(
            TAG,
            "probe: trailer fp=${VendorPayloadForge.fingerprint(backup)} " +
                "access=${MifareAccessBits.accessBitsHex(backup)} " +
                "KeyB fp=${VendorPayloadForge.fingerprint(trailerKeyB)} " +
                "nonZero=${trailerKeyB.count { (it.toInt() and 0xFF) != 0 }}",
        )

        // ── Kandidat Key B ─────────────────────────────────────────────
        val derived = runCatching {
            VendorKeyDerivation.deriveSectorKey(mk, mc, wk, uid, sector)
        }.getOrNull()

        val candidates = LinkedHashMap<String, ByteArray>()
        candidates["trailer-KeyB"] = trailerKeyB
        candidates["factory-FFx6"] = KEY_A_FACTORY
        if (derived != null) candidates["turunan-venue"] = derived
        // turunan dengan sektor 0 (beberapa kartu MDD pakai ini)
        if (derived != null) {
            val d0 = runCatching {
                VendorKeyDerivation.deriveSectorKey(mk, mc, wk, uid, 0)
            }.getOrNull()
            if (d0 != null) candidates["turunan-venue-sektor0"] = d0
        }

        var working: Pair<String, ByteArray>? = null
        for ((label, key) in candidates) {
            val ok = authSector(key, sector, DecardSectorAuth.KEY_TYPE_B)
            Log.i(TAG, "probe: auth sektor $sector Key B [$label] = $ok")
            if (ok && working == null) {
                // uji tulis no-op dengan kandidat ini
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
                    "probe: UJI TULIS no-op blok $TEST_BLOCK dgn Key B [$label] " +
                        "status=${status.take(10)}",
                )
                if (status.startsWith("0000")) {
                    working = label to key
                } else {
                    runCatching { BasicOper.dc_halt() }
                    authSector(KEY_A_FACTORY, sector, DecardSectorAuth.KEY_TYPE_A)
                }
            } else if (!ok) {
                runCatching { BasicOper.dc_halt() }
                authSector(KEY_A_FACTORY, sector, DecardSectorAuth.KEY_TYPE_A)
            }
        }

        if (working == null) {
            Log.e(
                TAG,
                "probe: TIDAK ADA jalur tulis yang lolos — kartu stock menolak tulis " +
                    "dengan Key A maupun Key B yang kita punya",
            )
            return
        }
        val (label, key) = working
        Log.i(TAG, "probe: JALUR TULIS HIDUP memakai Key B [$label]")

        // ── Personalisasi: trailer Key A ← kunci turunan venue ─────────
        if (derived == null) {
            Log.e(TAG, "probe: kunci turunan tidak tersedia — STOP")
            return
        }
        val newTrailer = backup.copyOf()
        for (i in 0 until 6) newTrailer[i] = derived[i]
        val wStatus = runCatching {
            BasicOper.dc_write_hex(
                trailerBlock,
                newTrailer.joinToString("") { "%02X".format(it) },
            )
        }.getOrElse { "ERR ${it.message}" }
        Log.i(TAG, "probe: tulis trailer (Key A turunan) status=${wStatus.take(10)}")
        runCatching { BasicOper.dc_halt() }

        val derivedAuth = authSector(derived, sector, DecardSectorAuth.KEY_TYPE_A)
        Log.i(TAG, "probe: auth Key A turunan sektor $sector = $derivedAuth")
        if (!derivedAuth) {
            // restore dengan key yang masih working
            runCatching { BasicOper.dc_halt() }
            authSector(key, sector, DecardSectorAuth.KEY_TYPE_B)
            val rStatus = runCatching {
                BasicOper.dc_write_hex(
                    trailerBlock,
                    backup.joinToString("") { "%02X".format(it) },
                )
            }.getOrElse { "ERR ${it.message}" }
            Log.i(TAG, "probe: RESTORE trailer status=${rStatus.take(10)}")
            Log.e(TAG, "probe: gagal auth turunan → trailer dipulihkan")
            return
        }

        // ── Tulis blok 4 = kunci venue ────────────────────────────────
        val hex = template.joinToString("") { "%02X".format(it) }
        val kStatus = runCatching { BasicOper.dc_write_hex(KEY_BLOCK, hex) }
            .getOrElse { "ERR ${it.message}" }
        Log.i(TAG, "probe: tulis blok $KEY_BLOCK status=${kStatus.take(10)}")
        runCatching { BasicOper.dc_halt() }
        authSector(derived, sector, DecardSectorAuth.KEY_TYPE_A)
        val after = runCatching { engine.readBlock(KEY_BLOCK) }.getOrNull()
            ?.copyOfRange(0, WORKING_KEY_LEN)
        val keyOk = after != null && after.contentEquals(template)
        Log.i(
            TAG,
            "probe: blok $KEY_BLOCK read-back = ${if (keyOk) "COCOK" else "BEDA"} " +
                "fp=${after?.let { VendorPayloadForge.fingerprint(it) }}",
        )
        if (!keyOk) {
            Log.e(TAG, "probe: tulis kunci venue GAGAL (blok tidak berubah)")
            return
        }

        // ── Sesi native BARU ──────────────────────────────────────────
        val session = engine.openVendorSession(payload)
        Log.i(
            TAG,
            "probe: SESI NATIVE ok=${session.ok} keyValidated=${session.keyValidated} " +
                "err=${session.error} cardKeyFp=${session.cardKey?.let { VendorPayloadForge.fingerprint(it) }}",
        )
        Log.i(
            TAG,
            "probe: HASIL = ${if (session.ok && session.keyValidated) "✅ RESEP TERKONFIRMASI" else "❌ native menolak"}",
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
