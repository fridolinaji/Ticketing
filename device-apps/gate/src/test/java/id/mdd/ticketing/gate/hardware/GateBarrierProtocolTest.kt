package id.mdd.ticketing.gate.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ Uji protokol gerbang hardware.
 *
 * Kontrak diambil dari audit device existing — harus PERSIS, karena
 * perangkatnya tidak kita buat.
 */
class GateBarrierProtocolTest {

    @Test
    fun `open command matches device contract`() {
        // ⭐ TANPA SPASI — kontrak perangkat: `*OUT{channel}ON#`
        assertEquals("*OUT1ON#", GateBarrierProtocol.openCommand(1))
        assertEquals("*OUT4ON#", GateBarrierProtocol.openCommand(4))
    }

    @Test
    fun `close command matches device contract`() {
        assertEquals("*OUT2OFF#", GateBarrierProtocol.closeCommand(2))
    }

    @Test
    fun `command has no space between channel and keyword`() {
        // ⭐ Versi dengan spasi (`*OUT1 ON#`) DITOLAK perangkat — ini bug
        //   yang sempat ada dan harus dijaga oleh test.
        assertFalse(GateBarrierProtocol.openCommand(1).contains(" "))
        assertFalse(GateBarrierProtocol.closeCommand(1).contains(" "))
        assertFalse(GateBarrierProtocol.triggerCommand(1).contains(" "))
    }

    @Test
    fun `trigger command matches device contract`() {
        assertEquals("*TRIG1#", GateBarrierProtocol.triggerCommand(1))
    }

