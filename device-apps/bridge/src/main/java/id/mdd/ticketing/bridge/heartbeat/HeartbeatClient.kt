package id.mdd.ticketing.bridge.heartbeat

import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * ⭐ F6.11 — Heartbeat bridge → server lisensi.
 *
 * Kontrak server (`POST /api/license/heartbeat`):
 *  - header `X-License-Device-Token: <device_secret>`
 *  - body JSON: `device_id` (wajib) + field kesehatan bridge
 *  - jawaban 200 `{ data: { device_id, last_seen_at, license_id } }`
 *  - 403 → perangkat dicabut · 404 → belum diaktivasi
 *
 * ⭐ **Device secret TIDAK PERNAH dicatat** ke log — hanya dikirim sebagai header.
 *
 * Transport di-inject → bisa diuji tanpa jaringan ✓.
 */
class HeartbeatClient(
    private val baseUrl: String,
    private val deviceId: String,
    private val deviceSecret: String,
    private val transport: Transport = UrlConnectionTransport(),
    private val timeoutMs: Int = 10_000,
) {

    /** Transport HTTP (di-inject agar bisa diuji). */
    interface Transport {
        /** @return kode HTTP + body (body boleh kosong). */
        fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int): HttpResult
    }

    /** Hasil HTTP minimal. */
    data class HttpResult(val status: Int, val body: String)

    /** Hasil heartbeat. */
    sealed interface Result {
        /** Server menerima (200). */
        data class Accepted(val status: Int) : Result

        /** Server menolak (403 dicabut / 404 belum aktivasi / lainnya). */
        data class Rejected(val status: Int) : Result

        /** Tidak ada jawaban (server mati / jaringan putus). */
        data class Unreachable(val reason: String) : Result
    }

    fun buildBody(health: BridgeHealth): String {
        val fields = LinkedHashMap<String, Any>(health.toMap())
        fields["device_id"] = deviceId

        return fields.entries.joinToString(prefix = "{", postfix = "}") { (key, value) ->
            val encoded = when (value) {
                is String -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
                is Boolean -> value.toString()
                is Int -> value.toString()
                else -> "\"\""
            }
            "\"$key\":$encoded"
        }
    }

    fun beat(health: BridgeHealth): Result {
        val url = baseUrl.trimEnd('/') + ENDPOINT

        return try {
            val response = transport.post(
                url = url,
                headers = mapOf(
                    "Content-Type" to "application/json",
                    "Accept" to "application/json",
                    DEVICE_TOKEN_HEADER to deviceSecret,
                ),
                body = buildBody(health),
                timeoutMs = timeoutMs,
            )

            when {
                response.status == 200 -> Result.Accepted(response.status)
                else -> Result.Rejected(response.status)
            }
        } catch (e: Exception) {
            // ⭐ Jaringan putus TIDAK boleh mematikan bridge — hanya dilaporkan.
            Result.Unreachable(e.javaClass.simpleName)
        }
    }

    companion object {
        const val ENDPOINT = "/api/license/heartbeat"
        const val DEVICE_TOKEN_HEADER = "X-License-Device-Token"
    }
}

/** Transport default: `HttpURLConnection` (aman untuk Android, tanpa dependency). */
class UrlConnectionTransport : HeartbeatClient.Transport {
    override fun post(
        url: String,
        headers: Map<String, String>,
        body: String,
        timeoutMs: Int,
    ): HeartbeatClient.HttpResult {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            doOutput = true
            headers.forEach { (key, value) -> setRequestProperty(key, value) }
        }

        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()

            return HeartbeatClient.HttpResult(status, text)
        } finally {
            connection.disconnect()
        }
    }
}
