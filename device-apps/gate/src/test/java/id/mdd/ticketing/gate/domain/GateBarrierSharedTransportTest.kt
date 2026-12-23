package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.gate.hardware.BarrierTransport
import id.mdd.ticketing.gate.hardware.BarrierTransportHolder
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * ⭐⭐⭐ FASE 6 — transport Gate dan bridge harus **satu sumber kebenaran**.
 *
 * APK Gate memasang transport palang lewat [GateBarrierController]. Bridge
 * (server lokal untuk web app) hidup di proses yang sama dan **harus**
 * memakai transport itu — kalau tidak, web app dan APK bisa membuka palang
 * lewat jalur berbeda yang tidak sama-sama fail-closed.
 */
class GateBarrierSharedTransportTest {

    @After
    fun bersihkan() {
        GateBarrierController.installTransport(null)
        BarrierTransportHolder.clear()
    }

    @Test
    fun `install transport menaruh transport di holder bersama`() {
        val transport = BarrierTransport { "OUTPUT ON OK" }

        GateBarrierController.installTransport(transport)

        assertSame(transport, BarrierTransportHolder.transport)
    }

    @Test
    fun `transport controller dan holder selalu sama`() {
        GateBarrierController.installTransport(null)

        assertNull(BarrierTransportHolder.transport)
        assertNull(GateBarrierController.transport)

        val transport = BarrierTransport { "OUTPUT ON OK" }
        GateBarrierController.installTransport(transport)

        assertSame(transport, GateBarrierController.transport)
        assertSame(transport, BarrierTransportHolder.transport)
    }

    @Test
    fun `installer juga mendaftarkan transport ke holder`() {
        val transport = BarrierTransport { "OUTPUT ON OK" }
        GateBarrierInstaller.transportFactory = { transport }

        try {
            val status = GateBarrierInstaller.apply(
                GateBarrierInstaller.Settings(
                    serialPort = "/dev/ttyS2",
                    channel = 1,
                    openHoldMs = 5_000L,
                ),
            )

            assertNotNull(BarrierTransportHolder.transport)
            assertSame(transport, BarrierTransportHolder.transport)
            org.junit.Assert.assertTrue(status.transportInstalled)
        } finally {
            GateBarrierInstaller.transportFactory = null
        }
    }
}
