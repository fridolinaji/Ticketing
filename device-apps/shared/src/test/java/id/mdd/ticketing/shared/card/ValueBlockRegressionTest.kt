package id.mdd.ticketing.shared.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ⭐ Regression test untuk temuan review kripto (25 Nov 2026).
 *
 * Temuan = `Obsidian/Projects/Ticketing Wahana/Diskusi-Trial-Kartu-2026-11-24.md` §7.4
 *
 * | Temuan | Isu                                                                |
 * |:-------|:-------------------------------------------------------------------|
 * | T-4    | `signedWithCounter()` default `blockIndex=12` → top-up blok 13/14 selalu CRC 4135 |
 * | T-5    | `crc32Seeded()` mengembalikan signed Int, PHP unsigned               |
 * | T-6    | `verify()` tidak constant-time (PHP pakai `hash_equals`)             |
 *
 * ⭐ T-4 wajib patched sebelum trial hardware — kalau tidak, top-up ke blok
 * 13/14 gagal dengan "CRC error" padahal kartu tidak rusak.
 */
class ValueBlockRegressionTest {

    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun toHex(b: ByteArray) = b.joinToString("") { "%02X".format(it) }

    /**
     * Value block utuh 16 byte: saldo=75000 (0x000124F8 LE) · atc=0 ·
     * counter=2 · prevMac=3 byte 0 · mac=4 byte 0.
     */
    private fun sampleBody() = hex("f8240100000000000200000000000000")

    // ─────────────────────────────────────────────────────────────────────
    // T-4 — blockIndex harus diteruskan saat menandatangani
    // ─────────────────────────────────────────────────────────────────────

    /**
     * T-4: menulis ke blok 13/14 harus menghasilkan MAC yang valid saat
     * diverifikasi pada blok yang sama.
     *
     * ❌ SEBELUM patch: `signedWithCounter(counter)` memakai default
     * `blockIndex = 12` ⇒ seed tulis ≠ seed verifikasi ⇒ `verify()` false.
     */
    @Test
    fun `T-4 signedWithCounter honors blockIndex for non-main blocks`() {
        for (block in intArrayOf(12, 13, 14)) {
            val vb = ValueBlock().parse(sampleBody())

            val signed = vb.signedWithCounter(3, block)

            assertTrue(
                "MAC blok $block harus valid (seed tulis == seed verifikasi)",
                ValueBlockCrc.verify(signed.toRaw(), block),
            )
        }
    }

    /**
     * T-4 (regresi): menandatangani blok 13 dengan default (blok 12) TIDAK BOLEH
     * menghasilkan MAC yang valid untuk blok 13 — justru bug yang diperbaiki.
     * Guard ini mencegah "perbaikan" salah (mis. seed 0 untuk semua blok).
     */
    @Test
    fun `T-4 default blockIndex does not silently satisfy non-main blocks`() {
        val vb = ValueBlock().parse(sampleBody())

        val signedDefault = vb.signedWithCounter(3)      // default = blok 12
        val signedBlk13 = vb.signedWithCounter(3, 13)

        assertFalse(
            "MAC blok 12 dan blok 13 harus berbeda saat counter=3",
            toHex(signedDefault.mac) == toHex(signedBlk13.mac),
        )

        assertFalse(
            "MAC tanda tangan default (blok 12) TIDAK boleh valid untuk blok 13",
            ValueBlockCrc.verify(signedDefault.toRaw(), 13),
        )
    }

    /**
     * T-4 (regresi via MifareCardSession): sesi yang menulis ke blok non-utama
     * harus bisa read-back tanpa CRC error.
     *
     * Ini butuh dukungan `block` di API sesi — kalau tidak ada, test ini
     * tidak bisa ditulis sama sekali ⇒ bukti bahwa bug T-4 tak tersentuh.
     */
    @Test
    fun `T-4 MifareCardSession can write and verify a non-main block`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(13, balance = 15000, counter = 2)

        val result = MifareCardSession(reader, CardKeys()).topUp(5000, timeoutMs = 1000, block = 13)

