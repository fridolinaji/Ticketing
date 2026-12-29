package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File

/**
 * FASE 3 — PROBE DUMP KARTU MASTER (READ-ONLY, tanpa write apa pun).
 *
 * Latar belakang (lihat `docs/superpowers/plans/2026-12-15-buka-blokir-provisioning-kartu-stock.md`):
 * - Stock `CBD9049F` menolak semua jalur write di tablet dengan `LIB-ERR:FFFF`.
 * - PC (pyscard) memberi SW nyata `6300` pada kartu stock → kartu MENOLAK write
 *   memakai Key A `FF*6` (bukan `9000`).
 * - Kesimpulan Gate 1: stock card tidak bisa ditulis tanpa material master yang
 *   benar (MK/MC/WK master venue), dan `WORK.KEY` lokal terbukti placeholder.
 *
 * Probe ini TIDAK menulis apa pun. Tujuannya satu: membaca kartu venue/master
 * (mis. `CB77F59F`) dan mengekstrak blok 4/5/6 yang menurut vendor (`loadMaster`)
 * memuat triple master venue, lalu membandingkan sidik jarinya dengan venue triple
 * yang sudah kita punya. Bila cocok → material master ketemu dan provisioning stock
 * bisa lanjut (Fase 2/3). Bila tidak cocok → material master benar-benar tidak ada
 * di tangan kita dan hanya bisa didapat dari vendor/server.
 *
 * ⛔ GUARD: probe ini hanya jalan bila kartu yang terpasang BUKAN kartu stock
 * sacrificial (`CBD9049F`) dan BUKAN target venue aktif (`54082C39`). Kartu venue
 * `CB77F59F` dibaca-saja (read-only) — tidak ada write, jadi tidak ada risiko
 * merusak kartu.
 */
class MasterCardDumpProbe {

    private companion object {
        const val TAG = "MasterCardDumpProbe"
        const val STATUS_OK = "0000"
        const val KEY_A_FF = "FFFFFFFFFFFF"

        /** Kartu stock sacrificial — TIDAK boleh dipakai di probe ini. */
        const val STOCK_UID = "CBD9049F"

        /** Target venue aktif yang sudah terbukti dipakai LOKET — jangan disentuh. */
        const val ACTIVE_VENUE_UID = "54082C39"

        /** Kartu venue/master reference — read-only OK. */
        const val MASTER_UID = "CB77F59F"

        /** Mode buka reader + path eksplisit (pola proven `StockProvisionProbe`). */
        const val OPEN_MODE = "AUSB"
        const val READER_PATH = "257b:a001:bulk:bulk"
        const val OPEN_RETRY = 3
    }

    private fun log(m: String) = Log.i(TAG, m)

    /** Dipanggil dari BroadcastReceiver. */
    fun run(context: Context) {
        try {
            runInner(context)
        } catch (t: Throwable) {
            Log.e(TAG, "masterprobe: CRASH ${t.javaClass.simpleName}: ${t.message}")
        }
        log("masterprobe: selesai")
    }

