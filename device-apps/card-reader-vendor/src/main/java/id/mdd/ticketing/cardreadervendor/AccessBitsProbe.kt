package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import id.mdd.ticketing.shared.card.MifareLayout
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE ACCESS BITS + UJI WRITE DENGAN KEY B (Sesi C Tahap 2I).
 *
 * ⭐⭐⭐ PERTANYAAN YANG DIJAWAB PROBE INI
 * --------------------------------------
 * Gejala (7 Des 2026, tablet asli): READ blok 12 **berhasil**, tapi WRITE
 * blok 12 **gagal** (`MddNativeEngine: writeBlock GAGAL block=12 — status FFFF`).
 * `dc_write_hex` juga menolak. Hipotesis leader: **access bits** kartu yang
 * menentukan izin tulis — write butuh **key B** (kunci personalisasi) atau
 * kartu memang read-only.
 *
 * | # | Hipotesis                                       | Prediksi probe |
 * |:--|:------------------------------------------------|:----------------|
 * | H1 | Akses bits blok 12 ⇒ write butuh **key B**    | C1/C2/C3 = 100 atau 010 |
 * | H2 | Akses bits mengizinkan write dengan key A     | C1/C2/C3 = 000 |
 * | H3 | Kartu bukan MIFARE Classic layout ⇒ trailer tidak terbaca | trailer read GAGAL |
 *
 * Probe membedakannya dalam 1 kali jalan, tanpa menebak.
 *
 * ⭐⭐⭐ YANG DIJALANKAN
 * -------------------
 * 1. Init jalur **pure DECARD** (pola proven dari `SectorAuthProbe`):
 *    guard double-open → `loadLibrary()` → `dc_setLanguageEnv(1)` →
 *    `dc_open("AUSB", …, "257b:a001:bulk:bulk", 0)` (retry 3× jeda 500 ms,
 *    pakai `break`) → `dc_reset()` → `dc_config_card(0)` → polling
 *    `dc_card_n_hex(1)` sampai UID ketemu (maks 8 detik).
 * 2. Auth sektor 3 dengan **key A** `FF×6` → baca **trailer sektor 3 (blok 15)**
 *    → **decode access bits** untuk blok 12/13/14/15 → kesimpulan: apakah
 *    write dengan key A diizinkan?
 * 3. Uji **write blok 12 dengan key B** (hanya kalau langkah 2 menunjuk key B):
 *    auth key B (kandidat dari byte trailer) → tulis blok 12 dengan **isi
 *    yang SAMA persis** (no-op byte-identik) → baca ulang & bandingkan.
 *
 * ⭐⭐⭐ KEAMANAN (WAJIB)
 * -------------------
 * - **Tidak pernah** menulis blok trailer (15/31/47/63) ⇒ kartu venue tidak
 *   rusak. Guard `MifareLayout.TRAILER_BLOCKS` ada di kode tulis.
 * - **Hanya blok 12** yang boleh ditulis, dan **isi byte-per-byte identik**
 *   dengan yang dibaca ⇒ saldo/ATC/counter/MAC tidak berubah.
 * - **Nilai kunci tidak pernah dicetak** — trailer yang dicetak memakai
 *   placeholder `XXXXXXXX` untuk byte kunci A (0..3) dan byte 8..15
 *   (menutupi kemungkinan letak key B). Yang dicetak: byte access bits,
 *   byte reserved, dan interpretasinya.
 * - Selain no-op blok 12, probe ini **read-only**.
 *
 * Pemicu (via ADB):
 * ```bash
 * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.ACCESS_BITS_PROBE
 * ```
 */
object AccessBitsProbe {

    private const val TAG = "AccessBitsProbe"

    /** Prefix log supaya grep-able (`adb logcat -s AccessBitsProbe`). */
    private const val P = "ACCESS-BITS"

    /** Anti-probe-ganda. */
    private val running = AtomicBoolean(false)