        val back = reader.currentValueBlock(13)
        assertEquals("saldo harus naik di blok 13", 20000, back.balance)
        assertTrue(
            "Blok 13 harus lolos validasi MAC setelah write (T-4)",
            ValueBlockCrc.verify(back.toRaw(), 13),
        )
        assertEquals(13, result.block)
    }

    /**
     * T-4 (regresi): `readBalance` pada blok non-utama harus auth sektor
     * yang benar (13 → sector 3, 14 → sector 3; 32 → sector 8).
     */
    @Test
    fun `T-4 readBalance on non-main block authenticates the right sector`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(32, balance = 1000, counter = 0)

        val result = MifareCardSession(reader, CardKeys()).readBalance(block = 32)

        assertEquals(1000, result.balance)
        assertEquals(listOf(8), reader.authenticatedSectors)
    }

    // ─────────────────────────────────────────────────────────────────────
    // T-5 — crc32Seeded harus unsigned (sama seperti PHP)
    // ─────────────────────────────────────────────────────────────────────

    /**
     * T-5: PHP `ValueBlockCrc::crc32Seeded()` selalu mengembalikan uint32
     * (`& 0xFFFFFFFF`). Kotlin harus sama — kalau tidak, perbandingan dengan
     * literal hex keliru baca.
     */
    @Test
    fun `T-5 crc32Seeded returns unsigned value matching php`() {
        // ⭐ CRC hanya mencakup 12 byte PERTAMA value block (MAC menutup 4 byte terakhir).
        // Vektor dihitung dari implementasi PHP asli (`ValueBlockCrc::crc32Seeded`).
        val covered = sampleBody().copyOfRange(0, 12)
        val crc = ValueBlockCrc.crc32Seeded(covered, 2)

        assertEquals(
            "crc32Seeded harus unsigned (0xA6E19FFA)",
            0xA6E19FFA.toLong() and 0xFFFFFFFFL,
            crc,
        )
    }

    @Test
    fun `T-5 crc32Seeded never returns negative`() {
        // Vektor yang menghasilkan bit-31 set → signed akan negatif.
        val crc = ValueBlockCrc.crc32Seeded(hex("0000000000000000ff00000000000000").copyOfRange(0, 12), 0)
        assertTrue("crc32Seeded tidak boleh negatif (kontrak unsigned)", crc >= 0)
        assertTrue("crc32Seeded harus <= 0xFFFFFFFF", crc <= 0xFFFFFFFFL)
    }


    // ─────────────────────────────────────────────────────────────────────
    // T-6 — verify() harus constant-time
    // ─────────────────────────────────────────────────────────────────────

    /**
     * T-6: `verify()` membandingkan MAC byte-per-byte dengan loop biasa →
     * timing side-channel. PHP sudah pakai `hash_equals` (constant-time).
     *
     * ⭐ Guard membaca KODE (bukan komentar) — seperti
     * `OfflineAutoSyncGuardrailTest` — supaya tidak bisa "lolos" karena
     * dokumentasi tapi implementasinya tetap bocor.
     */
    @Test
    fun `T-6 verify uses constant-time comparison`() {
        val source = File("src/main/java/id/mdd/ticketing/shared/card/ValueBlockCrc.kt")

        assertTrue("File ValueBlockCrc.kt harus ada: ${source.absolutePath}", source.exists())

        val text = source.readText()

        // ⭐ Cek BARIS KODE, bukan string yang bisa muncul di komentar.
        val codeLines = text.lines()
            .map { it.substringBefore("//") }
            .filter { it.contains("return") }

        assertFalse(
            "verify() tidak boleh memakai perbandingan byte-per-byte (`expected.indices.all`)",
            codeLines.any { it.contains("expected.indices.all") },
        )

        assertTrue(
            "verify() harus memakai perbandingan constant-time",
            codeLines.any { it.contains("constantTimeEquals") || it.contains("MessageDigest.isEqual") },
        )
    }
}
