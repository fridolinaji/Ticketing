package id.mdd.ticketing.bridge.http

import id.mdd.ticketing.bridge.BridgeMode
import java.security.MessageDigest

/** Handler satu endpoint. */
fun interface BridgeHandler {
    fun handle(request: BridgeRequest): BridgeResponse
}

/**
 * Satu route bridge: path + method + mode yang boleh + handler.
 */
data class BridgeRoute(
    val path: String,
    val method: String,
    val allowedModes: Set<BridgeMode>,
    val handler: BridgeHandler,
    /** Endpoint health boleh tanpa token (dipakai halaman web saat cek koneksi). */
    val requireAuth: Boolean = true,
)

/**
 * ⭐ Router bridge: routing + CORS + mode gating + auth token.
 *
 * Aturan (fail-closed):
 *  1. Preflight `OPTIONS` → 204 + header CORS (tanpa auth — browser tidak
 *     mengirim header kustom saat preflight).
 *  2. Route tak dikenal → 404.
 *  3. **Mode gating**: endpoint milik mode lain → 403.
 *  4. **Auth token**: bridge hidup di LAN → tanpa token, halaman web mana pun
 *     yang bisa dibuka di tablet bisa memanggilnya (mis. membuka gerbang).
 *     Token wajib kalau dikonfigurasi.
 */
class BridgeRouter(
    private val mode: BridgeMode,
    private val cors: BridgeCors,
    private val authToken: String? = null,
    private val routes: List<BridgeRoute> = emptyList(),
) {
    fun handle(request: BridgeRequest): BridgeResponse {
        val origin = request.header("origin")

        // 1. Preflight
        if (request.method == "OPTIONS") {
            val headers = cors.headersFor(origin)
            if (headers.isEmpty()) {
                return BridgeResponse.json(403, "{\"error\":\"origin_not_allowed\"}")
            }
            return BridgeResponse(204, "", headers, "text/plain")
        }

        // 2. Route
        val route = routes.firstOrNull {
            it.path == request.path && it.method.equals(request.method, ignoreCase = true)
        } ?: return withCors(BridgeResponse.json(404, "{\"error\":\"not_found\"}"), origin)

        // 3. Mode gating
        if (!route.allowedModes.contains(mode)) {
            return withCors(BridgeResponse.json(403, "{\"error\":\"mode_not_allowed\"}"), origin)
        }

        // 4. Auth
        if (route.requireAuth && authToken != null && authToken.isNotEmpty()) {
            val provided = request.header("x-bridge-token")
            if (provided == null || !constantTimeEquals(provided, authToken)) {
                return withCors(BridgeResponse.json(401, "{\"error\":\"unauthorized\"}"), origin)
            }
        }

        // 5. Handler
        return withCors(route.handler.handle(request), origin)
    }

    private fun withCors(response: BridgeResponse, origin: String?): BridgeResponse {
        val corsHeaders = cors.headersFor(origin)
        if (corsHeaders.isEmpty()) return response
        return response.copy(headers = response.headers + corsHeaders)
    }

    /** Perbandingan waktu-tetap (tidak membocorkan panjang/isi token lewat timing). */
    private fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
}