    /** Broadcast receiver pemicu on-demand dari ADB. */
    class ProbeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Thread { run(context) }.start()
        }
    }

    // ── Konstanta kartu ────────────────────────────────────────────────────

    /** Sektor yang dipakai value block ticketing. */
    private const val SECTOR = 3

    /** Key index = nomor sektor (kontrak `DecardSectorAuth.keyIndexForSector`). */
    private const val KEY_INDEX = SECTOR

    /** Blok value block utama (milik sektor 3) — SATU-SATUNYA blok yang boleh ditulis. */
    private const val BLOCK_12 = 12

    /** Trailer sektor 3. */
    private const val BLOCK_TRAILER = 15

    /** Key A kartu venue = factory default MIFARE (FF×6) — terbukti LOLOS di 16 sektor. */
    private val KEY_A_FF6 = ByteArray(6) { 0xFF.toByte() }

    // ── Konstanta inisialisasi reader (pola proven dari SectorAuthProbe) ──

    private const val OPEN_MODE = "AUSB"
    private const val READER_PATH = "257b:a001:bulk:bulk"
    private const val OPEN_RETRY = 3
    private const val OPEN_RETRY_DELAY_MS = 500L
    private const val CARD_POLL_TIMEOUT_MS = 8000L
    private const val CARD_POLL_INTERVAL_MS = 200L
    private const val SELECT_RETRY = 3
    private const val SELECT_RETRY_DELAY_MS = 200L

    // ── Entry point ────────────────────────────────────────────────────────

    fun run(context: Context) {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "$P: probe sudah berjalan — abaikan")
            return
        }
        try {
            runInner(context)
        } catch (t: Throwable) {
            Log.e(TAG, "$P: probe ERROR: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            running.set(false)
            Log.i(TAG, "$P: probe selesai")
        }
    }

    private fun runInner(context: Context) {
        // ── 0) Guard double-open ───────────────────────────────────────
        //
        // ⛔ Kalau engine ticketing MDD sudah aktif di proses ini, reader sudah
        // ter-open. Membuka reader kedua = chaos (pernah jadi crash native).
        if (UsbReaderProvider.engineActive) {
            Log.w(
                TAG,
                "$P: PROBE dilewati: engine ticketing sudah aktif di proses ini (double open berbahaya)",
            )
            return
        }

        // ── 1) Init native + buka reader (jalur pure DECARD) ───────────
        //
        // ⚠️ Tanpa `loadLibrary()` pustaka native tidak termuat ⇒
        // "No implementation found for … BasicOper.dc_card_n_hex(int)".
        val loaded = runCatching { BasicOper.loadLibrary() }.getOrDefault(false)
        Log.i(TAG, "$P: loadLibrary(dc_mobile_mate) = $loaded")
        if (!loaded) {
            Log.e(TAG, "$P: PROBE GAGAL: library native tidak termuat")
            return
        }
        runCatching { BasicOper.dc_setLanguageEnv(1) }

        val openResult = openReader(context)
        if (openResult <= 0) {
            Log.e(TAG, "$P: PROBE GAGAL: reader tidak bisa dibuka (dc_open=$openResult) — path=$READER_PATH")
            return
        }
        Log.i(TAG, "$P: READER TERBUKA: mode=$OPEN_MODE path=$READER_PATH")

        // ── 2) Cari kartu ──────────────────────────────────────────────
        val uid = pollForCard()
        if (uid == null) {
            Log.w(TAG, "$P: TIDAK ADA KARTU di reader — letakkan kartu di reader lalu ulangi broadcast")
            return
        }

        // ── 3) Auth sektor 3 dengan key A (FF×6) ───────────────────────
        //
        // ⭐ Key index = nomor sektor (bukan nomor blok) — kontrak vendor.
        if (!authenticate(DecardSectorAuth.KEY_TYPE_A, KEY_INDEX, KEY_A_FF6)) {
            Log.w(TAG, "$P: auth key A (FF×6) sektor $SECTOR GAGAL — probe berhenti")
            return
        }
        Log.i(TAG, "$P: auth key A (FF×6) sektor $SECTOR = LOLOS")

        // ── 4) Baca trailer sektor 3 (blok 15) → access bits ───────────
        val trailer = readBlockBytes(BLOCK_TRAILER)
        if (trailer == null) {
            Log.w(
                TAG,
                "$P: trailer sektor $SECTOR (blok $BLOCK_TRAILER) GAGAL dibaca — " +
                    "access bits tidak bisa di-decode, langkah write DILEWATI",
            )
            return
        }
        logTrailer(trailer)
        logAccessDecoding(trailer)

        // ── 5) Baca blok 12 (isi asli, dipakai sebagai write no-op) ────
        val block12 = readBlockBytes(BLOCK_12)
        if (block12 == null) {
            Log.w(TAG, "$P: blok $BLOCK_12 tidak terbaca — tidak ada write no-op yang bisa dilakukan")
            return
        }

        // ── 6) Uji write ────────────────────────────────────────────────
        val writeNeedsKeyB = !MifareAccessBits.allowsWriteWithKeyA(trailer, 0)
        Log.i(
            TAG,
            "$P: kesimpulan access bits — write blok $BLOCK_12 dengan key A = " +
                if (writeNeedsKeyB) "DILARANG (butuh key B)" else "DIIZINKAN (key A sah)",
        )

        if (!writeNeedsKeyB) {
            // Akses bits mengizinkan write dengan key A ⇒ uji no-op dengan key A
            // (kita sudah ter-auth key A). Byte identik ⇒ isi kartu tidak berubah.
            Log.i(TAG, "$P: write dengan key A = dicoba (no-op byte-identik)")
            noOpWrite(block12, DecardSectorAuth.KEY_TYPE_A, KEY_A_FF6)
        }

        // ⭐⭐⭐ Regardless of the access-bits decode, ALSO try key B from the
        // trailer. The decode itself may be wrong, and the venue card has a
        // personalised key B (sweep: keyType B + FF×6 fails on EVERY sector).
        val keyB = findWorkingKeyB(trailer)
        if (keyB == null) {
            Log.w(
                TAG,
                "$P: write dengan key B = GAGAL — tidak ada kandidat key B dari trailer " +
                    "yang berhasil auth (isi trailer tidak bisa dibaca atau key B bukan pola umum)",
            )
            return
        }
        Log.i(TAG, "$P: auth key B sektor $SECTOR = LOLOS")
        noOpWrite(block12, DecardSectorAuth.KEY_TYPE_B, keyB)
    }

    // ── Laporan ────────────────────────────────────────────────────────────

    /**
     * Cetak trailer dengan byte kunci **disembunyikan**.
     *
     * Layout trailer MIFARE Classic (NXP MF1ICxx §8.1.4):
     * `key A (4 byte, 0..3) | access bits (3 byte, 4..6) | reserved (7) |
     *  reserved (8..11) | key B (4 byte, 12..15)`.
     *
     * Byte 8..15 disembunyikan ⇒ menutupi kemungkinan letak key B di 10..15.
     */
    private fun logTrailer(trailer: ByteArray) {
        // Byte 0..3 = key A dan byte 8..15 = key B (posisi 12..15, atau 10..15
        // pada varian layout) ⇒ disembunyikan. Yang dicetak hanya access bits.
        val head = "XXXXXXXX"
        val access = ByteArray(3) { trailer[4 + it] }.toHex()
        val reserved = "%02X".format(trailer[7])
        val hidden = "XXXXXXXXXXXXXXXX"
        Log.i(TAG, "$P: trailer sektor $SECTOR = $head$access$reserved$hidden")
        Log.i(TAG, "$P: byte access (trailer[4..6]) = $access")
        Log.i(TAG, "$P: byte reserved (trailer[7]) = $reserved")
    }

    /**
     * Cetak interpretasi access bits untuk blok 12/13/14/15 (blok 0..3 sektor 3).
     */
    private fun logAccessDecoding(trailer: ByteArray) {
        for (blockInSector in 0..3) {
            val absoluteBlock = SECTOR * 4 + blockInSector
            val label = if (absoluteBlock == BLOCK_TRAILER) {
                "$absoluteBlock (trailer)"
            } else {
                "$absoluteBlock"
            }
            Log.i(
                TAG,
                "$P: interpretasi blok$label = " + MifareAccessBits.describe(trailer, blockInSector),
            )
        }
    }

    // ── Tulis no-op ────────────────────────────────────────────────────────

    /**
     * Tulis blok 12 dengan **isi byte-identik** dengan yang dibaca, memakai
     * keyType yang diberikan, lalu baca ulang untuk verifikasi.
     *
     * ⛔ Guard trailer: blok trailer (15/31/47/63) **tidak pernah** ditulis —
     * menulis trailer menghapus kunci kartu dan merusak kartu venue.
     */
    private fun noOpWrite(block12: ByteArray, keyType: Int, key: ByteArray? = null) {
        if (BLOCK_12 in MifareLayout.TRAILER_BLOCKS) {
            Log.e(TAG, "$P: menolak menulis trailer — blok $BLOCK_12 ada di TRAILER_BLOCKS")
            return
        }
        if (!MifareLayout.isWritableValueBlock(BLOCK_12)) {
            Log.e(TAG, "$P: menolak menulis blok $BLOCK_12 — bukan value block yang boleh ditulis")
            return
        }
        // ⭐ Auth ulang dengan key yang mau dipakai untuk write (write butuh
        // key yang sesuai hak akses blok tersebut).
        if (key != null) {
            if (!authenticate(keyType, KEY_INDEX, key)) {
                Log.w(TAG, "$P: auth ulang sebelum write GAGAL (keyType=$keyType)")
                return
            }
            Log.i(TAG, "$P: auth ulang sebelum write = LOLOS (keyType=$keyType)")
        }
        val hex = block12.toHex()
        val raw = runCatching { BasicOper.dc_write_hex(BLOCK_12, hex) }.getOrElse {
            Log.e(TAG, "$P: write dengan key B = GAGAL — dc_write_hex error ${it.message}")
            return
        }
        val status = raw.substringBefore('|').take(4)
        val ok = raw.startsWith("0000")
        val label = if (keyType == DecardSectorAuth.KEY_TYPE_B) "key B" else "key A"
        val verdict = if (ok) "OK (status=$status)" else "GAGAL (status=$status)"
        Log.i(TAG, "$P: write dengan $label = $verdict")
        Log.i(TAG, "$P: write no-op blok $BLOCK_12 dengan $label (byte-identik) = $verdict")
        if (!ok) return

        // Verifikasi: isi blok harus identik sebelum & sesudah write.
        val after = readBlockBytes(BLOCK_12)
        if (after == null) {
            Log.w(TAG, "$P: verifikasi write = GAGAL — blok $BLOCK_12 tidak bisa dibaca ulang")
            return
        }
        val identical = after.contentEquals(block12)
        Log.i(
            TAG,
            "$P: verifikasi write = " + if (identical) {
                "OK — isi blok $BLOCK_12 identik sebelum & sesudah (no-op)"
            } else {
                "PERBEDAAN — isi blok $BLOCK_12 berubah (reported)"
            },
        )
    }

    // ── Cari key B ────────────────────────────────────────────────────────

    /**
     * Coba autentikasi sektor 3 dengan key B hasil kandidat dari byte trailer.
     *
     * Key B MIFARE Classic = 6 byte, tapi **hanya 4 byte** yang disimpan di
     * trailer (byte 12..15). Dua byte sisanya tidak disimpan di kartu ⇒
     * dicoba kombinasi yang umum: `FF FF` (default MIFARE Classic) dan `00 00`,
     * ditambah varian "6 byte utuh di trailer[10..15]".
     *
     * ⭐ Nilai key **tidak pernah** dicetak — hanya status.
     *
     * @return key B yang berhasil auth, atau null.
     */
    private fun findWorkingKeyB(trailer: ByteArray): ByteArray? {
        val candidates = buildList {
            val kb4 = ByteArray(4) { trailer[12 + it] }
            add(kb4 + byteArrayOf(0xFF.toByte(), 0xFF.toByte()) to "4 byte tersimpan + FF FF")
            add(kb4 + byteArrayOf(0x00, 0x00) to "4 byte tersimpan + 00 00")
            add(ByteArray(6) { trailer[10 + it] } to "6 byte utuh di trailer[10..15]")
        }
        candidates.forEachIndexed { index, (key, label) ->
            ensureCardSelected()
            if (authenticate(DecardSectorAuth.KEY_TYPE_B, KEY_INDEX, key)) {
                Log.i(TAG, "$P: kandidat key B #$index ($label) = LOLOS")
                return key
            }
            Log.i(TAG, "$P: kandidat key B #$index ($label) = GAGAL")
        }
        return null
    }

    // ── Helper native ─────────────────────────────────────────────────────

    /** Auth satu sektor; `keyIndex` = nomor sektor (kontrak vendor). */
    private fun authenticate(keyType: Int, keyIndex: Int, key: ByteArray): Boolean {
        val hex = key.toHex()
        val loaded = runCatching { BasicOper.dc_load_key_hex(keyType, keyIndex, hex) }.getOrElse {
            Log.w(TAG, "$P: dc_load_key_hex error ${it.message}")
            return false
        }
        if (!loaded.startsWith("0000")) {
            Log.w(TAG, "$P: dc_load_key_hex ditolak status=${loaded.take(4)}")
            runCatching { BasicOper.dc_halt() }
            return false
        }
        val authed = runCatching {
            BasicOper.dc_authentication(keyType, keyIndex).startsWith("0000")
        }.getOrElse {
            Log.w(TAG, "$P: dc_authentication error ${it.message}")
            false
        }
        if (!authed) {
            // Auth gagal ⇒ kartu keluar dari state *selected* ⇒ re-select dulu.
            runCatching { BasicOper.dc_halt() }
        }
        return authed
    }

    /** Baca satu blok; null kalau gagal / payload bukan 16 byte. */
    private fun readBlockBytes(block: Int): ByteArray? {
        val raw = runCatching { BasicOper.dc_read_hex(block) }.getOrElse {
            Log.e(TAG, "$P: dc_read_hex($block) error ${it.message}")
            return null
        }
        val status = raw.substringBefore('|').take(4)
        val hex = raw.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        if (!raw.startsWith("0000") || hex.length < 32) {
            Log.w(TAG, "$P: dc_read_hex blok $block GAGAL (status=$status)")
            return null
        }
        Log.i(TAG, "$P: dc_read_hex blok $block status=$status")
        val payload = hex.takeLast(32)
        return ByteArray(16) { i ->
            payload.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    /** Buka reader (retry, `break` supaya tidak open berulang). */
    private fun openReader(context: Context): Int {
        var result = 0
        for (attempt in 1..OPEN_RETRY) {
            result = runCatching { BasicOper.dc_open(OPEN_MODE, context, READER_PATH, 0) }
                .getOrElse { 0 }
            Log.i(TAG, "$P: dc_open($OPEN_MODE, path=$READER_PATH) = $result (percobaan $attempt)")
            if (result > 0) break
            if (attempt < OPEN_RETRY) Thread.sleep(OPEN_RETRY_DELAY_MS)
        }
        return result
    }

    /** Cari kartu: `dc_reset` → `dc_config_card(0)` → polling `dc_card_n_hex(1)`. */
    private fun pollForCard(): String? {
        runCatching { BasicOper.dc_reset() }
        runCatching { BasicOper.dc_config_card(0) }
        val deadline = System.currentTimeMillis() + CARD_POLL_TIMEOUT_MS
        var lastStatus: String? = null
        while (System.currentTimeMillis() < deadline) {
            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse {
                Log.e(TAG, "$P: dc_card_n_hex error ${it.message}")
                return null
            }
            val status = raw.substringBefore('|')
            val uid = raw.substringAfter('|', "").trim()
            if (status != lastStatus) {
                lastStatus = status
                Log.i(TAG, "$P: dc_card_n_hex status=$status")
            }
            if (status.startsWith("0000")) {
                Log.i(TAG, "$P: KARTU TERDETEKSI uid=${if (uid.isEmpty()) "(kosong)" else uid}")
                return uid
            }
            Thread.sleep(CARD_POLL_INTERVAL_MS)
        }
        return null
    }

    /** Pastikan kartu masih *selected* (auth gagal memanggil `dc_halt()`). */
    private fun ensureCardSelected(): Boolean {
        for (attempt in 1..SELECT_RETRY) {
            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return false }
            if (raw.substringBefore('|').startsWith("0000")) return true
            if (attempt < SELECT_RETRY) Thread.sleep(SELECT_RETRY_DELAY_MS)
        }
        runCatching { BasicOper.dc_config_card(0) }
        val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return false }
        return raw.substringBefore('|').startsWith("0000")
    }

    /** Byte array → hex huruf besar (tanpa pemisah). */
    private fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it) }
}

