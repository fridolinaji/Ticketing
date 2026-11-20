package id.mdd.ticketing.bridge.print

import java.net.InetSocketAddress
import java.net.Socket

/**
 * ⭐ F6.15 — Transport printer ESC/POS lewat TCP.
 *
 * Port **9100** = port standar *raw printing* yang dipakai hampir semua
 * printer struk kiosk (ESC/POS). PrinterOpened diWiFi/lan lokal ✓.
 *
 * ⭐ Tidak memakai API khusus Android → bisa diuji dengan `ServerSocket` lokal ✓.
 */
class TcpPrintTransport(
    private val host: String,
    private val port: Int = DEFAULT_PORT,
    private val timeoutMs: Int = 8_000,
    /** Set true kalau printer butuh handshake sebelum menerima data (mis. STAR). */
    private val handshake: ByteArray? = null,
) : PrintTransport {

    override fun send(bytes: ByteArray): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                socket.soTimeout = timeoutMs

                socket.getOutputStream().use { out ->
                    handshake?.let { out.write(it) }
                    out.write(bytes)
                    out.flush()
                }
            }

            true
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        const val DEFAULT_PORT = 9100
    }
}
