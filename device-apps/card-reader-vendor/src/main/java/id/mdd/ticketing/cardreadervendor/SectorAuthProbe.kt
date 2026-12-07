package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE AUTENTIKASI SEKTOR — diagnostik **decisive** (Sesi C Tahap 2B).
 *
 * ⭐⭐⭐ PERTANYAAN YANG DIJAWAB PROBE INI
 * --------------------------------------
 * Gejala lapangan (4 Des 2026): "klik daftarkan → notif Gagal", lalu
 * "transaksi berikutnya → reader tidak bisa baca kartu lagi".
 *
 * Dua hipotesis yang belum bisa dibedakan tanpa probe:
 *
 * | # | Hipotesis                                                | Prediksi probe |
 * |:--|:---------------------------------------------------------|:---------------|
 * | H1 | Kunci sektor 3 kartu **bukan** `static_key2` (kartu blank/personalisasi belum) | auth `static_key2` GAGAL, auth factory `FF×6` BERHASIL |
 * | H2 | Kunci sektor 3 **benar** `static_key2`, tapi auth/read bocor | kedua auth BERHASIL, tapi `dc_read_hex` GAGAL / isi bukan `0xFF` |
 *
 * Probe ini membedakannya dalam **1 kali jalan** — tanpa perlu tebakan.
 *
 * ⭐⭐⭐ YANG DIJALANKAN
 * -------------------
 * 0. Guard double-open: kalau engine ticketing sudah aktif di proses ini,
 *    probe **dilewati** (membuka reader kedua = berbahaya).
 * 1. Init jalur **pure DECARD**: `BasicOper.loadLibrary()` →
 *    `dc_setLanguageEnv(1)` → `dc_open("AUSB", …, "257b:a001:bulk:bulk", 0)`.
 *    ⚠️ Tanpa `loadLibrary()` pustaka native tidak termuat ⇒
 *    "No implementation found for … BasicOper.dc_card_n_hex(int)".
 *    Lalu `dc_reset` → `dc_config_card(0)` → polling `dc_card_n_hex(1)` — cari kartu.
 * 2. Autentikasi sektor 3 (blok value block utama) dengan **dua** kunci:
 *    a. `static_key2` (kunci venue, dari `libloket-lib.so`);
 *    b. factory default MIFARE `FF FF FF FF FF FF`.
 *    → kunci yang BERHASIL menunjukkan sifat kartu.
 * 3. Sapuan factory key `FF*6` untuk **semua** sektor 0..15 × keyType A/B;
 *    sektor yang LOLOS langsung dibaca blok 12-nya.
 * 4. Kalau ada yang berhasil → `dc_read_hex(12)` dan laporkan klasifikasi isi
 *    (jumlah byte `0xFF`, apakah MAC valid).
 *
 * ⭐⭐⭐ KEAMANAN
 * ------------
 * - **Nilai kunci tidak pernah dicetak** — hanya status OK/GAGAL.
 * - **Tidak menulis apa pun ke kartu.** Probe ini read-only ⇒ kartu
 *   circulating tidak mungkin rusak karena probe.
 * - Setelah auth gagal → `dc_halt()` supaya reader tidak tertinggal di
 *   state *selected*.
 *
 * Pemicu (via ADB):
 * ```bash
 * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.SECTOR_AUTH_PROBE
 * ```
 */
object SectorAuthProbe {

    private const val TAG = "SectorAuthProbe"

    /** Anti-probe-ganda. */
    private val running = AtomicBoolean(false)