    private fun runInner(context: Context) {
        // ⭐ Pola init PERSIS `StockProvisionProbe` (proven 14 Des 2026):
        // loadLibrary + dc_setLanguageEnv + dc_open dengan path eksplisit
        // `257b:a001:bulk:bulk` + retry 3x. Tanpa `dc_open`, `dc_card_n_hex`
        // selalu mengembalikan "TIDAK ADA KARTU" (bug yang ditemukan 15 Des).
        if (!BasicOper.loadLibrary()) {
            log("masterprobe: library native GAGAL termuat")
            return
        }
        BasicOper.dc_setLanguageEnv(1)
        var open = 0
        for (attempt in 1..OPEN_RETRY) {
            open = runCatching { BasicOper.dc_open(OPEN_MODE, context, READER_PATH, 0) }
                .getOrElse { 0 }
            log("masterprobe: dc_open=$open (percobaan $attempt)")
            if (open > 0) break
            Thread.sleep(500)
        }
        if (open <= 0) {
            log("masterprobe: reader TIDAK bisa dibuka")
            return
        }

        val uid = pollForCard()
        if (uid.isNullOrBlank()) {
            log("masterprobe: TIDAK ADA KARTU di reader")
            return
        }
        log("masterprobe: uid=$uid")

        // ⛔ GUARD: jangan sentuh kartu stock sacrificial.
        if (uid == STOCK_UID) {
            log("masterprobe: STOP — $uid adalah kartu stock sacrificial")
            return
        }
        // ⛔ GUARD: target venue aktif tidak boleh dipakai di probe eksplorasi.
        if (uid == ACTIVE_VENUE_UID) {
            log("masterprobe: STOP — $uid adalah target venue aktif")
            return
        }

        // ── BACKUP 64 BLOK (read-only) ─────────────────────────────────
        val backup = backupAllBlocks(context, uid)
        log("masterprobe: backup blok terbaca = ${backup.size}/64")
        if (backup.isEmpty()) {
            log("masterprobe: tidak ada blok terbaca — STOP")
            return
        }

        // ── Ekstrak blok 4/5/6 (area master menurut vendor loadMaster) ─
        val b4 = backup[4]
        val b5 = backup[5]
        val b6 = backup[6]
        if (b4 == null || b5 == null || b6 == null) {
            log("masterprobe: blok 4/5/6 tidak lengkap (4=${b4 != null} 5=${b5 != null} 6=${b6 != null}) — STOP")
            return
        }

        // Sidik jari non-secret untuk perbandingan.
        log("masterprobe: FP_B04=${fingerprint(b4)}")
        log("masterprobe: FP_B05=${fingerprint(b5)}")
        log("masterprobe: FP_B06=${fingerprint(b6)}")

        // Isi blok 4/5/6 vendor = master triple venue (MK/MC/WK).
        // Tulis ke file internal app (bukan log) supaya bisa dibandingkan offline.
        runCatching {
            val dir = File(context.filesDir, "master")
            dir.mkdirs()
            val f = File(dir, "master-$uid-${System.currentTimeMillis()}.txt")
            f.bufferedWriter().use { w ->
                w.write("# MasterCardDumpProbe read-only uid=$uid\n")
                for (b in sortedKeys(backup)) {
                    w.write("B%02d %s%n".format(b, backup[b]!!.toHex()))
                }
                w.write("\n# FINGERPRINTS\n")
                w.write("FP_B04 ${fingerprint(b4)}\n")
                w.write("FP_B05 ${fingerprint(b5)}\n")
                w.write("FP_B06 ${fingerprint(b6)}\n")
            }
            log("masterprobe: dump file = ${f.name} (${f.length()} byte)")
        }

        // Bandingkan dengan venue triple yang sudah ada di app (bila ada).
        compareWithKnownTriple(context, b4, b5, b6)

        val verdict = compareWithKnownTriple(context, b4, b5, b6)
        log("masterprobe: uid $uid cocok dengan master venue = $verdict")
    }

