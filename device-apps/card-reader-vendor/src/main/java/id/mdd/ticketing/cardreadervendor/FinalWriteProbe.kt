package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE FINAL — PETA KEMAMPUAN TULIS KARTU STOCK (10 Des 2026).
 *
 * ⭐⭐⭐ TUJUAN
 * -----------
 * Menutup semua celah yang belum diuji dalam satu ronde (counter error
 * MIFARE harus dalam kondisi bersih ⇒ kartu **wajib di-power-cycle** dulu):
 *
 * 1. **Before/after `SetKey`** — adakah trailer (blok 3/7/11/15) atau blok 4
 *    yang berubah setelah master key dipasang?
 * 2. **Uji tulis no-op** di 3 lokasi:
 *    - trailer sektor 1 (blok 7) ← jalur "inject key" klasik
 *    - blok data 5 (sektor 1)
 *    - blok data 13 (sektor 3)
 * 3. **Kandidat auth Key B** (counter terpisah dari Key A):
 *    trailer-KeyB, turunan venue (bentuk byte mentah), turunan venue
 *    (bentuk ASCII — sesuai sumber Python vendor), 6 byte pertama
 *    MK/MC/WK.
 * 4. Bila ada jalur tulis hidup ⇒ personalisasi (trailer + blok 4) ⇒
 *    validasi native ⇒ port aktivasi produksi.
 *
 * ⭐ Semua nilai kunci **tidak pernah** dicetak (hanya fingerprint).
 */
object FinalWriteProbe {

    private const val TAG = "FinalWrite"

    private const val PAYLOAD_VENUE = "vendor_dr.hex"
    private const val TEMPLATE_FILE = "master_card_key.bin"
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
        val uid = snapshot.uid
        val uidHex = uid.joinToString("") { "%02X".format(it) }
        Log.i(TAG, "probe: uid=$uidHex")

        // ── 0) Auth factory (wajib sukses ⇒ counter bersih) ───────────
        if (!auth(KEY_A_FACTORY, 1, DecardSectorAuth.KEY_TYPE_A)) {
            Log.e(
                TAG,
                "probe: auth factory sektor 1 GAGAL ⇒ counter error belum bersih → " +
                    "cabut & pasang ulang kartu",
            )
            return
        }
        Log.i(TAG, "probe: auth factory sektor 1 = true (counter bersih)")

        fun snap(label: String) {
            for (b in intArrayOf(3, 7, 11, 15, 4)) {
                val raw = runCatching { engine.readBlock(b) }.getOrNull()
                Log.i(
                    TAG,
                    "probe: $label blok $b fp=${raw?.let { VendorPayloadForge.fingerprint(it) }} " +
                        "nonZero=${raw?.count { (it.toInt() and 0xFF) != 0 }}",
                )
            }
        }
        snap("SEBELUM")

        // ── 1) SetKey + LoadKey + sesi → snap lagi ────────────────────
        if (mk.isNotBlank()) {
            engine.setVendorMasterKey(mk, mc, wk)
            engine.loadVendorKey()
        }
        val s0 = engine.openVendorSession(payload)
        Log.i(TAG, "probe: SESI 0 ok=${s0.ok} keyValidated=${s0.keyValidated} err=${s0.error}")
        runCatching { BasicOper.dc_halt() }
        auth(KEY_A_FACTORY, 1, DecardSectorAuth.KEY_TYPE_A)
        snap("SETELAH-SetKey")

        // ── 2) Uji tulis no-op di 3 lokasi ────────────────────────────
        for (b in intArrayOf(7, 5, 13)) {
            val content = runCatching { engine.readBlock(b) }.getOrNull()
                ?.copyOfRange(0, 16) ?: ByteArray(16)
            val status = runCatching {
                BasicOper.dc_write_hex(b, content.joinToString("") { "%02X".format(it) })
            }.getOrElse { "ERR ${it.message}" }
            Log.i(
                TAG,
                "probe: UJI TULIS no-op blok $b status=${status.take(10)} " +
                    "→ ${if (status.startsWith("0000")) "LIVOS" else "DITOLAK"}",
            )
            runCatching { BasicOper.dc_halt() }
            auth(KEY_A_FACTORY, 1, DecardSectorAuth.KEY_TYPE_A)
        }

        // ── 3) Kandidat auth Key B ─────────────────────────────────────
        val trailer = runCatching { engine.readBlock(7) }.getOrNull()
        val trailerKeyB = trailer?.copyOfRange(8, 14)
        val rawDerived = runCatching {
            VendorKeyDerivation.deriveSectorKey(mk, mc, wk, uid, 1)
        }.getOrNull()
        val asciiDerived = deriveAscii(mk, mc, wk, uidHex, 1)

        val candidates = LinkedHashMap<String, ByteArray>()
        if (trailerKeyB != null) candidates["trailer-KeyB"] = trailerKeyB
        if (rawDerived != null) candidates["turunan-raw"] = rawDerived
        if (asciiDerived != null) candidates["turunan-ascii"] = asciiDerived
        candidates["MK-6"] = hexToBytes(mk).copyOfRange(0, 6)
        candidates["MC-6"] = hexToBytes(mc).copyOfRange(0, 6)
        candidates["WK-6"] = hexToBytes(wk).copyOfRange(0, 6)

