package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File

/**
 * ⭐⭐⭐ PROBE WRITE KARTU STOCK — JALUR TULIS + SW EKSPLISIT (15 Des 2026, Fase 1).
 *
 * ❓ MASALAH YANG DIUJI
 * --------------------
 * Semua probe write sebelumnya memakai `BasicOper.dc_write_hex` dan SELALU
 * mengembalikan `FFFF` — tanpa SW kartu. Akibatnya tidak bisa dibedakan:
 *   (a) kartu menolak (access bits / auth), dari
 *   (b) jalur API/library yang salah.
 *
 * Bukti yang mengubah gambaran (dari source vendor, bukan asumsi):
 * - `dcard_d8_nDriver.m1WriteBlock` — jalur tulis NATIVE — memanggil
 *   `BasicOper.dc_write_hex` yang sama. Jadi native TIDAK memakai jalur lain.
 * - Native write SUCCEED di kartu venue `54082C39` (B06+B08 berubah, top-up
 *   `0x9000` 2x) ⇒ `dc_write_hex` MAMPU menulis bila kunci/izinnya benar.
 * - Script PC `d8_matrix_write.py` memakai APDU `FF D6 00 <blk> 10 <data>`
 *   dan menghasilkan SW **kartu asli** `6300` di SEMUA blok ⇒ `6300` = kartu
 *   menolak, bukan artefak API.
 * - `matrix_out.txt` (PC) TIDAK PERNAH menguji blok TRAILER (B03/B07/B11/B15).
 *   Itu celah uji yang nyata.
 * - Tool vendor `ActivationMCardApp` menulis blok 4 lewat PCSC APDU
 *   `FF D6 00 ...` dengan Key A `FF`x6 — jalur yang BELUM pernah dicoba di tablet.
 *
 * ⚠️ APA YANG DIUJI (semua write = byte-identik no-op, KARTU SACRIFICIAL)
 * ----------------------------------------------------------------------
 *  W1 `dc_write_hex` no-op ke blok data 4
 *  W2 `dc_pro_commandhex` APDU PCSC `FF D6 00 04 10 <data>` no-op
 *  W3 `dc_pro_commandhex` frame MIFARE mentah `A2 04 <data> <CRC-A>` no-op
 *  W4 `dc_procommandInt_hex` APDU PCSC no-op (jalur APDU driver's `clSendApdu`)
 *  W5 `dc_write_hex` no-op ke TRAILER blok 7
 *  W6 `dc_pro_commandhex` APDU PCSC no-op ke TRAILER blok 7
 *
 * Urutan itu penting: W1..W4 (blok data) lebih dulu. W5/W6 (trailer) hanya
 * dijalankan kalau semua write blok data gagal — karena write trailer bisa
 * mengubah kunci sektor, dan kartu sacrificial pun jadi tidak bisa dipakai
 * untuk tes lanjutan.
 *
 * SW yang diharapkan:
 *  - `9000` → write diterima
 *  - `6300` → kartu menolak (auth/izin/access bits)
 *  - `6982` → frame/CRC salah (BUKAN penolakan write)
 *  - tanpa SW → library/path error (tidak ada SW kartu)
 *
 * ⭐ CATATAN PENTING (temuan source, 15 Des):
 * Driver native `dcard_d8_nDriver.m1WriteBlock` hanya memeriksa
 * `dc_write_hex(...).startsWith("0000")` — jadi native pun TIDAK mengambil
 * SW kartu. Artinya `dc_write_hex` (jalur native) tidak bisa jadi bukti
 * penolakan kartu; jalur yang membawa SW adalah APDU (`FF D6` / `A2`).
 * Konstanta APDU vendor (`_D8UIDReader.py`) PERSIS sama dengan yang dipakai
 * probe ini: write `FF D6 00`, read `FF B0 00`, auth `FF 86 00 00 05 01 00`,
 * load key `FF 82 00 00 06`.
 */
class RawApduWriteProbe {

    private fun log(m: String) = Log.i(TAG, m)

    fun run(context: Context, allowTrailerWrite: Boolean = false) {
        try {
            runInner(context, allowTrailerWrite)
        } catch (t: Throwable) {
            Log.e(TAG, "probe: CRASH ${t.javaClass.simpleName}: ${t.message}")
        }
        log("probe: selesai")
    }

