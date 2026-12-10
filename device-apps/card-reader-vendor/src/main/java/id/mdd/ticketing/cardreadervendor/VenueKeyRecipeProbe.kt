package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE RESEP PERSONALISASI KARTU (read-only, 10 Des 2026).
 *
 * ⭐⭐⭐ TUJUAN
 * ------------
 * Menjawab pertanyaan Aji: *"kalau ketika register kartu juga dipersonalisasi
 * agar bisa di write gimana? karena semua kartunya aslinya sama saja."*
 *
 * ⭐⭐⭐ FAKTA DASAR (dari dump & log 10 Des 2026)
 * ----------------------------------------------
 * - `mddTicketingActivate` = **membaca kunci kartu** (isi **blok 4**).
 * - `mddTicketingValidateKeyJNI(kunci kartu)` memvalidasinya vs triple venue.
 * - Kartu **venue** `CB77F59F` ⇒ `Activate` OK ⇒ punya kunci venue.
 * - Kartu **persona** `2BD2FA9E` ⇒ `Activate` `0x5001` ⇒ area kunci **nol**.
 * - Vendor punya tool resmi untuk ini: `ActivationMCardApp`
 *   → "INJECT KEY → Master Card" (menulis kunci venue ke kartu).
 *
 * ⇒ Personalisasi saat register = **tulis kunci venue ke area kunci kartu**,
 * lalu **buka sesi native BARU** (kunci berubah ⇒ sesi lama tak berlaku).
 *
 * ⭐⭐⭐ YANG DI-PROBE (SEMUA READ-ONLY)
 * -------------------------------------
 * 1. Isi blok 4/5/6 kartu venue (hanya **jumlah byte non-nol** + sidik jari —
 *    **tidak pernah** mencetak isi mentah).
 * 2. `mddTicketingActivate` ⇒ kunci kartu yang dibaca native (16 byte).
 * 3. Cocokkan kunci kartu itu dengan:
 *    - isi blok 4/5/6 (posisi mana yang jadi sumber),
 *    - field payload `MDD_MK` / `MDD_MC` / `MDD_WK`,
 *    - turunan `VendorKeyDerivation.deriveSectorKey(sektor, uid, MK/MC/WK)`.
 *
 * ⭐ Output hanya **verdict** (COCOK / TIDAK) + sidik jari SHA-256 6 hex.
 * Tidak ada secret yang keluar ke logcat.
 */
object VenueKeyRecipeProbe {

    private const val TAG = "VenueKeyRecipe"

    /** Payload venue asli (hex terenkripsi) di storage privat app. */
    private const val PAYLOAD_VENUE = "vendor_dr.hex"

    /** Panjang kunci kerja vendor (16 byte). */
    private const val WORKING_KEY_LEN = 16

    /** Blok area kunci yang diperiksa. */
    private val KEY_AREA_BLOCKS = intArrayOf(4, 5, 6)

    private val running = AtomicBoolean(false)