/**
 * ⭐⭐⭐ Decoder access bits MIFARE Classic — **fungsi murni**, tanpa Android
 * dan tanpa perangkat ⇒ bisa di-unit-test.
 *
 * ⭐⭐⭐ SUMBER & LAYOUT TRAILER (NXP MF1ICxx / ISO 14443-3 Type A)
 * ---------------------------------------------------------------
 * Trailer sektor = 16 byte:
 *
 * ```
 * byte 0..3   : Key A   (4 dari 6 byte kunci yang disimpan di kartu)
 * byte 4..6   : ACCESS BITS (3 byte)
 * byte 7      : reserved (GPD)
 * byte 8..11  : reserved (GPD)
 * byte 12..15 : Key B   (4 dari 6 byte kunci yang disimpan di kartu)
 * ```
 *
 * Posisi bit access bits per blok (bit7 = MSB, `b4` = byte 4):
 *
 * | Blok (dalam sektor) | C1 | C2 | C3 |
 * |:--|:--|:--|:--|
 * | 0 | b4.bit7 | b4.bit6 | b4.bit5 |
 * | 1 | b4.bit4 | b4.bit3 | b4.bit2 |
 * | 2 | b4.bit1 | b4.bit0 | b5.bit7 |
 * | 3 | b5.bit6 | b5.bit5 | b5.bit4 |
 *
 * Tabel aturan akses (NXP MF1ICxx §8.1.4):
 *
 * | C1 C2 C3 | Blok 0 | Blok 1/2/3 |
 * |:--|:--|:--|
 * | 0 0 0 | read A\|B, write A\|B, incr A\|B, decr A\|B | sama |
 * | 0 1 0 | read A\|B, **write B**, incr A\|B, decr A\|B | (tidak berlaku) |
 * | 1 0 0 | read A\|B, **write B**, incr B, decr B | read A\|B, **write B**, incr B, decr B |
 * | 1 1 1 | read B, **write B**, incr B, decr B | sama |
 *
 * ⇒ **Write dengan key A hanya boleh kalau C1/C2/C3 = 000.**
 */
