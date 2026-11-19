package id.mdd.ticketing.bridge.http

import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * ⭐ Server HTTP lokal bridge — tanpa dependency (JDK `ServerSocket` saja).
 *
 * Sasaran:
 *  - Hanya bind ke **loopback** (`127.0.0.1`) → tidak terekspos ke LAN.
 *  - Satu request per koneksi (`Connection: close`) → tidak perlu logika
 *    keep-alive yang rapuh.
 *  - Batas ukuran body → body raksasa tidak bisa membuat bridge kehabisan memori.
 */
class BridgeServer(
    private val router: BridgeRouter,
    private val port: Int = 0,
    private val bindAddress: InetAddress = InetAddress.getByName("127.0.0.1"),
    private val maxBodyBytes: Int = 64 * 1024,
) {
    private var serverSocket: ServerSocket? = null
    private var worker: Thread? = null

    @Volatile
    private var running = false

    /** Port yang benar-benar dipakai (berguna saat port 0 = ephemeral, untuk test). */
    val boundPort: Int
        get() = serverSocket?.localPort ?: -1

    val isRunning: Boolean
        get() = running

    /** Alamat yang di-bind (harus loopback — bridge tidak boleh terekspos ke LAN). */
    val boundAddress: String?
        get() = serverSocket?.inetAddress?.hostAddress

    /** @return port yang terikat */
    fun start(): Int {
        val socket = ServerSocket(port, 32, bindAddress)
        serverSocket = socket
        running = true
        worker = Thread({ acceptLoop(socket) }, "bridge-http").apply {
            isDaemon = true
            start()
        }
        return socket.localPort
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        worker?.join(500)
        worker = null
        serverSocket = null
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running) {
            try {
                socket.accept().use { client -> handleClient(client) }
            } catch (e: Exception) {
                if (!running) break
                // IOException lain (mis. reset connection) → lanjut layani.
            }
        }
    }

    private fun handleClient(client: Socket) {
        try {
            client.soTimeout = 5_000
            val input = client.getInputStream()

            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) {
                write(client.getOutputStream(), BridgeResponse.json(400, "{\"error\":\"bad_request\"}"))
                return
            }

            val method = parts[0].uppercase()
            val target = parts[1]
            val path = target.substringBefore("?")
            val query = target.substringAfter("?", "")

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx <= 0) continue
                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }

            val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
            if (contentLength > maxBodyBytes) {
                write(client.getOutputStream(), BridgeResponse.json(413, "{\"error\":\"body_too_large\"}"))
                return
            }

            val body = if (contentLength > 0) {
                val buffer = ByteArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val n = input.read(buffer, read, contentLength - read)
                    if (n <= 0) break
                    read += n
                }
                String(buffer, 0, read, Charsets.UTF_8)
            } else {
                ""
            }

            val request = BridgeRequest(
                method = method,
                path = path,
                query = query,
                headers = headers,
                body = body,
            )

            val response = router.handle(request)
            write(client.getOutputStream(), response)
        } catch (e: Exception) {
            runCatching {
                write(client.getOutputStream(), BridgeResponse.json(500, "{\"error\":\"internal_error\"}"))
            }
        } finally {
            runCatching { client.close() }
        }
    }

    /** Baca satu baris (tanpa `\r\n`). Byte-per-byte → lambat, tapi benar & sederhana. */
    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun write(out: OutputStream, response: BridgeResponse) {
        val body = response.body.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(response.status).append(' ').append(reason(response.status)).append("\r\n")
        sb.append("Content-Type: ").append(response.contentType).append("\r\n")
        sb.append("Content-Length: ").append(body.size).append("\r\n")
        sb.append("Connection: close\r\n")
        response.headers.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("\r\n")

        out.write(sb.toString().toByteArray(Charsets.UTF_8))
        if (body.isNotEmpty()) out.write(body)
        out.flush()
    }

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        204 -> "No Content"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        413 -> "Payload Too Large"
        500 -> "Internal Server Error"
        else -> "Status"
    }
}