    private fun runInner(context: Context, allowTrailerWrite: Boolean) {
        if (!BasicOper.loadLibrary()) {
            log("probe: library native GAGAL termuat"); return
        }
        BasicOper.dc_setLanguageEnv(1)
        val open = runCatching { BasicOper.dc_open(OPEN_MODE, context, READER_PATH, 0) }
            .getOrElse { 0 }
        log("probe: dc_open=$open")
        if (open <= 0) { log("probe: reader TIDAK bisa dibuka"); return }

        try {
            val uid = pollForCard()
            if (uid.isNullOrBlank()) {
                log("probe: TIDAK ADA KARTU di reader"); return
            }
            log("probe: uid=$uid")

            // ⛔ GUARD: hanya kartu stock sacrificial yang boleh di-write.
            if (uid != ALLOWED_UID) {
                log("probe: STOP — uid $uid bukan kartu sacrificial yang diizinkan")
                return
            }

            // ── BACKUP 64 BLOK ON-DEVICE (wajib sebelum write) ────────────
            val backup = backupAllBlocks(context, uid)
            log("probe: backup blok terbaca = ${backup.size}/64")

            val sector1 = backup.filterKeys { it / 4 == 1 }
            if (sector1.isEmpty()) {
                log("probe: sektor 1 tidak terbaca — STOP")
                return
            }

            // ── AUTH Key A FF*6 sektor 1 ────────────────────────────────────
            val auth = authSector(KEY_A_FF, DecardSectorAuth.KEY_TYPE_A, 1)
            log("probe: auth Key A FF*6 sektor 1 -> ${if (auth) "OK" else "GAGAL"}")
            if (!auth) {
                log("probe: auth gagal — semua write dilewati")
                return
            }

            // ── W1..W4: blok DATA 4 (aman — byte-identik) ─────────────────
            val block4 = backup[4]
            var dataWriteOk = false
            if (block4 != null) {
                val w1 = writeDc(4, block4)
                val w2 = writeApdu(4, block4, pcsc = true)
                val w3 = writeApdu(4, block4, pcsc = false)
                val w4 = writeApduInt(4, block4)
                log("probe: W1 dc_write_hex blok 4 no-op -> $w1")
                log("probe: W2 pro_commandhex PCSC(FFD6) blok 4 -> $w2")
                log("probe: W3 pro_commandhex MIFARE(A2+CRC) blok 4 -> $w3")
                log("probe: W4 procommandInt_hex PCSC blok 4 -> $w4")
                dataWriteOk = listOf(w1, w2, w3, w4).any { it.contains("sw=9000") }
                log("probe: write blok data sukses (sw=9000) = $dataWriteOk")
            } else {
                log("probe: blok 4 tidak terbaca — W1..W4 dilewati")
            }

            // ── Indikasi MASKING byte kunci pada trailer (read-only) ──────
            // MIFARE Classic membalas baca trailer dengan byte kunci di-mask
            // (Key A byte 4-5, Key B byte 10-11 menjadi 0x00). Kalau byte kunci
            // hasil baca seluruhnya nol ⇒ hasil baca tidak bisa dipakai untuk
            // menulis balik trailer (akan menghapus kunci sektor).
            backup[7]?.let { tr ->
                val keyAreaAllZero = tr.copyOfRange(0, 6).all { it.toInt() == 0 } &&
                    tr.copyOfRange(10, 16).all { it.toInt() == 0 }
                log("probe: indikasi masking byte kunci trailer = $keyAreaAllZero " +
                    "(true ⇒ bacaan trailer TIDAK aman ditulis balik)")
            }

            // ── W5/W6: TRAILER blok 7 — OPSIONAL, default NONAKTIF ────────
            //
            // ⛔ DIBATASI dengan sengaja. Menulis trailer berarti menulis ulang
            // byte kunci. Bila byte kunci hasil baca ter-mask (nilai 0x00),
            // menulis balik akan MENGHANCURKAN kunci sektor secara permanen —
            // dan backup 64 blok juga ter-mask sehingga tidak bisa dipulihkan.
            //
            // Aktifkan HANYA lewat intent extra `allowTrailerWrite=true` dan
            // HANYA pada kartu sacrificial.
            val allowTrailer = allowTrailerWrite
            val block7 = backup[7]
            if (block7 != null) {
                if (dataWriteOk) {
                    log("probe: W5/W6 (trailer) DILEWATI — write blok data sudah berhasil")
                } else if (!allowTrailer) {
                    log("probe: W5/W6 (trailer) DILEWATI — butuh intent extra allowTrailerWrite=true")
                } else {
                    log("probe: W5 dc_write_hex TRAILER blok 7 no-op -> ${writeDc(7, block7)}")
                    log("probe: W6 pro_commandhex PCSC TRAILER blok 7 -> ${writeApdu(7, block7, pcsc = true)}")
                }
            }

            // ── READ-BACK + DIFF vs backup ────────────────────────────────
            for (b in sortedKeys(backup)) {
                val now = readBlock(b)
                val verdict = when {
                    now == null -> "READ-BACK-GAGAL"
                    backup[b]!!.contentEquals(now) -> "IDENTIK"
                    else -> "BEDA"
                }
                log("probe: read-back blok $b = $verdict")
            }
        } finally {
            // ⛔ JANGAN `dc_exit()`.
            // Bukti lapangan 4 Des 2026 (log `scan-2b.log`): `dc_exit()` +
            // `dc_open()` tiap 440 ms membuat reader TIDAK PERNAH membaca kartu
            // lagi (sebelumnya kartu terbaca 85 polling berturut-turut).
            // Session reader yang ditutup tidak pulih dengan `dc_open` pada
            // path yang sama ⇒ jangan pernah menutup sesi reader selama app hidup.
            //
            // Recovery aman: `dc_halt()` + `dc_reset()` + `dc_config_card(0)`.
            runCatching { BasicOper.dc_halt() }
            runCatching { BasicOper.dc_reset() }
            runCatching { BasicOper.dc_config_card(0) }
        }
    }