object MifareAccessBits {

    /** Jumlah byte trailer. */
    const val TRAILER_SIZE = 16

    /** Offset byte access bits di trailer (3 byte: 4, 5, 6). */
    const val ACCESS_BITS_OFFSET = 4

    /** Offset key B di trailer (4 byte tersimpan: 12..15). */
    const val KEY_B_OFFSET = 12

    /** Aturan akses satu blok. */
    data class Rule(val read: String, val write: String, val increment: String, val decrement: String)

    /** Aturan untuk blok pertama sektor (blok 0 ⇒ blok 12 pada sektor 3). */
    private val FIRST_BLOCK_RULES = mapOf(
        "000" to Rule("A|B", "A|B", "A|B", "A|B"),
        "010" to Rule("A|B", "B", "A|B", "A|B"),
        "100" to Rule("A|B", "B", "B", "B"),
        "111" to Rule("B", "B", "B", "B"),
    )

    /** Aturan untuk blok 1, 2, 3 (blok 13, 14, 15 pada sektor 3). */
    private val OTHER_BLOCK_RULES = mapOf(
        "000" to Rule("A|B", "A|B", "A|B", "A|B"),
        "100" to Rule("A|B", "B", "B", "B"),
        "111" to Rule("B", "B", "B", "B"),
    )

