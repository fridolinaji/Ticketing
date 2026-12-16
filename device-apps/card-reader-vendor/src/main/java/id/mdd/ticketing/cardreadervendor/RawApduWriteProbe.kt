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
        // ⭐ Pola init PERSIS `StockProvisionProbe` (proven berhasil 14 Des 2026):
        // reader path eksplisit + retry 3x + jeda 500 ms.
        // Path kosong ("") pernah dipakai `DecardBasicOperReaderBridge`, tapi
        // probe yang terbukti membaca kartu memakai path eksplisit.
        var open = 0
        for (attempt in 1..OPEN_RETRY) {
            open = runCatching { BasicOper.dc_open(OPEN_MODE, context, READER_PATH, 0) }
                .getOrElse { 0 }
            log("probe: dc_open=$open (percobaan $attempt)")
            if (open > 0) break
            Thread.sleep(500)
        }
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

            // ── UJI WRITE: SATU-SATUNYA sesi per percobaan ────────────────
            //
            // ⭐ PERBAIKAN PENTING (15 Des, revisi 3):
            // Percobaan pertama yang gagal MELEMAHKAN session kartu (read-back
            // sesudahnya semua GAGAL). Kalau semua jalur diuji dalam satu sesi,
            // jalur berikutnya hanya mengukur sisa dari kerusakan — bukan
            // jalurnya sendiri. Maka: SETIAP jalur diuji di sesi BARU
            // (power-cycle + poll + auth ulang) dengan read-back sendiri.
            //
            // Semua write = byte-identik no-op ⇒ kartu tidak berubah.
            val block4 = backup[4]
            var dataWriteOk = false

            // ── Kontrol: baca-saja di sesi fresh (bukti read sehat) ──────
            log("probe: KONTROL baca-saja -> ${readBlockFresh()?.let { "OK" } ?: "GAGAL"}")

            if (block4 != null) {
                val attempts = listOf(
                    "W1 dc_write_hex" to { writeDc(4, block4) },
                    "W2 pro_commandhex PCSC(FFD6)" to { writeApdu(4, block4, pcsc = true) },
                    "W3 pro_commandhex MIFARE(A2+CRC)" to { writeApdu(4, block4, pcsc = false) },
                    "W4 procommandInt_hex PCSC" to { writeApduInt(4, block4) },
                    "W7 procommandInt PCSC LENGKAP(load+auth+write)" to { writePcscFull(4, block4) },
                    "W8 pro_command PCSC LENGKAP(load+auth+write)" to { writePcscFull2(4, block4) },
                )
                for ((label, action) in attempts) {
                    // Sesi BARU per percobaan.
                    val fresh = freshSession()
                    if (!fresh) {
                        log("probe: $label -> DILEWATI (kartu tidak terbaca di sesi baru)")
                        continue
                    }
                    val status = action()
                    log("probe: $label -> $status")
                    val rb = readBlock(4)
                    val verdict = when {
                        rb == null -> "READ-BACK-GAGAL"
                        rb.contentEquals(block4) -> "IDENTIK"
                        else -> "BEDA"
                    }
                    log("probe: $label read-back blok 4 = $verdict")
                    if (status.contains("sw=9000")) dataWriteOk = true
                }
            } else {
                log("probe: blok 4 tidak terbaca — uji write dilewati")
            }

            // ── Uji KONTROL blok 0 (sektor 0, access bits berbeda) ────────
            // Tujuannya memisahkan dua kemungkinan:
            //   (a) format pemanggilan write salah  → blok 0 juga GAGAL
            //   (b) access bits sektor 1 menolak   → blok 0 LOLOS
            val fresh0 = freshSession(SECTOR_ZERO_TEST)
            if (fresh0 && backup[0] != null) {
                val status0 = writeDc(0, backup[0]!!)
                log("probe: KONTROL blok 0 (sektor 0) -> $status0")
                val rb0 = readBlock(0)
                log(
                    "probe: KONTROL blok 0 read-back = " + when {
                        rb0 == null -> "READ-BACK-GAGAL"
                        rb0.contentEquals(backup[0]) -> "IDENTIK"
                        else -> "BEDA"
                    },
                )
            } else {
                log("probe: KONTROL blok 0 DILEWATI (kartu/blok tidak terbaca)")
            }
            log("probe: write blok data sukses (sw=9000) = $dataWriteOk")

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
    /**
     * Terjemahkan balasan library.
     *
     * Kontrak DECARD (dari driver vendor `dcard_d8_nDriver`):
     * - `"0000..."` = library OK; payload bisa memuat SW kartu
     * - `"FFFF|Unknown Error"` = **error library** — TIDAK ada SW kartu
     *
     * PENTING: `LIB-ERR` berarti kita TIDAK tahu apa yang kartu katakan.
     * Tidak boleh disimpulkan "kartu menolak" dari sini.
     */
    private fun describe(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return "KOSONG"
        if (!clean.startsWith(STATUS_OK)) return "LIB-ERR:${clean.take(40)}"
        val payload = clean.substring(STATUS_OK.length)
        val hex = payload.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }.uppercase()
        val sw = KNOWN_SW.firstOrNull { hex.contains(it) }
        return if (sw != null) {
            "OK sw=$sw payload=${payload.take(24)}"
        } else {
            "OK-no-SW payload=${payload.take(24)}"
        }
    }


    /**
     * ⭐ Sesi reader BARU: power-cycle + poll kartu + auth sektor 1.
     *
     * Dipakai untuk setiap percobaan write secara terpisah, karena percobaan
     * yang gagal dapat melemahkan session kartu — sehingga jalur berikutnya
     * hanya akan mengukur sisa kerusakan, bukan jalurnya sendiri.
     */
    private fun freshSession(sector: Int = SECTOR_TEST): Boolean {
        val uid = pollForCard()
        if (uid.isNullOrBlank()) {
            log("probe: sesi baru: TIDAK ADA KARTU")
            return false
        }
        if (uid != ALLOWED_UID) {
            log("probe: sesi baru: STOP — uid $uid bukan $ALLOWED_UID")
            return false
        }
        val auth = authSector(KEY_A_FF, DecardSectorAuth.KEY_TYPE_A, sector)
        log("probe: sesi baru (sektor $sector): uid=$uid auth=$auth")
        return auth
    }

    /** Baca satu blok di sesi saat ini (tanpa power-cycle). */
    private fun readBlockFresh(): ByteArray? = readBlock(4)

    /**
     * ⭐ Jalur PCSC LENGKAP — meniru **persis** tool vendor.
     *
     * Vendor (`_D8UIDReader.py`) melakukan:
     *   1. `MIFARE_LOAD_KEY` = `FF 82 00 00 06` + kunci 6 byte
     *   2. `MIFARE_AUTH`    = `FF 86 00 00 05 01 00` + blok + tipekunci + `00`
     *   3. `MIFARE_WRITE`   = `FF D6 00` + blok + `10` + 16 byte data
     *
     * Di PC tool vendor, (1) dan (2) lewat PCSC (`send_apdu`), (3) juga lewat
     * PCSC. Di tablet, `dc_procommandInt_hex` adalah padanan `send_apdu`.
     *
     * Melewati (1)+(2) = kunci tidak pernah dimuat ⇒ write pasti ditolak.
     */
    private fun writePcscFull(block: Int, data: ByteArray): String {
        val loadKey = MifareCrcA.buildPcscLoadKey(hexToBytes(KEY_A_FF))
        val r1 = describe(runCatching { BasicOper.dc_procommandInt_hex(loadKey, TIMEOUT_INT) }
            .getOrElse { return "EXCEPTION:${it.javaClass.simpleName}" })
        if (!r1.contains("sw=9000")) return "loadKey gagal ($r1)"

        val auth = MifareCrcA.buildPcscAuth(block, KEY_TYPE_PCSC_A)
        val r2 = describe(runCatching { BasicOper.dc_procommandInt_hex(auth, TIMEOUT_INT) }
            .getOrElse { return "EXCEPTION:${it.javaClass.simpleName}" })
        if (!r2.contains("sw=9000")) return "auth gagal ($r2)"

        val write = MifareCrcA.buildPcscWrite(block, data)
        val r3 = describe(runCatching { BasicOper.dc_procommandInt_hex(write, TIMEOUT_INT) }
            .getOrElse { return "EXCEPTION:${it.javaClass.simpleName}" })
        return "load=$r1 auth=$r2 write=$r3"
    }

    /** Sama seperti [writePcscFull], tapi lewat `dc_pro_commandhex`. */
    private fun writePcscFull2(block: Int, data: ByteArray): String {
        val loadKey = MifareCrcA.buildPcscLoadKey(hexToBytes(KEY_A_FF))
        val r1 = describe(runCatching { BasicOper.dc_pro_commandhex(loadKey, TIMEOUT_MS) }
            .getOrElse { return "EXCEPTION:${it.javaClass.simpleName}" })
        if (!r1.contains("sw=9000")) return "loadKey gagal ($r1)"

        val auth = MifareCrcA.buildPcscAuth(block, KEY_TYPE_PCSC_A)
        val r2 = describe(runCatching { BasicOper.dc_pro_commandhex(auth, TIMEOUT_MS) }
            .getOrElse { return "EXCEPTION:${it.javaClass.simpleName}" })
        if (!r2.contains("sw=9000")) return "auth gagal ($r2)"

        val write = MifareCrcA.buildPcscWrite(block, data)
        val r3 = describe(runCatching { BasicOper.dc_pro_commandhex(write, TIMEOUT_MS) }
            .getOrElse { return "EXCEPTION:${it.javaClass.simpleName}" })
        return "load=$r1 auth=$r2 write=$r3"
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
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
        // ⭐ POWER-CYCLE (pola proven `StockProvisionProbe.powerCycle`):
        // `dc_halt()` mematikan RF ⇒ kartu kehilangan daya ⇒ counter auth reset.
        runCatching { BasicOper.dc_halt() }
        runCatching { BasicOper.dc_reset() }
        Thread.sleep(1000)
        runCatching { BasicOper.dc_config_card(0) }
        Thread.sleep(400)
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
        private const val READER_PATH = "257b:a001:bulk:bulk"
        private const val OPEN_RETRY = 3
        private const val TIMEOUT_MS = 3000

        /** Timeout `dc_procommandInt_hex` — mengikuti driver vendor (`clSendApdu`). */
        private const val TIMEOUT_INT = 7

        /** Tipe kunci pada APDU PCSC MIFARE: 0x60 = Key A, 0x61 = Key B. */
        private const val KEY_TYPE_PCSC_A = 0x60

        /** Sektor yang dipakai untuk uji write (blok 4). */
        private const val SECTOR_TEST = 1

        /**
         * Sektor 0 (blok 0) punya access bits BERBEDA dari sektor 1.
         * Ini pembeda diagnostik: kalau tulis blok 0 LOLOS tapi blok 4 GAGAL,
         * masalahnya access bits sektor 1, bukan format pemanggilan.
         */
        private const val SECTOR_ZERO_TEST = 0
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