    // ── jalur tulis ────────────────────────────────────────────────────────

    /** Jalur 1: library DECARD (dipakai native lewat `m1WriteBlock`). */
    private fun writeDc(block: Int, data: ByteArray): String {
        val raw = runCatching { BasicOper.dc_write_hex(block, data.toHex()) }
            .getOrElse { return "EXCEPTION:${it.javaClass.simpleName}" }
        return describe(raw)
    }

    /** Jalur 2/3: raw command ke reader. [pcsc] true = APDU `FF D6`, false = frame `A2`. */
    private fun writeApdu(block: Int, data: ByteArray, pcsc: Boolean): String {
        val cmd = if (pcsc) {
            MifareCrcA.buildPcscWrite(block, data)
        } else {
            MifareCrcA.buildMifareWrite(block, data)
        }
        val raw = runCatching { BasicOper.dc_pro_commandhex(cmd, TIMEOUT_MS) }
            .getOrElse { return "EXCEPTION:${it.javaClass.simpleName}" }
        return describe(raw)
    }

    /**
     * Jalur 4: APDU via `dc_procommandInt_hex`.
     *
     * Timeout = 7, mengikuti driver vendor `dcard_d8_nDriver.clSendApdu`
     * (`BasicOper.dc_procommandInt_hex(hex, 7)`).
     */
    private fun writeApduInt(block: Int, data: ByteArray): String {
        val cmd = MifareCrcA.buildPcscWrite(block, data)
        val raw = runCatching { BasicOper.dc_procommandInt_hex(cmd, TIMEOUT_INT) }
            .getOrElse { return "EXCEPTION:${it.javaClass.simpleName}" }
        return describe(raw)
    }