    class ProbeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Thread { run(context) }.start()
        }
    }

    fun run(context: Context) {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "probe: sedang berjalan — abaikan pemicu tambahan")
            return
        }
        try {
            runInner(context.applicationContext)
        } catch (t: Throwable) {
            Log.e(TAG, "probe: gagal total: ${t.javaClass.simpleName}: ${t.message}")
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
        val venuePayload = venueFile.readText().trim()

        val seed = android.os.Build.SERIAL.orEmpty()
        if (seed.isEmpty()) {
            Log.e(TAG, "probe: seed device kosong")
            return
        }
        val key24 = VendorPayloadForge.buildKey(seed)

        val engine = MddNativeEngine.shared(app)
        if (!engine.activateLibrary()) {
            Log.e(TAG, "probe: engine native gagal aktif")
            return
        }

        val snapshot = engine.readCard(timeoutMs = 5000)
        if (snapshot == null) {
            Log.w(TAG, "probe: tidak ada kartu di reader — probe dihentikan")
            return
        }
        val uid = snapshot.uid
        val uidHex = uid.joinToString("") { "%02X".format(it) }
        Log.i(TAG, "probe: kartu uid=$uidHex tipe=${snapshot.cardType}")

        // ── 1) Area kunci kartu (hanya statistik + sidik jari) ────────
        //
        // ⚠️ Blok 4/5/6 ada di SEKTOR 1 ⇒ perlu autentikasi sektor dulu
        //    (Key A factory). Pola identik dengan `VendorCardFullDumpProbe`.
        val sector1Authed = tryAuthSector(KEY_A_FACTORY, 1)
        Log.i(TAG, "probe: auth sektor 1 (Key A) = $sector1Authed")
        val blocks = LinkedHashMap<Int, ByteArray>()
        for (b in KEY_AREA_BLOCKS) {
            val raw = runCatching { engine.readBlock(b) }.getOrNull()
            if (raw == null || raw.size < 16) {
                Log.w(TAG, "probe: blok $b tidak terbaca lewat engine")
                continue
            }
            blocks[b] = raw
            val nonZero = raw.count { (it.toInt() and 0xFF) != 0 }
            Log.i(
                TAG,
                "probe: blok $b nonZero=$nonZero/16 fp=${VendorPayloadForge.fingerprint(raw)}",
            )
        }
        if (blocks.isEmpty()) {
            Log.e(TAG, "probe: area kunci tidak terbaca — probe dihentikan")
            return
        }

        // ── 2) Triple venue dari payload (decrypt di perangkat) ───────
        val plain = runCatching { VendorPayloadForge.decrypt(venuePayload, key24) }
            .getOrElse {
                Log.e(TAG, "probe: dekripsi payload gagal: ${it.message}")
                return
            }
        val fields = VendorPayloadForge.parseFields(plain)
        val mk = fields["MDD_MK"].orEmpty()
        val mc = fields["MDD_MC"].orEmpty()
        val wk = fields["MDD_WK"].orEmpty()
        if (mk.isBlank() || mc.isBlank() || wk.isBlank()) {
            Log.e(TAG, "probe: field MK/MC/WK tidak lengkap di payload")
            return
        }
        Log.i(
            TAG,
            "probe: triple venue MK=${VendorPayloadForge.fingerprint(hexToBytes(mk))} " +
                "MC=${VendorPayloadForge.fingerprint(hexToBytes(mc))} " +
                "WK=${VendorPayloadForge.fingerprint(hexToBytes(wk))}",
        )

        // ── 3) Sesi vendor: native BACA kunci kartu ─────────────────────
        val session = engine.openVendorSession(venuePayload)
        Log.i(TAG, "probe: sesi ok=${session.ok} error=${session.error}")
        val cardKey = session.cardKey
        if (cardKey == null || cardKey.size != WORKING_KEY_LEN) {
            Log.w(TAG, "probe: native tidak mengembalikan kunci kartu (len=${cardKey?.size})")
        } else {
            Log.i(
                TAG,
                "probe: kunci kartu (native) fp=${VendorPayloadForge.fingerprint(cardKey)}",
            )
        }

        // ── 4) Verdict: dari mana kunci kartu berasal? ──────────────────
        if (cardKey != null && cardKey.size == WORKING_KEY_LEN) {
            for ((b, raw) in blocks) {
                for (off in 0..(raw.size - WORKING_KEY_LEN)) {
                    if (raw.copyOfRange(off, off + WORKING_KEY_LEN).contentEquals(cardKey)) {
                        Log.i(TAG, "probe: VERDICT kunci kartu = blok $b offset $off  → COCOK")
                    }
                }
            }
            // gabungan blok 4+5 (32 byte) → 16 byte pertama
            val b45 = blocks[4]?.plus(blocks[5] ?: ByteArray(0))
            if (b45 != null && b45.size >= WORKING_KEY_LEN &&
                b45.copyOfRange(0, WORKING_KEY_LEN).contentEquals(cardKey)
            ) {
                Log.i(TAG, "probe: VERDICT kunci kartu = blok4+blok5[0..16] → COCOK")
            }
            val b456 = b45?.plus(blocks[6] ?: ByteArray(0))
            if (b456 != null && b456.size >= WORKING_KEY_LEN &&
                b456.copyOfRange(0, WORKING_KEY_LEN).contentEquals(cardKey)
            ) {
                Log.i(TAG, "probe: VERDICT kunci kartu = blok4+5+6[0..16] → COCOK")
            }
            // payload fields
            if (hexToBytes(wk).contentEquals(cardKey)) {
                Log.i(TAG, "probe: VERDICT kunci kartu = MDD_WK payload → COCOK")
            }
            if (hexToBytes(mc).contentEquals(cardKey)) {
                Log.i(TAG, "probe: VERDICT kunci kartu = MDD_MC payload → COCOK")
            }
            if (hexToBytes(mk).contentEquals(cardKey)) {
                Log.i(TAG, "probe: VERDICT kunci kartu = MDD_MK payload → COCOK")
            }
            // turunan per sektor (6 byte) vs 6 byte pertama kunci kartu
            for (sector in 0..15) {
                val derived = runCatching {
                    VendorKeyDerivation.deriveSectorKey(mk, mc, wk, uid, sector)
                }.getOrNull() ?: continue
                if (derived.size == 6 && cardKey.size >= 6 &&
                    derived.contentEquals(cardKey.copyOfRange(0, 6))
                ) {
                    Log.i(TAG, "probe: VERDICT kunci kartu[0..6] = turunan sektor $sector → COCOK")
                }
                for ((b, raw) in blocks) {
                    for (off in 0..(raw.size - 6)) {
                        if (raw.copyOfRange(off, off + 6).contentEquals(derived)) {
                            Log.i(
                                TAG,
                                "probe: VERDICT turunan sektor $sector = blok $b offset $off → COCOK",
                            )
                        }
                    }
                }
            }
            Log.i(TAG, "probe: selesai pencocokan")
        }

        // ── 4b) Bitmap posisi byte non-nol (posisi saja, tanpa nilai) ──
        blocks[4]?.let { b4 ->
            val bitmap = buildString {
                for (i in b4.indices) append(if ((b4[i].toInt() and 0xFF) != 0) '1' else '0')
            }
            Log.i(TAG, "probe: bitmap non-nol blok4 = $bitmap")
        }

        // ── 4c) Sweep kandidat derivasi (semua read-only) ────────────────
        if (cardKey != null && cardKey.size == WORKING_KEY_LEN) {
            val mkB = hexToBytes(mk); val mcB = hexToBytes(mc); val wkB = hexToBytes(wk)
            val uidStr = uidHex
            // (a) turunan "Python-faithful": uid = 8 hex char sebagai STRING ASCII
            for (sector in 0..255) {
                val cand = deriveAsciiUid(mk, mc, wk, uidStr, sector) ?: continue
                reportMatch("turunan-ASCII-uid sektor $sector", cand, cardKey)
            }
            // (b) crc alone (tanpa XOR uid)
            for (sector in 0..255) {
                val crc = VendorKeyDerivation.crc32WithInit(mkB + mcB + wkB, sector)
                val cand = ByteArray(6) { i -> if (i < 4) ((crc ushr (8 * i)) and 0xFF).toByte() else 0xFF.toByte() }
                reportMatch("crc32(MK+MC+WK, $sector)", cand, cardKey)
                val crc2 = VendorKeyDerivation.crc32WithInit(mkB + mcB, sector)
                val cand2 = ByteArray(6) { i -> if (i < 4) ((crc2 ushr (8 * i)) and 0xFF).toByte() else 0xFF.toByte() }
                reportMatch("crc32(MK+MC, $sector)", cand2, cardKey)
                val crc3 = VendorKeyDerivation.crc32WithInit(wkB, sector)
                val cand3 = ByteArray(6) { i -> if (i < 4) ((crc3 ushr (8 * i)) and 0xFF).toByte() else 0xFF.toByte() }
                reportMatch("crc32(WK, $sector)", cand3, cardKey)
            }
            // (c) field payload mentah vs kunci kartu
            reportMatch("MDD_WK", wkB, cardKey)
            reportMatch("MDD_MC", mcB, cardKey)
            reportMatch("MDD_MK", mkB, cardKey)
            // (d) XOR MDD_WK dengan crc32(MK+MC+WK, 0)
            val crc0 = VendorKeyDerivation.crc32WithInit(mkB + mcB + wkB, 0)
            val xorCand = ByteArray(16) { i ->
                val k = wkB[i]
                val c = ((crc0 ushr (8 * (i % 4))) and 0xFF).toByte()
                (k.toInt() xor c.toInt()).toByte()
            }
            reportMatch("MDD_WK xor crc32(triple,0)", xorCand, cardKey)
        }

        // ── 4d) Sweep berbasis NOMOR KARTU (init crc32 = nomor kartu) ────
        // ⭐ Petunjuk: `crc32WithInit(key, init)` di vendor memakai init =
        // SEKTOR pada generate_sam_key; ada kemungkinan varian dengan
        // init = NOMOR KARTU (isi blok 2).
        if (cardKey != null && cardKey.size == WORKING_KEY_LEN) {
            val mkB = hexToBytes(mk); val mcB = hexToBytes(mc); val wkB = hexToBytes(wk)
            val triple = mkB + mcB + wkB
            val blk2 = runCatching { engine.readBlock(2) }.getOrNull()
            if (blk2 != null && blk2.size >= 16) {
                Log.i(TAG, "probe: blok 2 terbaca (nonZero=${blk2.count { (it.toInt() and 0xFF) != 0 }}/16)")
                // kandidat nomor kartu = semua run digit ASCII di blok 2
                val digits = StringBuilder()
                val runs = mutableListOf<String>()
                for (b in blk2) {
                    val ch = (b.toInt() and 0xFF).toChar()
                    if (ch.isDigit()) digits.append(ch) else if (digits.isNotEmpty()) {
                        runs.add(digits.toString()); digits.clear()
                    }
                }
                if (digits.isNotEmpty()) runs.add(digits.toString())
                val cands = LinkedHashSet<String>()
                for (r in runs) {
                    cands.add(r)
                    if (r.length > 6) cands.add(r.substring(r.length - 9))
                    if (r.length > 4) cands.add(r.substring(r.length - 4))
                }
                Log.i(TAG, "probe: kandidat nomor kartu (jumlah run=${runs.size})")
                for (raw in cands) {
                    val asLong = raw.toLongOrNull() ?: continue
                    val init = (asLong and 0xFFFFFFFFL).toInt()
                    val crc = VendorKeyDerivation.crc32WithInit(triple, init)
                    val le4 = ByteArray(4) { i -> ((crc ushr (8 * i)) and 0xFF).toByte() }
                    val be4 = ByteArray(4) { i -> ((crc ushr (8 * (3 - i))) and 0xFF).toByte() }
                    reportMatch("crc32(triple, init=nomorKartu)", le4, cardKey)
                    reportMatch("crc32(triple, init=nomorKartu) BE", be4, cardKey)
                    // 5 byte: le4 + satu byte turunan
                    for (extra in 0..255) {
                        val five = le4 + extra.toByte()
                        reportMatch("crc32(triple,init=nomorKartu)+1B", five, cardKey)
                    }
                }
                // ASCII digit kartu vs kunci kartu
                for (raw in cands) {
                    reportMatch("digit-ASCII nomorKartu", raw.toByteArray(), cardKey)
                }
            }
        }

        // ── 5) Apakah kunci kartu uid-dependent? ───────────────────────
        // Turunan sektor 3 (area value block) dicocokkan dengan isi kartu:
        for (sector in intArrayOf(1, 3, 5)) {
            val derived = runCatching {
                VendorKeyDerivation.deriveSectorKey(mk, mc, wk, uid, sector)
            }.getOrNull() ?: continue
            for ((b, raw) in blocks) {
                for (off in 0..(raw.size - 6)) {
                    if (raw.copyOfRange(off, off + 6).contentEquals(derived)) {
                        Log.i(
                            TAG,
                            "probe: VERDICT turunan sektor $sector ada di blok $b offset $off → COCOK",
                        )
                    }
                }
            }
        }
        Log.i(TAG, "probe: selesai (read-only, nol write ke kartu)")
    }

    /** Key A factory MIFARE (FF x 6). */
    private val KEY_A_FACTORY = ByteArray(6) { 0xFF.toByte() }

    /**
     * Autentikasi satu sektor via DECARD (Key A), pola sama dengan
     * `VendorCardFullDumpProbe.tryAuth`.
     */
    private fun tryAuthSector(key: ByteArray, sector: Int): Boolean {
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

    /**
     * Turunan vendor **Python-faithful**: `uid` = 8 karakter hex sebagai
     * STRING ASCII (bukan byte mentah) ⇒ `uid[0]` = karakter, bukan byte.
     *
     * ```python
     * uid = bytes.fromhex(uid[0:8]).decode('utf-8')
     * key_b += (uid[0] ^ key[0]).to_bytes(1, 'big')  # uid[0] = KARAKTER ASCII
     * ```
     */
    private fun deriveAsciiUid(
        mkHex: String,
        mcHex: String,
        wkHex: String,
        uidHex: String,
        sector: Int,
    ): ByteArray? {
        val mk = hexToBytes(mkHex); val mc = hexToBytes(mcHex); val wk = hexToBytes(wkHex)
        val crc = VendorKeyDerivation.crc32WithInit(mk + mc + wk, sector)
        val k = ByteArray(6) { i -> if (i < 4) ((crc ushr (8 * i)) and 0xFF).toByte() else 0xFF.toByte() }
        val uidStr = uidHex.take(8)
        if (uidStr.length < 4) return null
        val out = ByteArray(6)
        for (i in 0 until 4) {
            out[i] = (uidStr[i].code xor (k[i].toInt() and 0xFF)).toByte()
        }
        out[4] = k[4]; out[5] = k[5]
        return out
    }

    /** Laporkan verdict hanya kalau ada yang cocok (tanpa mencetak nilai). */
    private fun reportMatch(label: String, cand: ByteArray, target: ByteArray) {
        if (cand.size < target.size) return
        for (off in 0..(cand.size - target.size)) {
            if (cand.copyOfRange(off, off + target.size).contentEquals(target)) {
                Log.i(TAG, "probe: VERDICT $label = kunci kartu (offset $off) → COCOK")
                return
            }
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
