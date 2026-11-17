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
}
