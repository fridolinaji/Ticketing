package id.mdd.ticketing.shared.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ⭐⭐⭐ UJI SILANG PHP ↔ KOTLIN — sumber kebenaran vektor = PHP.
 *
 * ⭐ File `valueblock-vectors.json` **dihasilkan** oleh
 * `backend/tests/Support/generate-valueblock-vectors.php` yang memanggil
 * `App\Services\Card\ValueBlockCrc` (implementasi PHP yang sama dengan
 * server produksi).
 *
 * ```bash
 * php backend/tests/Support/generate-valueblock-vectors.php
 * ```
 *
 * ⭐ **Kenapa ini penting:** previously parity PHP↔Kotlin diverifikasi manual
 * satu kali (30/30 vektor). Kalau logika CRC berubah di salah satu sisi,
 * **tidak ada yang tahu** sampai kartu menolak di lapangan. Test ini
 * mengunci parity itu **secara permanen & otomatis**.
 *
 * ⭐ Test ini membaca JSON lewat classpath resource — bila file hilang,
 * test **GAGAL** (bukan skip diam-diam), supaya parity tak pernah hilang
 * tanpa terdeteksi.
 */
class ValueBlockCrossCheckTest {

    private data class Vector(
        val name: String,
        val bodyHex: String,
        val seed: Int,
        val block: Int,
        val macHex: String,
    )

    private fun loadVectors(): List<Vector> {
        val stream = javaClass.classLoader
            ?.getResourceAsStream("valueblock-vectors.json")
            ?: error(
                "⭐ File valueblock-vectors.json tidak ditemukan di classpath. " +
                    "Generate ulang: php backend/tests/Support/generate-valueblock-vectors.php",
            )

        val text = stream.bufferedReader().use { it.readText() }

        // ⭐ Parser JSON minimal — sengaja tanpa dependensi eksternal supaya
        //   modul `shared` tetap bebas library.
        return parseVectors(text)
    }

    /**
     * ⭐ Parser JSON minimal untuk format vektor yang diketahui.
     *
     * Format yang diharapkan:
     * ```json
     * { "vectors": [ { "name": "...", "body_hex": "...", "seed": 0, "block": 12, "mac_hex": "..." } ] }
     * ```
     */
    private fun parseVectors(text: String): List<Vector> {
        val vectors = mutableListOf<Vector>()

        // Ambil tiap objek di dalam array "vectors".
        val arrayStart = text.indexOf("\"vectors\"")
        require(arrayStart >= 0) { "JSON tidak punya key \"vectors\"" }

        val openBracket = text.indexOf('[', arrayStart)
        val closeBracket = text.lastIndexOf(']')
        require(openBracket in 0 until closeBracket) { "Array \"vectors\" tidak valid" }

        val body = text.substring(openBracket + 1, closeBracket)

        // Pisahkan objek { ... }
        val objects = Regex("\\{[^{}]*\\}").findAll(body).map { it.value }.toList()
        require(objects.isNotEmpty()) { "Tidak ada vektor di JSON" }

        for (obj in objects) {
            fun str(key: String): String {
                val m = Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"").find(obj)
                return m?.groupValues?.get(1) ?: error("Key \"$key\" tidak ada di: $obj")
            }

            fun int(key: String): Int {
                val m = Regex("\"$key\"\\s*:\\s*(-?\\d+)").find(obj)
                return m?.groupValues?.get(1)?.toInt() ?: error("Key \"$key\" tidak ada di: $obj")
            }

            vectors += Vector(
                name = str("name"),
                bodyHex = str("body_hex"),
                seed = int("seed"),
                block = int("block"),
                macHex = str("mac_hex"),
            )
        }