    @Test
    fun `channel outside range is rejected`() {
        var threw = false
        try {
            GateBarrierProtocol.openCommand(5)
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertTrue("channel 5 harus ditolak", threw)

        threw = false
        try {
            GateBarrierProtocol.openCommand(0)
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertTrue("channel 0 harus ditolak", threw)
    }

    @Test
    fun `known good responses are success`() {
        assertTrue(GateBarrierProtocol.isSuccess("OUTPUT ON OK"))
        assertTrue(GateBarrierProtocol.isSuccess("OUTPUT OFF OK"))
        assertTrue(GateBarrierProtocol.isSuccess("TRIGGER OK"))
        assertTrue(GateBarrierProtocol.isSuccess("  output on ok  "))
    }

    @Test
    fun `unknown or empty responses are failure`() {
        assertFalse(GateBarrierProtocol.isSuccess(null))
        assertFalse(GateBarrierProtocol.isSuccess(""))
        assertFalse(GateBarrierProtocol.isSuccess("ERROR"))
        assertFalse(GateBarrierProtocol.isSuccess("OUTPUT ON FAIL"))
    }

    @Test
    fun `standard response carries NO channel number`() {
        // ⭐ Respons perangkat = `OUTPUT ON OK` (tanpa nomor channel).
        assertNull(GateBarrierProtocol.channelFromResponse("OUTPUT ON OK"))
        assertNull(GateBarrierProtocol.channelFromResponse("OUTPUT OFF OK"))
        assertNull(GateBarrierProtocol.channelFromResponse("ERROR"))
        assertNull(GateBarrierProtocol.channelFromResponse(null))
    }

    @Test
    fun `channel parsed when response explicitly names it`() {
        // varian yang menyebut channel eksplisit tetap bisa diparse
        assertEquals(4, GateBarrierProtocol.channelFromResponse("OUTPUT4 OFF OK"))
        assertEquals(2, GateBarrierProtocol.channelFromResponse("OUTPUT2 ON OK"))
    }

    @Test
    fun `baud rate is 9600`() {
        assertEquals(9600, GateBarrierProtocol.BAUD_RATE)
    }

    // ══════════════════════════════════════════════════════════════════════
    // ⭐⭐⭐ RESPONS BOARD ASLI — terverifikasi di Gate P18Q (30 Des 2026)
    //
    // Data diambil dari device asli via ADB over TCP:
    //   printf '*OUT1ON#'  >&3  ->  *out1onok#
    //   printf '*OUT1OFF#' >&3  ->  *out1offok#
    //   printf '*TRIG1#'  >&3  ->  *trig1ok#
    //   printf '*OUT2OFF#' >&3  ->  *out2offok#
    //   printf '*OUT3OFF#' >&3  ->  *out3offok#
    //
    // BUG LAMA: parser mengira responsnya `OUTPUT ON OK` ⇒ tidak pernah cocok
    // ⇒ palang tidak pernah terbuka. Test di bawah mengunci format BENAR.
    // ══════════════════════════════════════════════════════════════════════

    @Test
    fun `respons board asli dibaca sebagai sukses`() {
        assertTrue(GateBarrierProtocol.isSuccess("*out1onok#"))
        assertTrue(GateBarrierProtocol.isSuccess("*out1offok#"))
        assertTrue(GateBarrierProtocol.isSuccess("*trig1ok#"))
        assertTrue(GateBarrierProtocol.isSuccess("*OUT1ONOK#"))
        assertTrue(GateBarrierProtocol.isSuccess("  *out1onok#  "))
    }

    @Test
    fun `respons board asli dicocokkan dengan perintahnya`() {
        assertTrue(
            GateBarrierProtocol.matchesCommand("*out1onok#", GateBarrierProtocol.openCommand(1)),
        )
        assertTrue(
            GateBarrierProtocol.matchesCommand("*out1offok#", GateBarrierProtocol.closeCommand(1)),
        )
        assertTrue(
            GateBarrierProtocol.matchesCommand("*trig1ok#", GateBarrierProtocol.triggerCommand(1)),
        )
    }

    @Test
    fun `respons channel lain DITOLAK fail closed`() {
        // ⭐ Kita minta channel 1, board menjawab channel 2 ⇒ GAGAL.
        assertFalse(
            GateBarrierProtocol.matchesCommand("*out2onok#", GateBarrierProtocol.openCommand(1)),
        )
        // ⭐ ON tidak boleh dianggap OFF.
        assertFalse(
            GateBarrierProtocol.matchesCommand("*out1onok#", GateBarrierProtocol.closeCommand(1)),
        )
        // ⭐ TRIG tidak boleh dianggap OPEN.
        assertFalse(
            GateBarrierProtocol.matchesCommand("*trig1ok#", GateBarrierProtocol.openCommand(1)),
        )
    }

    @Test
    fun `buffer berisi beberapa jawaban dicocokkan per perintah`() {
        // ⭐ Terukur di device: 3 jawaban datang dalam satu buffer.
        val buffer = "*out1onok#*out1offok#*trig1ok#"
        assertTrue(GateBarrierProtocol.matchesCommand(buffer, GateBarrierProtocol.openCommand(1)))
        assertTrue(GateBarrierProtocol.matchesCommand(buffer, GateBarrierProtocol.closeCommand(1)))
        assertTrue(GateBarrierProtocol.matchesCommand(buffer, GateBarrierProtocol.triggerCommand(1)))
        // ⭐ Channel 2 tidak ada di buffer ⇒ GAGAL.
        assertFalse(GateBarrierProtocol.matchesCommand(buffer, GateBarrierProtocol.openCommand(2)))
    }

    @Test
    fun `respons gagal atau tak dikenal ditolak`() {
        assertFalse(GateBarrierProtocol.matchesCommand(null, GateBarrierProtocol.openCommand(1)))
        assertFalse(GateBarrierProtocol.matchesCommand("", GateBarrierProtocol.openCommand(1)))
        assertFalse(GateBarrierProtocol.matchesCommand("ERROR", GateBarrierProtocol.openCommand(1)))
        assertFalse(
            GateBarrierProtocol.matchesCommand("*out1onerror#", GateBarrierProtocol.openCommand(1)),
        )
        assertFalse(
            GateBarrierProtocol.matchesCommand("*out1onok", GateBarrierProtocol.openCommand(1)),
        )
    }

    @Test
    fun `nomor channel terbaca dari respons board asli`() {
        assertEquals(1, GateBarrierProtocol.channelFromResponse("*out1onok#"))
        assertEquals(2, GateBarrierProtocol.channelFromResponse("*out2offok#"))
        assertEquals(3, GateBarrierProtocol.channelFromResponse("*out3offok#"))
        assertEquals(1, GateBarrierProtocol.channelFromResponse("*trig1ok#"))
        assertNull(GateBarrierProtocol.channelFromResponse("*out9onok#"))
    }

    @Test
    fun `token sukses diturunkan dari perintah`() {
        assertEquals("OUT1ONOK", GateBarrierProtocol.successToken("*OUT1ON#"))
        assertEquals("OUT2OFFOK", GateBarrierProtocol.successToken("*OUT2OFF#"))
        assertEquals("TRIG1OK", GateBarrierProtocol.successToken("*TRIG1#"))
        assertNull(GateBarrierProtocol.successToken("BUKA"))
    }
}