    /**
     * Bandingkan blok 4/5/6 kartu dengan venue triple yang tersimpan di app.
     * Tidak pernah mencetak nilai kunci — hanya status dan sidik jari.
     */
    private fun compareWithKnownTriple(context: Context, b4: ByteArray, b5: ByteArray, b6: ByteArray): String {
        val trip = readVenueTriple(context) ?: return "TIDAK-ADA-TRIPLE-LOCAL"
        val mk = trip.getOrNull(0)
        val mc = trip.getOrNull(1)
        val wk = trip.getOrNull(2)
        if (mk == null || mc == null || wk == null) return "TRIPLE-TIDAK-LENGKAP"

        val fpMk = fingerprint(mk)
        val fpMc = fingerprint(mc)
        val fpWk = fingerprint(wk)

        // Perbandingan: apakah salah satu blok kartu == salah satu komponen triple?
        val hit4 = listOf("MK" to fpMk, "MC" to fpMc, "WK" to fpWk)
            .any { (_, fp) -> fp == fingerprint(b4) }
        val hit5 = listOf("MK" to fpMk, "MC" to fpMc, "WK" to fpWk)
            .any { (_, fp) -> fp == fingerprint(b5) }
        val hit6 = listOf("MK" to fpMk, "MC" to fpMc, "WK" to fpWk)
            .any { (_, fp) -> fp == fingerprint(b6) }

        log("masterprobe: compare B04_vs_triple=$hit4 B05_vs_triple=$hit5 B06_vs_triple=$hit6")
        return when {
            hit4 && hit5 && hit6 -> "COCOK-PENUH"
            hit4 || hit5 || hit6 -> "COCOK-SEBAGIAN"
            else -> "TIDAK-COCOK"
        }
    }

    /** Baca venue triple dari file internal app. Format: 3 baris hex (MK/MC/WK). */
    private fun readVenueTriple(context: Context): List<ByteArray?>? {
        val f = File(context.filesDir, "venue.triple")
        if (!f.exists()) return null
        return runCatching {
            f.readLines()
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.length >= 32 && it.all { ch -> ch.isDigit() || ch.lowercaseChar() in 'a'..'f' } }
                .take(3)
                .map { line -> hexToBytes(line) }
        }.getOrNull()
    }

    private fun hexToBytes(hex: String): ByteArray? {
        val clean = hex.filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
        if (clean.length % 2 != 0) return null
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    /** Sidik jari non-secret (8 hex) dari SHA-256 byte pertama. */
    private fun fingerprint(data: ByteArray): String {
        return runCatching {
            val md = java.security.MessageDigest.getInstance("SHA-256")
            md.update(data)
            md.digest().take(4).joinToString("") { "%02X".format(it) }
        }.getOrElse { "ERR" }
    }

    private fun sortedKeys(m: Map<Int, ByteArray>): List<Int> = m.keys.sorted()

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02X".format(it) }

    // ── READER OPS (identik dengan RawApduWriteProbe yang proven) ──────────

    private fun pollForCard(): String? {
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
        val hex = raw.substringAfter('|', "").trim()
            .filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
            .uppercase()
        if (hex.length < 32) return null
        return hexToBytes(hex.take(32))
    }

    private fun backupAllBlocks(context: Context, uid: String): Map<Int, ByteArray> {
        val out = mutableMapOf<Int, ByteArray>()
        for (sector in 0..15) {
            if (!authSector(KEY_A_FF, DecardSectorAuth.KEY_TYPE_A, sector)) {
                log("masterprobe: auth sektor $sector GAGAL — dilewati")
                continue
            }
            for (b in sector * 4..sector * 4 + 3) {
                readBlock(b)?.let { out[b] = it }
            }
        }
        runCatching {
            val dir = File(context.filesDir, "backup")
            dir.mkdirs()
            val f = File(dir, "master-$uid-${System.currentTimeMillis()}.txt")
            f.bufferedWriter().use { w ->
                for (b in sortedKeys(out)) {
                    w.write("B%02d %s%n".format(b, out[b]!!.toHex()))
                }
            }
            log("masterprobe: backup file = ${f.name} (${f.length()} byte)")
        }
        return out
    }

    /**
     * Receiver broadcast (Fase 3). Action: `MASTER_CARD_DUMP_PROBE`.
     * ⚠️ Receiver harus di BODY class (bukan companion object) — kalau di
     * companion object, class-nya jadi `...$Companion$ProbeReceiver` dan
     * manifest tidak akan resolve (bug yang pernah terjadi).
     */
    class ProbeReceiver : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: android.content.Intent?) {
            MasterCardDumpProbe().run(context.applicationContext)
        }
    }
}