        return vectors
    }

    private fun hexToBytes(hex: String): ByteArray =
        hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02X".format(it) }

    // ─────────────────────────────────────────────────────────────────────

    @Test
    fun `vektor json tersedia dan tidak kosong`() {
        val vectors = loadVectors()

        assertTrue("Harus ada vektor di JSON", vectors.isNotEmpty())
        assertTrue(
            "Minimal 10 vektor (0 expected, got ${vectors.size})",
            vectors.size >= 10,
        )
    }

    /**
     * ⭐⭐ UJI INTI — MAC Kotlin harus identik byte-per-byte dengan PHP.
     */
    @Test
    fun `mac kotlin identik dengan php untuk semua vektor`() {
        val vectors = loadVectors()

        val failures = mutableListOf<String>()

        for (v in vectors) {
            val body = hexToBytes(v.bodyHex)

            val mac = ValueBlockCrc.mac(body, v.block)
            val macHex = bytesToHex(mac)

            if (!macHex.equals(v.macHex, ignoreCase = true)) {
                failures += "${v.name}: PHP=${v.macHex} Kotlin=$macHex (block=${v.block})"
            }
        }

        assertTrue(
            "⭐ Parity PHP↔Kotlin rusak:\n" + failures.joinToString("\n"),
            failures.isEmpty(),
        )
    }

    /**
     * ⭐ Seed harus sama dengan PHP (`seedFor`).
     */
    @Test
    fun `seed kotlin identik dengan php untuk semua vektor`() {
        val vectors = loadVectors()

        val failures = mutableListOf<String>()

        for (v in vectors) {
            val body = hexToBytes(v.bodyHex)
            val seed = ValueBlockCrc.seedFor(body, v.block)

            if (seed != v.seed) {
                failures += "${v.name}: PHP=${v.seed} Kotlin=$seed"
            }
        }

        assertTrue(
            "⭐ Seed parity rusak:\n" + failures.joinToString("\n"),
            failures.isEmpty(),
        )
    }

    /**
     * ⭐ `withMac` harus menghasilkan value block yang `verify()`-nya true.
     *
     * Ini menutupi alur lengkap: hitung MAC → tulis → baca ulang → validasi.
     */
    @Test
    fun `withMac menghasilkan value block yang lolos verify`() {
        val vectors = loadVectors()

        for (v in vectors) {
            val body = hexToBytes(v.bodyHex)
            val signed = ValueBlockCrc.withMac(body, v.block)

            assertEquals("Panjang harus tetap 16 byte", 16, signed.size)
            assertTrue(
                "MAC harus valid untuk ${v.name} (block=${v.block})",
                ValueBlockCrc.verify(signed, v.block),
            )
            assertEquals(
                "MAC harus sama dengan PHP untuk ${v.name}",
                v.macHex.uppercase(),
                bytesToHex(signed.copyOfRange(12, 16)),
            )
        }
    }

    /**
     * ⭐ Guard: JSON harus punya blok gate (13/14) — supaya regresi T-4
     * (seed blok 13/14) tidak bisa lolos diam-diam.
     */
    @Test
    fun `vektor mencakup blok gate 13 dan 14`() {
        val vectors = loadVectors()
        val blocks = vectors.map { it.block }.toSet()

        assertTrue("Harus ada vektor blok 13", blocks.contains(13))
        assertTrue("Harus ada vektor blok 14", blocks.contains(14))
        assertTrue("Harus ada vektor blok utama 12", blocks.contains(12))
    }

    /**
     * ⭐ Guard: file JSON harus **benar-benar ada** di repo — bukan hanya
     * terbaca dari classpath yang sudah ter-cache.
     */
    @Test
    fun `berkas json ada di repository dan generator php ada`() {
        val jsonCandidates = listOf(
            File("src/test/resources/valueblock-vectors.json"),
            File("../../shared/src/test/resources/valueblock-vectors.json"),
        )

        val jsonFile = jsonCandidates.firstOrNull { candidate -> candidate.isFile }

        assertTrue(
            "⭐ valueblock-vectors.json harus ada di repo: ${jsonCandidates.map { it.absolutePath }}",
            jsonFile != null,
        )

        // ⭐ Generator PHP harus ada ⇒ vektor bisa di-regenerate kapan saja.
        // ⭐ Working directory test = <repo>/device-apps/shared
        //   → naik 2 tingkat = <repo>
        val generatorCandidates = listOf(
            File("../../backend/tests/Support/generate-valueblock-vectors.php"),
            File("../../../backend/tests/Support/generate-valueblock-vectors.php"),
            File("src/test/resources/../../../../backend/tests/Support/generate-valueblock-vectors.php"),
        )

        val generator = generatorCandidates.firstOrNull { candidate -> candidate.isFile }

        assertTrue(
            "⭐ Generator PHP harus ada: ${generatorCandidates.map { it.absolutePath }}",
            generator != null,
        )
    }
}
