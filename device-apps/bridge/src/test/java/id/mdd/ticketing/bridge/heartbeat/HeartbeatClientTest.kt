package id.mdd.ticketing.bridge.heartbeat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ F6.11 — Heartbeat bridge → server lisensi.
 */
class HeartbeatClientTest {

    private class FakeTransport(
        private val status: Int = 200,
        private val body: String = """{"data":{"device_id":"dev-1"}}""",
        private val error: Exception? = null,
    ) : HeartbeatClient.Transport {
        var lastUrl: String? = null
        var lastHeaders: Map<String, String> = emptyMap()
        var lastBody: String? = null

        override fun post(
            url: String,
            headers: Map<String, String>,
            body: String,
            timeoutMs: Int,
        ): HeartbeatClient.HttpResult {
            lastUrl = url
            lastHeaders = headers
            lastBody = body

            error?.let { throw it }

            return HeartbeatClient.HttpResult(status, body)
        }
    }

    private val health = BridgeHealth(
        readerOk = true,
        barrierOk = true,
        printerOk = false,
        mode = "gate",
        appVersion = "1.0.0",
    )

    @Test
    fun `body heartbeat memuat device id dan kesehatan bridge`() {
        val transport = FakeTransport()

        HeartbeatClient("https://server.test", "dev-1", "rahasia", transport).beat(health)

        val body = transport.lastBody.orEmpty()

        assertTrue(body.contains("\"device_id\":\"dev-1\""))
        assertTrue(body.contains("\"reader_ok\":true"))
        assertTrue(body.contains("\"barrier_ok\":true"))
        assertTrue(body.contains("\"printer_ok\":false"))
        assertTrue(body.contains("\"mode\":\"gate\""))
    }

    @Test
    fun `device secret hanya dikirim lewat header tidak di body`() {
        val transport = FakeTransport()

        HeartbeatClient("https://server.test", "dev-1", "rahasia-super", transport).beat(health)

        assertEquals("rahasia-super", transport.lastHeaders[HeartbeatClient.DEVICE_TOKEN_HEADER])
        assertFalse(
            "device secret tidak boleh bocor ke body",
            transport.lastBody.orEmpty().contains("rahasia-super"),
        )
    }

    @Test
    fun `endpoint heartbeat sesuai kontrak server`() {
        val transport = FakeTransport()

        HeartbeatClient("https://server.test/", "dev-1", "rahasia", transport).beat(health)

        assertEquals("https://server.test/api/license/heartbeat", transport.lastUrl)
    }

    @Test
    fun `server menerima berarti Accepted`() {
        val result = HeartbeatClient("https://server.test", "dev-1", "rahasia", FakeTransport(status = 200))
            .beat(health)

        assertTrue(result is HeartbeatClient.Result.Accepted)
    }

    @Test
    fun `perangkat dicabut berarti Rejected dengan status 403`() {
        val result = HeartbeatClient("https://server.test", "dev-1", "rahasia", FakeTransport(status = 403))
            .beat(health)

        assertTrue(result is HeartbeatClient.Result.Rejected)
        assertEquals(403, (result as HeartbeatClient.Result.Rejected).status)
    }

    @Test
    fun `server mati berarti Unreachable dan tidak melempar exception`() {
        val result = HeartbeatClient(
            "https://server.test",
            "dev-1",
            "rahasia",
            FakeTransport(error = java.net.SocketTimeoutException("timeout")),
        ).beat(health)

        assertTrue(result is HeartbeatClient.Result.Unreachable)
    }
}