    /**
     * Terjemahkan balasan library menjadi bentuk yang enak dibaca.
     *
     * Kontrak DECARD: `"0000" + payload` = sukses; selain itu = kode error.
     * SW kartu (`9000`/`6300`/`6982`) dicari di dalam payload — posisinya
     * tidak dijamin, jadi semua SW yang dikenal dideteksi.
     */
    private fun describe(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return "KOSONG"
        if (!clean.startsWith(STATUS_OK)) return "LIB-ERR:$clean"
        val payload = clean.substring(STATUS_OK.length)
        val hex = payload.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }.uppercase()
        val sw = KNOWN_SW.firstOrNull { hex.contains(it) }
        return "OK sw=${sw ?: "?"} payload=${payload.take(24)}"
    }

    // ── helper ─────────────────────────────────────────────────────────────

    private fun authSector(keyHex: String, keyType: Int, sector: Int): Boolean {
        val idx = DecardSectorAuth.keyIndexForSector(sector)
        val loaded = runCatching { BasicOper.dc_load_key_hex(keyType, idx, keyHex) }
            .getOrElse { return false }
        if (!loaded.startsWith(STATUS_OK)) return false
        return runCatching {
            BasicOper.dc_authentication(keyType, idx).startsWith(STATUS_OK)
        }.getOrElse { false }
    }

    private fun readBlock(block: Int): ByteArray? {
        val raw = runCatching { BasicOper.dc_read_hex(block) }.getOrElse { return null }
        if (!raw.startsWith(STATUS_OK)) return null
        val hex = raw.substring(STATUS_OK.length)
            .filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        // Parser diambil dari `MddNativeEngine.readBlockLocked` (takeLast 32 hex):
        // jumlah pemisah antar-implementasi tidak dijamin.
        if (hex.length < 32) return null
        return ByteArray(16) { i ->
            hex.substring(hex.length - 32 + i * 2, hex.length - 32 + i * 2 + 2).toInt(16).toByte()
        }
    }

    /** Backup seluruh 64 blok; juga ditulis ke file app (bukti byte-level). */
    private fun backupAllBlocks(context: Context, uid: String): Map<Int, ByteArray> {
        val out = mutableMapOf<Int, ByteArray>()
        for (sector in 0..15) {
            val ok = authSector(KEY_A_FF, DecardSectorAuth.KEY_TYPE_A, sector)
            if (!ok) {
                log("probe: auth sektor $sector GAGAL — blok sektor ini dilewati")
                continue
            }
            for (b in sector * 4..sector * 4 + 3) {
                readBlock(b)?.let { out[b] = it }
            }
        }
        runCatching {
            val dir = File(context.filesDir, "backup")
            dir.mkdirs()
            val f = File(dir, "raw-apdu-$uid-${System.currentTimeMillis()}.txt")
            f.bufferedWriter().use { w ->
                for (b in sortedKeys(out)) {
                    w.write("B%02d %s%n".format(b, out[b]!!.toHex()))
                }
            }
            log("probe: backup file = ${f.name} (${f.length()} byte)")
        }
        return out
    }

    private fun sortedKeys(map: Map<Int, ByteArray>): List<Int> = map.keys.sorted()

    private fun pollForCard(): String? {
        runCatching { BasicOper.dc_reset() }
        runCatching { BasicOper.dc_config_card(0) }
        val deadline = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < deadline) {
            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return null }
            if (raw.substringBefore('|').startsWith(STATUS_OK)) {
                val hex = raw.substringAfter('|', "").trim()
                    .filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
                    .uppercase()
                return if (hex.length >= 8) hex.take(8) else null
            }
            Thread.sleep(200)
        }
        return null
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02X".format(it.toInt() and 0xFF) }

    companion object {
        private const val TAG = "RawApduWrite"
        private const val OPEN_MODE = "AUSB"
        private const val READER_PATH = ""
        private const val TIMEOUT_MS = 3000

        /** Timeout `dc_procommandInt_hex` — mengikuti driver vendor (`clSendApdu`). */
        private const val TIMEOUT_INT = 7
        private const val STATUS_OK = "0000"
        private const val KEY_A_FF = "FFFFFFFFFFFF"

        /** Kartu stock sacrificial — satu-satunya yang boleh di-write. */
        private const val ALLOWED_UID = "CBD9049F"

        /** Intent extra untuk mengizinkan write trailer (default: TIDAK). */
        const val EXTRA_ALLOW_TRAILER = "allowTrailerWrite"

        /** SW kartu yang dikenal. */
        private val KNOWN_SW = listOf("9000", "6300", "6982", "6985", "6A80", "6A82", "6D00")

    }

    /**
     * ⭐ PENTING: class ini HARUS langsung di body class, BUKAN di dalam
     * `companion object`.
     *
     * Kalau diletakkan di dalam companion object, JVM memberi nama
     * `RawApduWriteProbe$Companion$ProbeReceiver` — sedangkan manifest
     * mereferensikan `RawApduWriteProbe$ProbeReceiver` ⇒ `ClassNotFoundException`
     * saat broadcast (bukti: 15 Des 2026, log AndroidRuntime).
     *
     * Test penjaga: `RawApduWriteProbeTest`.
     */
    class ProbeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val allowTrailer = intent?.getBooleanExtra(EXTRA_ALLOW_TRAILER, false) ?: false
            Thread {
                RawApduWriteProbe().run(context.applicationContext, allowTrailer)
            }.start()
        }
    }
}