    /** Broadcast receiver pemicu on-demand dari ADB. */
    class ProbeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Thread { run(context) }.start()
        }
    }

    /** Kunci factory default MIFARE Classic (kartu yang belum dipersonalisasi). */
    private val FACTORY_KEY = ByteArray(6) { 0xFF.toByte() }

    /** Jumlah percobaan baca blok setelah autentikasi. */
    private const val READ_RETRY = 3

    // ── Konstanta inisialisasi reader (jalur pure DECARD, tanpa engine ticketing) ──

    /** Mode `dc_open` untuk reader USB DECARD. */
    private const val OPEN_MODE = "AUSB"

    /** Path USB reader: "VID:PID:endpointIn:endpointOut" (hex, tanpa 0x). */
    private const val READER_PATH = "257b:a001:bulk:bulk"

    /** Jumlah percobaan `dc_open`. */
    private const val OPEN_RETRY = 3

    /** Jeda antar percobaan `dc_open` (ms). */
    private const val OPEN_RETRY_DELAY_MS = 500L

    /** Batas waktu mencari kartu (ms). */
    private const val CARD_POLL_TIMEOUT_MS = 8000L

    /** Jeda antar polling kartu (ms). */
    private const val CARD_POLL_INTERVAL_MS = 200L

    /** Jumlah percobaan re-select kartu sebelum autentikasi. */
    private const val SELECT_RETRY = 3

    /** Jeda antar percobaan re-select kartu (ms). */
    private const val SELECT_RETRY_DELAY_MS = 200L

    /** Blok value block utama (milik sektor 3). */
    private const val BLOCK_12 = 12

    fun run(context: Context) {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "probe sudah berjalan — abaikan")
            return
        }
        try {
            runInner(context)
        } catch (t: Throwable) {
            Log.e(TAG, "probe ERROR: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            running.set(false)
            Log.i(TAG, "probe selesai")
        }
    }

    private fun runInner(context: Context) {
        // ── 0) Guard double-open ───────────────────────────────────
        //
        // ⛔ Kalau engine ticketing MDD sudah aktif di proses ini, reader sudah
        // ter-open. Membuka reader kedua = chaos (dan pernah jadi crash native).
        if (UsbReaderProvider.engineActive) {
            Log.w(TAG, "PROBE dilewati: engine ticketing sudah aktif di proses ini (double open berbahaya)")
            return
        }

        // ── 1) Init native + buka reader (jalur pure DECARD) ───────
        //
        // ⚠️ `BasicOper` TIDAK punya static initializer ⇒ `libdc_mobile_mate.so`
        // baru termuat kalau `loadLibrary()` dipanggil eksplisit. Tanpa itu:
        // "No implementation found for ... BasicOper.dc_card_n_hex(int)".
        //
        // ⛔ Probe ini TIDAK boleh membuat `MddNativeEngine`/`mddMoneyLib`/
        // `nativeLib` (memicu SIGABRT kalau method ID native NULL). Hanya
        // `BasicOper.*` — sama seperti `CardProbe`.
        val loaded = runCatching { BasicOper.loadLibrary() }.getOrDefault(false)
        Log.i(TAG, "loadLibrary(dc_mobile_mate) = $loaded")
        if (!loaded) {
            Log.e(TAG, "PROBE GAGAL: library native tidak termuat")
            return
        }
        runCatching { BasicOper.dc_setLanguageEnv(1) }

        val openResult = openReader(context)
        if (openResult <= 0) {
            Log.e(TAG, "PROBE GAGAL: reader tidak bisa dibuka (dc_open=$openResult) — path=$READER_PATH")
            return
        }
        Log.i(TAG, "READER TERBUKA: mode=$OPEN_MODE path=$READER_PATH")

        // ── 2) Cari kartu ─────────────────────────────────────────
        val uid = pollForCard()
        if (uid == null) {
            Log.w(TAG, "TIDAK ADA KARTU di reader — letakkan kartu di reader lalu ulangi broadcast")
            return
        }

        // ── 2) Ambil kunci venue ──────────────────────────────────
        val extracted = try {
            SectorKeyProvider.loadFromApk(context)
        } catch (e: Exception) {
            Log.e(TAG, "probe: gagal baca kunci venue: ${e.message}")
            null
        }
        val venueKey: ByteArray? = extracted?.key2
        val venueKey2OrNull: ByteArray? = extracted?.key2
        if (venueKey == null) {
            Log.w(TAG, "probe: kunci venue tidak terbaca — hanya mencoba factory key")
        }

        // ── 2b) MATRIKS SEKTOR × KUNCI ────────────────────────────
        //
        // Tujuan: membedakan dua kemungkinan:
        //  (a) kunci sektor 3 = kunci **per-kartu** (diturunkan dari key
        //      ceremony vendor) ⇒ semua auth gagal;
        //  (b) ekstraksi/pemetaan kunci kita salah ⇒ sektor 0 (atau 1/2)
        //      juga gagal, padahal kunci itu seharusnya benar.
        //
        // Matriks ini read-only dan tidak menulis apa pun ke kartu.
        val venueKey1: ByteArray? = try {
            SectorKeyProvider.loadFromApk(context).key1
        } catch (e: Exception) {
            Log.e(TAG, "probe: gagal baca kunci venue #1: ${e.message}")
            null
        }
        if (venueKey1 != null) {
            val matrix = listOf(
                0 to venueKey1,
                1 to venueKey2OrNull,
                2 to venueKey2OrNull,
                3 to venueKey2OrNull,
            )
            matrix.forEach { (sec, key) ->
                if (key != null) {
                    val ok = tryAuth(key, sec, "sektor$sec")
                    Log.i(TAG, "MATRIKS: sektor $sec -> $ok")
                }
            }
        }

        // ── 2c) SAPUAN MENYELURUH (empiris) ───────────────────────
        //
        // Hipotesis yang masih hidup: mungkin `dc_authentication(keyType,
        // keyIndex)` memakai indeks yang **BERBEDA** dari `blok >> 2`
        // (mis. nomor blok, atau nomor slot kunci), atau keyType 4 (key B)
        // yang benar. Driver vendor `dcard_d8_nDriver.m1Auth` adalah satu-
        // satunya referensi dan memakai `b >> 2` — tapi jalur native vendor
        // (libnative-lib.so) bisa saja mengirim `b` berbeda.
        //
        // Sapuan ini read-only: hanya mencoba autentikasi, tidak menulis.
        if (extracted != null) {
            val k1 = extracted.key1
            val k2 = extracted.key2
            var ditemukan = false
            for (keyType in intArrayOf(0, 4)) {
                for (idx in 0..15) {
                    for ((label, key) in listOf("key1" to k1, "key2" to k2)) {
                        if (ditemukan) break
                        val ok = tryAuthWith(keyType, idx, key, "sweep kt=$keyType idx=$idx $label")
                        if (ok) {
                            ditemukan = true
                            Log.w(TAG, "SAPAUAN: BERHASIL — keyType=$keyType keyIndex=$idx kunci=$label")
                        }
                    }
                }
            }
            if (!ditemukan) {
                Log.w(TAG, "SAPAUAN: TIDAK ADA satu pun kombinasi (keyType 0/4 x idx 0-15 x key1/key2) yang cocok")
            }
        }

        // ── 2d) SAPUAN FACTORY KEY (FF*6) — SEMUA SEKTOR ───────────
        //
        // Hipotesis H1: kartu belum dipersonalisasi ⇒ kunci sektornya masih
        // factory default MIFARE `FF FF FF FF FF FF`. Sapuan ini menguji
        // **semua** sektor 0..15 × keyType A(0)/B(4) supaya leader tahu
        // sektor mana yang masih terbuka.
        //
        // ⚠️ Auth gagal ⇒ `dc_halt()` ⇒ kartu tidak lagi *selected*.
        //    Karena itu tiap percobaan didahului re-select kartu.
        val ff6Hits = mutableListOf<Pair<Int, Int>>()
        for (sector in 0 until MifareSectorLayout.SECTOR_COUNT) {
            for (keyType in intArrayOf(DecardSectorAuth.KEY_TYPE_A, DecardSectorAuth.KEY_TYPE_B)) {
                ensureCardSelected()
                val ok = tryAuthWith(keyType, sector, FACTORY_KEY, "ff6 sektor=$sector keyType=$keyType")
                if (ok) {
                    ff6Hits += sector to keyType
                    Log.w(TAG, "SWEEP-FF6: sektor=$sector keyType=$keyType -> LOLOS  ⭐")
                } else {
                    Log.i(TAG, "SWEEP-FF6: sektor=$sector keyType=$keyType -> GAGAL")
                }
            }
        }
        if (ff6Hits.isEmpty()) {
            Log.i(TAG, "SWEEP-FF6: RINGKASAN — sektor yang LOLOS: (kosong = tidak ada)")
        } else {
            val ringkas = ff6Hits.joinToString(", ") { "sektor=${it.first}/keyType=${it.second}" }
            Log.w(TAG, "SWEEP-FF6: RINGKASAN — sektor yang LOLOS: $ringkas")
            // Auth LOLOS ⇒ baca blok 12 (value block utama) untuk sektor itu.
            ff6Hits.forEach { (hitSector, hitKeyType) -> readBlock12(hitSector, hitKeyType) }
        }

        // ── 3) Autentikasi sektor 3 — coba kunci venue dulu ──────
        ensureCardSelected()
        val sector = 3
        val block = 12

        // ⭐⭐⭐ PENTING: kalau auth dengan kunci venue SUDAH berhasil,
        // JANGAN mencoba kunci lain — percobaan auth yang gagal memanggil
        // `dc_halt()` dan **mematikan** auth yang baru berhasil
        // (bug probe versi pertama, 4 Des 2026).
        var authed: String? = null
        if (venueKey != null && tryAuth(venueKey, sector, "static_key2")) {
            Log.i(TAG, "probe: KARTU TERRESPERSIALISASI — kunci venue (static_key2) COCOK")
            authed = "static_key2"
        } else {
            Log.i(
                TAG,
                "probe: kunci venue (static_key2) TIDAK cocok — mencoba factory default FF*6",
            )
            if (tryAuth(FACTORY_KEY, sector, "factory FF*6")) {
                Log.i(TAG, "probe: KARTU BLANK/BELUM TERRESPERSIALISASI — factory FF*6 yang cocok")
                authed = "factory"
            } else {
                Log.w(TAG, "probe: TIDAK ADA kunci yang cocok — kartu memakai kunci lain / rusak")
            }
        }

        if (authed == null) return

        // ── 4) Baca blok 12 (dengan retry — poller app bisa menyela) ──
        var payload = ""
        var readStatus = ""
        for (attempt in 1..READ_RETRY) {
            val read = runCatching { BasicOper.dc_read_hex(block) }.getOrElse {
                Log.e(TAG, "probe: dc_read_hex error ${it.message}")
                ""
            }
            readStatus = read.substringBefore('|').take(4)
            val hex = read.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
            if (read.startsWith("0000") && hex.length >= 32) {
                payload = hex.takeLast(32)
                break
            }
            Log.w(TAG, "probe: percobaan baca #$attempt gagal (status=$readStatus) — ulangi")
            runCatching { BasicOper.dc_halt() }
            if (venueKey != null) tryAuth(venueKey, sector, "static_key2(retry)")
            if (venueKey == null || authed == "factory") tryAuth(FACTORY_KEY, sector, "factory(retry)")
            runCatching { BasicOper.dc_reset() }
            runCatching { BasicOper.dc_config_card(0) }
            runCatching { BasicOper.dc_card_n_hex(1) }
        }

        Log.i(TAG, "probe: dc_read_hex blok $block status=$readStatus")
        if (payload.length < 32) {
            Log.w(TAG, "probe: payload blok $block tidak terbaca")
            return
        }
        val bytes = ByteArray(16) { i ->
            payload.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        val ff = bytes.count { it == 0xFF.toByte() }
        val nol = bytes.count { it == 0.toByte() }
        val macOk = id.mdd.ticketing.shared.card.ValueBlockCrc.verify(bytes, block)
        Log.i(
            TAG,
            "probe: isi blok $block → ff=$ff/16 nol=$nol macValid=$macOk " +
                "(ff=16 berarti kartu kosong / blok belum pernah ditulis)",
        )
        // ⭐⭐⭐ DUMP HEX LENGKAP — satu-satunya cara membedakan format
        // value block:
        // - kartu kosong            → 32 char "FF"
        // - format KITA (CRC-32 4B) → macValid=true
        // - format VENDOR (3B MAC)  → macValid=false tapi isinya bukan 0xFF
        //
        // ⚠️ Isi value block (saldo/ATC/counter/MAC) BUKAN rahasia — tidak
        //    ada kunci di dalamnya. Kunci sektor tidak pernah dicetak.
        Log.i(TAG, "probe: RAW blok $block = $payload")
        // Ringkasan per-kandidat byte MAC, supaya bisa dibaca sekilas.
        val mac3 = payload.substring(24, 30)
        Log.i(TAG, "probe: kandidat MAC3 [12..14] = $mac3 | MAC4 [12..15] = ${payload.substring(24)}")
    }

    /**
     * Coba autentikasi dengan keyType & keyIndex eksplisit (untuk sapuan).
     */
    private fun tryAuthWith(keyType: Int, keyIndex: Int, key: ByteArray, label: String): Boolean {
        val hex = key.joinToString("") { "%02X".format(it) }
        val loaded = runCatching { BasicOper.dc_load_key_hex(keyType, keyIndex, hex) }
            .getOrElse { return false }
        if (!loaded.startsWith("0000")) return false
        val authed = runCatching {
            BasicOper.dc_authentication(keyType, keyIndex).startsWith("0000")
        }.getOrElse { false }
        if (!authed) runCatching { BasicOper.dc_halt() }
        return authed
    }

    /**
     * Coba autentikasi satu sektor dengan satu kunci.
     *
     * @return true kalau reader menerima (status `0000`).
     */
    private fun tryAuth(key: ByteArray, sector: Int, label: String): Boolean {
        val keyType = DecardSectorAuth.KEY_TYPE_A
        val keyIndex = DecardSectorAuth.keyIndexForSector(sector)
        val hex = key.joinToString("") { "%02X".format(it) }

        val loaded = runCatching { BasicOper.dc_load_key_hex(keyType, keyIndex, hex) }
            .getOrElse {
                Log.w(TAG, "probe: dc_load_key_hex ($label) error ${it.message}")
                return false
            }
        if (!loaded.startsWith("0000")) {
            Log.w(TAG, "probe: dc_load_key_hex ($label) ditolak status=${loaded.take(4)}")
            runCatching { BasicOper.dc_halt() }
            return false
        }

        val authed = runCatching {
            BasicOper.dc_authentication(keyType, keyIndex).startsWith("0000")
        }.getOrElse {
            Log.w(TAG, "probe: dc_authentication ($label) error ${it.message}")
            false
        }
        if (!authed) {
            // ⭐ Lepas kartu supaya reader tidak tertinggal di state *selected*.
            runCatching { BasicOper.dc_halt() }
        }
        return authed
    }

    /**
     * ⭐ Buka reader lewat `BasicOper.dc_open` (jalur pure DECARD).
     *
     * Retry sampai [OPEN_RETRY] kali dengan jeda [OPEN_RETRY_DELAY_MS].
     * ⚠️ `break` (bukan `return@repeat`) supaya `dc_open` tidak dipanggil
     * berulang pada reader yang sudah terbuka.
     *
     * @return hasil `dc_open` — >0 berarti reader terbuka.
     */
    private fun openReader(context: Context): Int {
        var result = 0
        for (attempt in 1..OPEN_RETRY) {
            result = runCatching { BasicOper.dc_open(OPEN_MODE, context, READER_PATH, 0) }
                .getOrElse { 0 }
            Log.i(TAG, "dc_open($OPEN_MODE, path=$READER_PATH) = $result (percobaan $attempt)")
            if (result > 0) break
            if (attempt < OPEN_RETRY) Thread.sleep(OPEN_RETRY_DELAY_MS)
        }
        return result
    }

    /**
     * ⭐ Cari kartu: `dc_reset` → `dc_config_card(0)` → polling
     * `dc_card_n_hex(1)` sampai kartu ketemu (maks [CARD_POLL_TIMEOUT_MS]).
     *
     * @return UID kartu, atau null kalau tidak ada kartu / error native.
     */
    private fun pollForCard(): String? {
        runCatching { BasicOper.dc_reset() }
        runCatching { BasicOper.dc_config_card(0) }
        val deadline = System.currentTimeMillis() + CARD_POLL_TIMEOUT_MS
        var lastStatus: String? = null
        while (System.currentTimeMillis() < deadline) {
            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse {
                Log.e(TAG, "probe GAGAL: dc_card_n_hex error ${it.message}")
                return null
            }
            val status = raw.substringBefore('|')
            val uid = raw.substringAfter('|', "").trim()
            // Log hanya saat status berubah — hammered logcat tidak berguna.
            if (status != lastStatus) {
                lastStatus = status
                Log.i(TAG, "probe: dc_card_n_hex status=$status")
            }
            if (status.startsWith("0000")) {
                Log.i(TAG, "probe: KARTU TERDETEKSI uid=${if (uid.isEmpty()) "(kosong)" else uid}")
                return uid
            }
            Thread.sleep(CARD_POLL_INTERVAL_MS)
        }
        return null
    }

    /**
     * ⭐ Pastikan kartu masih *selected*.
     *
     * Auth gagal memanggil `dc_halt()` ⇒ kartu keluar dari state *selected*,
     * sehingga percobaan auth berikutnya harus re-select dulu.
     */
    private fun ensureCardSelected(): Boolean {
        for (attempt in 1..SELECT_RETRY) {
            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return false }
            if (raw.substringBefore('|').startsWith("0000")) return true
            if (attempt < SELECT_RETRY) Thread.sleep(SELECT_RETRY_DELAY_MS)
        }
        // Kartu belum terdeteksi ⇒ konfigurasi ulang tipe kartu lalu coba lagi.
        runCatching { BasicOper.dc_config_card(0) }
        val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return false }
        return raw.substringBefore('|').startsWith("0000")
    }

    /**
     * ⭐ Baca + klasifikasi blok 12 setelah auth factory key LOLOS.
     *
     * Isi value block (saldo/ATC/counter/MAC) bukan rahasia ⇒ RAW hex boleh
     * dicetak. Kunci sektor **tidak pernah** dicetak.
     */
    private fun readBlock12(sector: Int, keyType: Int) {
        ensureCardSelected()
        val authed = tryAuthWith(keyType, sector, FACTORY_KEY, "ff6-baca sektor=$sector keyType=$keyType")
        if (!authed) {
            Log.w(TAG, "SWEEP-FF6: gagal re-auth sektor=$sector keyType=$keyType — blok $BLOCK_12 tidak dibaca")
            return
        }
        val read = runCatching { BasicOper.dc_read_hex(BLOCK_12) }.getOrElse {
            Log.e(TAG, "SWEEP-FF6: dc_read_hex error ${it.message}")
            return
        }
        val status = read.substringBefore('|').take(4)
        Log.i(TAG, "SWEEP-FF6: dc_read_hex blok $BLOCK_12 (sektor=$sector) status=$status")
        val hex = read.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        if (!read.startsWith("0000") || hex.length < 32) {
            Log.w(TAG, "SWEEP-FF6: blok $BLOCK_12 tidak terbaca (sektor=$sector)")
            return
        }
        val payload = hex.takeLast(32)
        val bytes = ByteArray(16) { i -> payload.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        val ff = bytes.count { it == 0xFF.toByte() }
        val nol = bytes.count { it == 0.toByte() }
        val macOk = id.mdd.ticketing.shared.card.ValueBlockCrc.verify(bytes, BLOCK_12)
        Log.i(TAG, "SWEEP-FF6: isi blok $BLOCK_12 (sektor=$sector) → ff=$ff/16 nol=$nol macValid=$macOk")
        Log.i(TAG, "SWEEP-FF6: RAW blok $BLOCK_12 (sektor=$sector) = $payload")
    }
}