        var working: Triple<String, ByteArray, Int>? = null
        for (keyType in intArrayOf(DecardSectorAuth.KEY_TYPE_B, DecardSectorAuth.KEY_TYPE_A)) {
            for ((label, key) in candidates) {
                val ok = auth(key, 1, keyType)
                val kind = if (keyType == DecardSectorAuth.KEY_TYPE_A) "A" else "B"
                Log.i(TAG, "probe: auth sektor 1 [$label] Key$kind = $ok")
                if (!ok) continue
                val content = runCatching { engine.readBlock(5) }.getOrNull()
                    ?.copyOfRange(0, 16) ?: ByteArray(16)
                val status = runCatching {
                    BasicOper.dc_write_hex(5, content.joinToString("") { "%02X".format(it) })
                }.getOrElse { "ERR ${it.message}" }
                Log.i(
                    TAG,
                    "probe: UJI TULIS no-op blok 5 [$label/Key$kind] status=${status.take(10)}",
                )
                if (status.startsWith("0000") && working == null) {
                    working = Triple(label, key, keyType)
                }
                runCatching { BasicOper.dc_halt() }
                auth(KEY_A_FACTORY, 1, DecardSectorAuth.KEY_TYPE_A)
            }
        }

        if (working == null) {
            Log.e(
                TAG,
                "probe: KESIMPULAN — kartu stock menolak SEMUA tulis dari app " +
                    "(Key A, Key B, master key, slot native). Personalisasi kartu " +
                    "stock WAJIB lewat tooling vendor (ActivationMCardApp / MDD).",
            )
            return
        }
        Log.i(TAG, "probe: jalur tulis hidup → ${working.first}")

        // Personalisasi: trailer + blok 4
        val derived = rawDerived ?: asciiDerived ?: return
        val oldTrailer = runCatching { engine.readBlock(7) }.getOrNull()?.copyOfRange(0, 16)
        if (oldTrailer != null) {
            val nt = oldTrailer.copyOf()
            for (i in 0 until 6) nt[i] = derived[i]
            val st = runCatching {
                BasicOper.dc_write_hex(7, nt.joinToString("") { "%02X".format(it) })
            }.getOrElse { "ERR ${it.message}" }
            Log.i(TAG, "probe: tulis trailer Key A turunan status=${st.take(10)}")
            runCatching { BasicOper.dc_halt() }
        }
        val hex = template.joinToString("") { "%02X".format(it) }
        val kSt = runCatching { BasicOper.dc_write_hex(4, hex) }.getOrElse { "ERR ${it.message}" }
        Log.i(TAG, "probe: tulis blok 4 status=${kSt.take(10)}")
        runCatching { BasicOper.dc_halt() }
        val after = runCatching { engine.readBlock(4) }.getOrNull()?.copyOfRange(0, WORKING_KEY_LEN)
        val keyOk = after != null && after.contentEquals(template)
        Log.i(TAG, "probe: blok 4 read-back = ${if (keyOk) "COCOK" else "BEDA"}")

        if (keyOk) {
            val port = MddNativeActivationPort(
                context = app,
                engine = engine,
                payloadProvider = { payload },
                cardNameProvider = { "TKL-CARD" },
            )
            Log.i(TAG, "probe: AKTIVASI PRODUKSI = ${runCatching { port.activateNative("") }.getOrElse { false }}")
            val s1 = engine.openVendorSession(payload)
            Log.i(
                TAG,
                "probe: SESI 1 ok=${s1.ok} keyValidated=${s1.keyValidated} err=${s1.error}",
            )
            Log.i(
                TAG,
                "probe: HASIL = ${if (s1.ok && s1.keyValidated) "✅ KARTU STOCK TERSUBLIHASI" else "❌ validasi gagal"}",
            )
        }
    }

    private fun auth(key: ByteArray, sector: Int, keyType: Int): Boolean {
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

    /** Turunan vendor versi Python: uid = 8 karakter hex sebagai STRING ASCII. */
    private fun deriveAscii(
        mkHex: String,
        mcHex: String,
        wkHex: String,
        uidHex: String,
        sector: Int,
    ): ByteArray? {
        val mk = hexToBytes(mkHex); val mc = hexToBytes(mcHex); val wk = hexToBytes(wkHex)
        if (mk.isEmpty() || mc.isEmpty() || wk.isEmpty()) return null
        val crc = VendorKeyDerivation.crc32WithInit(mk + mc + wk, sector)
        val k = ByteArray(6) { i -> if (i < 4) ((crc ushr (8 * i)) and 0xFF).toByte() else 0xFF.toByte() }
        val uidStr = uidHex.take(8)
        if (uidStr.length < 4) return null
        val out = ByteArray(6)
        for (i in 0 until 4) out[i] = (uidStr[i].code xor (k[i].toInt() and 0xFF)).toByte()
        out[4] = k[4]; out[5] = k[5]
        return out
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
