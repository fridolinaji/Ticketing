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
 * 1. `dc_reset` → `dc_config_card(0)` → `dc_card_n_hex(1)` — cari kartu.
 * 2. Autentikasi sektor 3 (blok value block utama) dengan **dua** kunci:
 *    a. `static_key2` (kunci venue, dari `libloket-lib.so`);
 *    b. factory default MIFARE `FF FF FF FF FF FF`.
 *    → kunci yang BERHASIL menunjukkan sifat kartu.
 * 3. Kalau ada yang berhasil → `dc_read_hex(12)` dan laporkan klasifikasi isi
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
        // ── 1) Cari kartu ─────────────────────────────────────────
        runCatching { BasicOper.dc_reset() }
        runCatching { BasicOper.dc_config_card(0) }
        val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse {
            Log.e(TAG, "probe GAGAL: dc_card_n_hex error ${it.message}")
            return
        }
        val status = raw.substringBefore('|')
        Log.i(TAG, "probe: dc_card_n_hex status=$status")
        if (!status.startsWith("0000")) {
            Log.w(TAG, "probe: TIDAK ADA KARTU (status=$status) — letakkan kartu di reader")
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

        // ── 3) Autentikasi sektor 3 — coba kunci venue dulu ──────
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
}
