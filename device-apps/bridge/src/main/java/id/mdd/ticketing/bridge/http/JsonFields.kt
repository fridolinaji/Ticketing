package id.mdd.ticketing.bridge.http

/**
 * ⭐ F6.10 — Ekstraktor field JSON datar (tanpa dependency).
 *
 * ⭐ Sengaja **tidak** memakai `org.json`: di unit test Android, `org.json`
 * hanya stub yang mengembalikan default → hasil uji meaningless.
 * Bridge hanya butuh beberapa field sederhana dari body yang dikirim
 * halaman web (yang dibuat oleh server sendiri) ✓.
 */
object JsonFields {

    /** Ambil field string; null kalau tidak ada. */
    fun string(body: String, key: String): String? {
        val pattern = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\"([^\"]*)\"")
        return pattern.find(body)?.groupValues?.get(1)
    }

    /** Ambil field integer; null kalau tidak ada / bukan angka. */
    fun int(body: String, key: String): Int? {
        val pattern = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*(-?\\d+)")
        return pattern.find(body)?.groupValues?.get(1)?.toIntOrNull()
    }

    /** Ambil field boolean; null kalau tidak ada. */
    fun bool(body: String, key: String): Boolean? {
        val pattern = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*(true|false)")
        return pattern.find(body)?.groupValues?.get(1)?.toBooleanStrictOrNull()
    }

    /** Ambil array string sederhana (`["a","b"]`). */
    fun stringArray(body: String, key: String): List<String>? {
        val pattern = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\\[(.*?)]", RegexOption.DOT_MATCHES_ALL)
        val raw = pattern.find(body)?.groupValues?.get(1) ?: return null

        val items = Regex("\"([^\"]*)\"").findAll(raw).map { it.groupValues[1] }.toList()

        return items
    }
}
