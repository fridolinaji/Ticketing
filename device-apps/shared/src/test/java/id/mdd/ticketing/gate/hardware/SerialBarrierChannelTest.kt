package id.mdd.ticketing.gate.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ FASE 2 — [SerialBarrierChannel]: lapisan **murni** (tanpa I/O) di atas
 * [GateBarrierProtocol].
 *
 * TUJUAN: memisahkan "logika percakapan serial" dari "pembacaan byte".
 * · [SerialBarrierChannel] deciding **perintah mana** yang dikirim, **bagaimana
 *   respons** dipecah dari buffer, dan **bagaimana** respons dinilai sukses.
 * · Pembacaan byte sungguhan (port serial / USB) = FAZE 3 (implementasi I/O).
 *
 * Karena murni, test ini **JALAN DI JVM** — tidak butuh tablet, tidak butuh
 * gerbang fisik. Yang tidak bisa diuji di sini: opening port, timing baud, dan
 * perangkat kerasnya (itu uji lapangan).
 *
 * ⚠️ [GateBarrierProtocol] TIDAK diubah — dikunci guardrail checksum
 * (`SharedCodeIntegrityTest`). File ini **memakai** protocol itu, tidak
 * menyalin/menulis ulang format perintah.
 */
class SerialBarrierChannelTest {

    // ────────────────────────────────────────────────────────────
    // 1. Perintah — harus PERSIS sama dengan GateBarrierProtocol
    // ────────────────────────────────────────────────────────────

    @Test
    fun `perintah buka tanpa spasi`() {
        assertEquals("*OUT1ON#", SerialBarrierChannel.commandFor(SerialBarrierChannel.Action.OPEN, 1))
        assertEquals("*OUT2ON#", SerialBarrierChannel.commandFor(SerialBarrierChannel.Action.OPEN, 2))
        assertEquals("*OUT4ON#", SerialBarrierChannel.commandFor(SerialBarrierChannel.Action.OPEN, 4))
    }

    @Test
    fun `perintah tutup dan trigger tanpa spasi`() {
        assertEquals("*OUT1OFF#", SerialBarrierChannel.commandFor(SerialBarrierChannel.Action.CLOSE, 1))
        assertEquals("*TRIG1#", SerialBarrierChannel.commandFor(SerialBarrierChannel.Action.TRIGGER, 1))
        assertEquals("*TRIG3#", SerialBarrierChannel.commandFor(SerialBarrierChannel.Action.TRIGGER, 3))
    }

    @Test
    fun `perintah sama persis dengan GateBarrierProtocol`() {
        for (ch in 1..GateBarrierProtocol.CHANNEL_COUNT) {
            assertEquals(
                GateBarrierProtocol.openCommand(ch),
                SerialBarrierChannel.commandFor(SerialBarrierChannel.Action.OPEN, ch),
            )
            assertEquals(
                GateBarrierProtocol.closeCommand(ch),
                SerialBarrierChannel.commandFor(SerialBarrierChannel.Action.CLOSE, ch),
            )
            assertEquals(
                GateBarrierProtocol.triggerCommand(ch),
                SerialBarrierChannel.commandFor(SerialBarrierChannel.Action.TRIGGER, ch),
            )
        }
    }

    @Test
    fun `channel di luar 1 sampai 4 ditolak`() {
        val diLuar = listOf(0, 5, -1, 99)
        for (ch in diLuar) {
            try {
                SerialBarrierChannel.commandFor(SerialBarrierChannel.Action.OPEN, ch)
                throw AssertionError("channel $ch seharusnya ditolak")
            } catch (e: IllegalArgumentException) {
                // benar: channel di luar rentang
            }
        }
    }

    // ────────────────────────────────────────────────────────────
    // 2. Normalisasi respons
    // ────────────────────────────────────────────────────────────

    @Test
    fun `normalize memangkas dan mengubah jadi huruf besar`() {
        assertEquals("OUTPUT ON OK", SerialBarrierChannel.normalize(" output on ok \r\n"))
        assertEquals("OUTPUT ON OK", SerialBarrierChannel.normalize("OUTPUT ON OK"))
        assertEquals("", SerialBarrierChannel.normalize("   "))
        assertNull(SerialBarrierChannel.normalize(null))
    }

