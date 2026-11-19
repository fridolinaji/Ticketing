package id.mdd.ticketing.bridge.http

/**
 * ⭐ CORS + Private Network Access untuk bridge lokal.
 *
 * Kenapa perlu:
 *  - Halaman web aplikasi (HTTPS) memanggil bridge di `127.0.0.1:8xxx` (HTTP)
 *    → browser memblokir sebagai "mixed content" kecuali CORS mengizinkan;
 *  - Chrome mengirim preflight `OPTIONS` → harus dijawab 204 + header CORS;
 *  - ⭐ `Access-Control-Allow-Private-Network: true` WAJIB untuk PNA:
 *    halaman publik/HTPS → jaringan privat (127.0.0.1) akan diblokir tanpa
 *    header ini.
 *
 * ⭐ Origin **whitelist** — bukan `*`. Tanpa whitelist, halaman web mana pun
 * di jaringan yang bisa dibuka browser tablet bisa memanggil bridge
 * (mis. membuka gerbang).
 */
class BridgeCors(private val allowedOrigins: Set<String>) {

    /** Origins yang boleh (tanpa trailing slash, lowercase). */
    val origins: Set<String> = allowedOrigins
        .mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() } }
        .map { it.lowercase().removeSuffix("/") }
        .toSet()

    fun isAllowed(origin: String?): Boolean {
        if (origin == null || origin.isBlank()) return false
        return origins.contains(origin.trim().lowercase().removeSuffix("/"))
    }

    /**
     * Header CORS untuk respons.
     *
     * @param origin origin pemanggil (dari header `Origin`)
     */
    fun headersFor(origin: String?): Map<String, String> {
        if (!isAllowed(origin)) return emptyMap()

        val normalized = origin!!.trim().lowercase().removeSuffix("/")

        return mapOf(
            "Access-Control-Allow-Origin" to normalized,
            "Access-Control-Allow-Methods" to "GET, POST, OPTIONS",
            "Access-Control-Allow-Headers" to "Content-Type, X-Bridge-Token",
            "Access-Control-Max-Age" to "600",
            // ⭐ Private Network Access (Chrome): halaman HTTPS → 127.0.0.1
            "Access-Control-Allow-Private-Network" to "true",
            "Vary" to "Origin",
        )
    }
}