    /** Nilai C1/C2/C3 sebuah blok. */
    data class Access(val c1: Boolean, val c2: Boolean, val c3: Boolean) {
        /** Pola 3 bit, mis. "100". */
        val pattern: String
            get() = (if (c1) "1" else "0") + (if (c2) "1" else "0") + (if (c3) "1" else "0")
    }

    /** True kalau [trailer] panjangnya cukup (16 byte). */
    fun isValidTrailer(trailer: ByteArray): Boolean = trailer.size >= TRAILER_SIZE

    /** 3 byte access bits (trailer[4..6]) sebagai hex. */
    fun accessBitsHex(trailer: ByteArray): String {
        require(isValidTrailer(trailer)) { "trailer harus 16 byte" }
        return (0 until 3).joinToString("") { "%02X".format(trailer[ACCESS_BITS_OFFSET + it].toInt() and 0xFF) }
    }

    /**
     * C1/C2/C3 sebuah blok (0..3 dalam satu sektor).
     */
    fun access(trailer: ByteArray, blockInSector: Int): Access {
        require(isValidTrailer(trailer)) { "trailer harus 16 byte" }
        require(blockInSector in 0..3) { "blockInSector harus 0..3" }
        val b4 = trailer[4].toInt() and 0xFF
        val b5 = trailer[5].toInt() and 0xFF
        return when (blockInSector) {
            0 -> Access(bit(b4, 0x80), bit(b4, 0x40), bit(b4, 0x20))
            1 -> Access(bit(b4, 0x10), bit(b4, 0x08), bit(b4, 0x04))
            2 -> Access(bit(b4, 0x02), bit(b4, 0x01), bit(b5, 0x80))
            else -> Access(bit(b5, 0x40), bit(b5, 0x20), bit(b5, 0x10))
        }
    }

