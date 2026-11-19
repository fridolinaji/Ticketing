package id.mdd.ticketing.bridge

import id.mdd.ticketing.bridge.http.BridgeCors
import id.mdd.ticketing.bridge.http.BridgeHandler
import id.mdd.ticketing.bridge.http.BridgeRequest
import id.mdd.ticketing.bridge.http.BridgeResponse
import id.mdd.ticketing.bridge.http.BridgeRoute
import id.mdd.ticketing.bridge.http.BridgeRouter
import id.mdd.ticketing.bridge.http.BridgeServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Socket

/**
 * ⭐ F6.9 — Kernel HTTP bridge (tanpa hardware).
 *
 * Yang dikunci:
 *  1. `GET /health` → 200 JSON.
 *  2. `POST` dengan body non-JSON → 400.
 *  3. Preflight `OPTIONS` → 204 + header CORS + `Access-Control-Allow-Private-Network`.
 *  4. Origin di luar whitelist → tidak dapat header CORS (403).
 *  5. Mode gating: endpoint mode lain → 403 (gate ≠ loket).
 *  6. Auth token bridge (bridge hidup di LAN) → 401 tanpa/salah token.
 *  7. Bridge hanya bind ke loopback (tidak terekspos ke LAN).
 */
class BridgeServerTest {

    private var server: BridgeServer? = null

    private val appOrigin = "https://ticketing.onsite.local"

    @After
    fun tearDown() {
        server?.stop()
        server = null
    }

    private fun startServer(mode: BridgeMode, token: String? = null): BridgeServer {
        val cors = BridgeCors(setOf(appOrigin))

        val routes = listOf(
            BridgeRoute(
                path = "/health",
                method = "GET",
                allowedModes = setOf(BridgeMode.GATE, BridgeMode.LOKET),
                requireAuth = false,
                handler = BridgeHandler { request ->
                    BridgeResponse.json(200, "{\"status\":\"ok\",\"mode\":\"${mode.name.lowercase()}\"}")
                },
            ),
            BridgeRoute(
                path = "/card/read",
                method = "POST",
                allowedModes = setOf(BridgeMode.GATE, BridgeMode.LOKET),
                handler = BridgeHandler { request ->
                    if (!request.isJsonBody()) {
                        BridgeResponse.json(400, "{\"error\":\"invalid_body\"}")
                    } else {
                        BridgeResponse.json(200, "{\"uid\":\"AA:BB:CC\"}")
                    }
                },
            ),
            BridgeRoute(
                path = "/barrier/open",
                method = "POST",
                allowedModes = setOf(BridgeMode.GATE),
                handler = BridgeHandler { BridgeResponse.json(200, "{\"opened\":true}") },
            ),
            BridgeRoute(
                path = "/print/receipt",
                method = "POST",
                allowedModes = setOf(BridgeMode.LOKET),
                handler = BridgeHandler { BridgeResponse.json(200, "{\"printed\":true}") },
            ),
        )

        val router = BridgeRouter(mode = mode, cors = cors, authToken = token, routes = routes)
        val s = BridgeServer(router = router, port = 0)
        s.start()
        server = s
        return s
    }

    private data class Result(val status: Int, val body: String, val headers: Map<String, String>)

    /**
     * ⭐ Raw socket (bukan HttpURLConnection).
     *
     *  - `HttpURLConnection` **tidak mendukung** method `OPTIONS` (butuh preflight).
     *  - `java.net.http.HttpClient` **tidak ada** di classpath Android (android.jar).
     *  → raw socket: cara yang works di keduanya (JVM & Android).
     */
    private fun call(
        s: BridgeServer,
        method: String,
        path: String,
        body: String? = null,
        origin: String? = appOrigin,
        token: String? = null,
    ): Result {
        Socket("127.0.0.1", s.boundPort).use { socket ->
            socket.soTimeout = 5_000

            val bodyBytes = body?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
            val sb = StringBuilder()
            sb.append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
            sb.append("Host: 127.0.0.1:").append(s.boundPort).append("\r\n")
            if (origin != null) sb.append("Origin: ").append(origin).append("\r\n")
            if (token != null) sb.append("X-Bridge-Token: ").append(token).append("\r\n")
            if (body != null) sb.append("Content-Type: application/json\r\n")
            sb.append("Content-Length: ").append(bodyBytes.size).append("\r\n")
            sb.append("Connection: close\r\n\r\n")

            val out = socket.getOutputStream()
            out.write(sb.toString().toByteArray(Charsets.UTF_8))
            if (body != null) out.write(bodyBytes)
            out.flush()

            val raw = socket.getInputStream().bufferedReader(Charsets.UTF_8).readText()

            val split = raw.split("\r\n\r\n", limit = 2)
            val headerLines = split[0].split("\r\n")
            val status = headerLines[0].split(" ").getOrNull(1)?.toIntOrNull() ?: 0
            val headers = headerLines.drop(1).mapNotNull { line ->
                val idx = line.indexOf(':')
                if (idx <= 0) null else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
            }.toMap()
            val bodyText = split.getOrNull(1) ?: ""

            return Result(status, bodyText, headers)
        }
    }

