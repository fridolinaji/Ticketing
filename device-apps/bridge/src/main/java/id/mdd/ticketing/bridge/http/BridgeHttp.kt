package id.mdd.ticketing.bridge.http

/**
 * ⭐ Request HTTP yang sudah di-parse (minimal, tanpa dependency).
 *
 * Bridge memakai `java.net.ServerSocket` langsung — tanpa library HTTP —
 * supaya APK bridge tetap kecil dan permukaannya sekecil mungkin.
 */
data class BridgeRequest(
    val method: String,
    val path: String,
    val query: String = "",
    /** Header dengan key lowercase. */
    val headers: Map<String, String> = emptyMap(),
    val body: String = "",
) {
    fun header(name: String): String? = headers[name.lowercase()]

    /** Body harus JSON valid (bridge hanya menerima JSON). */
    fun isJsonBody(): Boolean {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return false
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return false
        return try {
            // Validasi struktur minimum: brace kurung harus seimbang.
            var depth = 0
            var inString = false
            var escaped = false
            for (ch in trimmed) {
                if (inString) {
                    when {
                        escaped -> escaped = false
                        ch == '\\' -> escaped = true
                        ch == '"' -> inString = false
                    }
                    continue
                }
                when (ch) {
                    '"' -> inString = true
                    '{', '[' -> depth++
                    '}', ']' -> depth--
                }
            }
            !inString && depth == 0
        } catch (_: Exception) {
            false
        }
    }
}

/**
 * ⭐ Response HTTP (minimal).
 */
data class BridgeResponse(
    val status: Int,
    val body: String = "",
    val headers: Map<String, String> = emptyMap(),
    val contentType: String = "application/json",
) {
    companion object {
        fun json(status: Int, body: String): BridgeResponse =
            BridgeResponse(status, body, emptyMap(), "application/json")

        fun noContent(): BridgeResponse = BridgeResponse(204, "", emptyMap(), "text/plain")
    }
}