    /** Aturan akses sebuah blok, null kalau polanya di luar tabel. */
    fun rule(trailer: ByteArray, blockInSector: Int): Rule? {
        val table = if (blockInSector == 0) FIRST_BLOCK_RULES else OTHER_BLOCK_RULES
        return table[access(trailer, blockInSector).pattern]
    }

    /** True kalau write dengan **key A** diizinkan untuk blok tersebut. */
    fun allowsWriteWithKeyA(trailer: ByteArray, blockInSector: Int): Boolean =
        rule(trailer, blockInSector)?.write == "A|B"

    /** True kalau write dengan **key B** diizinkan untuk blok tersebut. */
    fun allowsWriteWithKeyB(trailer: ByteArray, blockInSector: Int): Boolean {
        val w = rule(trailer, blockInSector)?.write ?: return false
        return w == "B" || w == "A|B"
    }

    /** True kalau read dengan key A diizinkan (blok trailer termasuk). */
    fun allowsReadWithKeyA(trailer: ByteArray, blockInSector: Int): Boolean {
        val r = rule(trailer, blockInSector)?.read ?: return false
        return r == "A|B"
    }

    /** Deskripsi satu blok, mis. "C1=1 C2=0 C3=0 → read A|B, write B, incr B, decr B". */
    fun describe(trailer: ByteArray, blockInSector: Int): String {
        val a = access(trailer, blockInSector)
        val r = rule(trailer, blockInSector)
            ?: return "C1=${bitText(a.c1)} C2=${bitText(a.c2)} C3=${bitText(a.c3)} " +
                "→ pola di luar tabel standar (tidak terdefinisi)"
        return "C1=${bitText(a.c1)} C2=${bitText(a.c2)} C3=${bitText(a.c3)} " +
            "→ read ${r.read}, write ${r.write}, incr ${r.increment}, decr ${r.decrement}"
    }

    private fun bit(value: Int, mask: Int): Boolean = (value and mask) != 0

    private fun bitText(value: Boolean): String = if (value) "1" else "0"
}