    @Test
    fun `health mengembalikan 200 json`() {
        val s = startServer(BridgeMode.GATE)

        val res = call(s, "GET", "/health")

        assertEquals(200, res.status)
        assertTrue(res.body.contains("\"status\":\"ok\""))
        assertTrue(res.headers["Content-Type"]?.contains("application/json") == true)
    }

    @Test
    fun `post dengan body bukan json mengembalikan 400`() {
        val s = startServer(BridgeMode.GATE)

        val res = call(s, "POST", "/card/read", body = "bukan json sama sekali")

        assertEquals(400, res.status)
        assertTrue(res.body.contains("invalid_body"))
    }

    @Test
    fun `post dengan body json valid diterima`() {
        val s = startServer(BridgeMode.GATE)

        val res = call(s, "POST", "/card/read", body = "{\"slot\":1}")

        assertEquals(200, res.status)
    }

    @Test
    fun `preflight options mengembalikan 204 dengan header cors dan private network`() {
        val s = startServer(BridgeMode.GATE)

        val res = call(s, "OPTIONS", "/card/read")

        assertEquals(204, res.status)
        assertEquals(appOrigin, res.headers["Access-Control-Allow-Origin"])
        assertEquals("true", res.headers["Access-Control-Allow-Private-Network"])
        assertTrue(res.headers["Access-Control-Allow-Methods"]?.contains("POST") == true)
    }

    @Test
    fun `origin di luar whitelist tidak mendapat header cors`() {
        val s = startServer(BridgeMode.GATE)

        val res = call(s, "OPTIONS", "/card/read", origin = "https://evil.example")

        assertEquals(403, res.status)
        assertNull(res.headers["Access-Control-Allow-Origin"])
    }

    @Test
    fun `endpoint loket ditolak di mode gate`() {
        val s = startServer(BridgeMode.GATE)

        val res = call(s, "POST", "/print/receipt", body = "{}")

        assertEquals(403, res.status)
        assertTrue(res.body.contains("mode_not_allowed"))
    }

    @Test
    fun `endpoint gate ditolak di mode loket`() {
        val s = startServer(BridgeMode.LOKET)

        val res = call(s, "POST", "/barrier/open", body = "{}")

        assertEquals(403, res.status)
        assertTrue(res.body.contains("mode_not_allowed"))
    }

    @Test
    fun `tanpa token yang benar permintaan ditolak`() {
        val s = startServer(BridgeMode.GATE, token = "token-rahasia")

        val without = call(s, "POST", "/card/read", body = "{}")
        assertEquals(401, without.status)

        val wrong = call(s, "POST", "/card/read", body = "{}", token = "token-salah")
        assertEquals(401, wrong.status)
    }

    @Test
    fun `dengan token benar permintaan diterima`() {
        val s = startServer(BridgeMode.GATE, token = "token-rahasia")

        val res = call(s, "POST", "/card/read", body = "{}", token = "token-rahasia")

        assertEquals(200, res.status)
    }

    @Test
    fun `health tidak butuh token`() {
        val s = startServer(BridgeMode.GATE, token = "token-rahasia")

        val res = call(s, "GET", "/health")

        assertEquals(200, res.status)
    }

    @Test
    fun `route tak dikenal mengembalikan 404`() {
        val s = startServer(BridgeMode.GATE)

        val res = call(s, "GET", "/entah")

        assertEquals(404, res.status)
    }

    @Test
    fun `bridge hanya bind ke loopback`() {
        val s = startServer(BridgeMode.GATE)

        assertEquals("127.0.0.1", s.boundAddress)
        assertFalse(s.boundAddress?.startsWith("0.0.0.0") == true)
    }
}