    // ────────────────────────────────────────────────────────────
    // 3. Pemecahan respons dari buffer
    // ────────────────────────────────────────────────────────────

    @Test
    fun `respons CRLF terbaca dan buffer habis`() {
        val chunk = SerialBarrierChannel.takeResponse("OUTPUT ON OK\r\n")
        assertEquals("OUTPUT ON OK", chunk.response)
        assertEquals("", chunk.remainder)
    }

    @Test
    fun `respons LF saja terbaca`() {
        val chunk = SerialBarrierChannel.takeResponse("OUTPUT ON OK\n")
        assertEquals("OUTPUT ON OK", chunk.response)
        assertEquals("", chunk.remainder)
    }

    @Test
    fun `respons tanpa terminator belum siap - buffer utuh`() {
        val chunk = SerialBarrierChannel.takeResponse("OUTPUT ON OK")
        assertNull(chunk.response)
        assertEquals("OUTPUT ON OK", chunk.remainder)
    }

    @Test
    fun `dua respons dalam satu buffer - pertama diambil sisanya tersisa`() {
        val chunk = SerialBarrierChannel.takeResponse("OUTPUT ON OK\r\nOUTPUT OFF OK\r\n")
        assertEquals("OUTPUT ON OK", chunk.response)
        assertEquals("OUTPUT OFF OK\r\n", chunk.remainder)
    }

    @Test
    fun `respons kedua diambil dari sisa buffer`() {
        val pertama = SerialBarrierChannel.takeResponse("OUTPUT ON OK\r\nOUTPUT OFF OK\r\n")
        val kedua = SerialBarrierChannel.takeResponse(pertama.remainder)
        assertEquals("OUTPUT OFF OK", kedua.response)
        assertEquals("", kedua.remainder)
    }

    @Test
    fun `buffer kosong menghasilkan respons null dan sisa kosong`() {
        val chunk = SerialBarrierChannel.takeResponse("")
        assertNull(chunk.response)
        assertEquals("", chunk.remainder)
    }

    // ────────────────────────────────────────────────────────────
    // 4. Penilaian keberhasilan
    // ────────────────────────────────────────────────────────────

    @Test
    fun `respons resmi dianggap sukses`() {
        assertTrue(SerialBarrierChannel.isSuccess("OUTPUT ON OK"))
        assertTrue(SerialBarrierChannel.isSuccess("OUTPUT OFF OK"))
        assertTrue(SerialBarrierChannel.isSuccess("TRIGGER OK"))
    }

    @Test
    fun `respons tidak resmi dianggap gagal`() {
        assertFalse(SerialBarrierChannel.isSuccess("OUTPUT1 ON OK"))
        assertFalse(SerialBarrierChannel.isSuccess("OUTPUT 1 ON OK"))
        assertFalse(SerialBarrierChannel.isSuccess("GARBAGE"))
        assertFalse(SerialBarrierChannel.isSuccess(""))
        assertFalse(SerialBarrierChannel.isSuccess(null))
    }

    @Test
    fun `normalisasi diterapkan saat menilai`() {
        assertTrue(SerialBarrierChannel.isSuccess(" output on ok \r\n"))
    }

    // ────────────────────────────────────────────────────────────
    // 5. Alur lengkap: perintah -> respons -> penilaian
    // ────────────────────────────────────────────────────────────

    @Test
    fun `alur buka palang dari perintah sampai sukses`() {
        val perintah = SerialBarrierChannel.commandFor(SerialBarrierChannel.Action.OPEN, 1)
        assertEquals("*OUT1ON#", perintah)

        // device membalas "OUTPUT ON OK\r\n"
        val chunk = SerialBarrierChannel.takeResponse("OUTPUT ON OK\r\n")
        assertTrue(SerialBarrierChannel.isSuccess(chunk.response))
    }

    @Test
    fun `alur buka palang gagal saat device balas salah`() {
        val chunk = SerialBarrierChannel.takeResponse("ERROR\r\n")
        assertFalse(SerialBarrierChannel.isSuccess(chunk.response))
    }
}
