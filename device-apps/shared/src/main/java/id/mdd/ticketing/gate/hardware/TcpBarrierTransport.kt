package id.mdd.ticketing.gate.hardware

import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * ⭐⭐⭐ TRANSPORT PALANG via **TCP** — multi-media, tanpa root, tanpa NDK.
 *
 * 28 Des 2026 (Aji): palang harus **sustain di segala kondisi** ⇒ jangan hanya
 * bergantung pada satu media. Mode TCP juga membuat palang **bisa dibuktikan
 * tanpa perangkat asli** ( simulator `tools/barrier-sim/palang_sim.py` ).
 *
 * Kontrak `BarrierTransport`:
 *  · `send(command)` ⇒ respons mentah, atau `null` kalau tidak ada respons.
 *  · Penilaian sukses/tidak tetap milik `GateBarrierProtocol` / profil.
 */
class TcpBarrierTransport(
    private val host: String,
    private val port: Int,
    private val timeoutMs: Long = 1_200L,
    private val channelFactory: () -> ByteChannel = {
        SocketByteChannel(host, port, timeoutMs)
    },
) : BarrierTransport {

    /** ⭐ Endpoint untuk log/diagnostik (tanpa secret). */
    val endpoint: String get() = "$host:$port"

    @Volatile
    private var channel: ByteChannel? = null

    override fun send(command: String): String? {
        val ch = channel ?: channelFactory().also { channel = it }
        return try {
            ch.write(command)
            val response = ch.readUntil(TERMINATORS, timeoutMs)
            if (response == null) {
                // ⭐ Tidak ada respons ⇒ drop channel (bisa jadi koneksi putus).
                closeQuietly()
            }
            response
        } catch (e: Exception) {
            closeQuietly()
            null
        }
    }

    /** Tutup koneksi (dipanggil palang keluar / ganti kandidat). */
    fun close() = closeQuietly()

    private fun closeQuietly() {
        try {
            channel?.close()
        } catch (_: Exception) {
            // diam saja — palang wajib fail-closed, bukan crash
        } finally {
            channel = null
        }
    }

    companion object {
        /** ⭐ Terminator respons controller relay4. */
        val TERMINATORS: Set<Char> = setOf('#', '\n', '\r')
    }
}

/**
 * ⭐ Kanal byte abstracts (supaya I/O TCP bisa diuji di JVM tanpa jaringan).
 */
interface ByteChannel {
    fun write(text: String)
    fun readUntil(terminators: Set<Char>, timeoutMs: Long): String?
    fun close()
}

/**
 * ⭐ Implementasi kanal via socket TCP biasa.
 */
class SocketByteChannel(
    private val host: String,
    private val port: Int,
    private val connectTimeoutMs: Long = 1_500L,
) : ByteChannel {

    private var socket: Socket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    private fun ensureOpen() {
        if (socket?.isConnected == true && !socket!!.isClosed) return
        val s = Socket()
        s.connect(InetSocketAddress(host, port), connectTimeoutMs.toInt())
        s.soTimeout = 1_000
        socket = s
        input = s.getInputStream()
        output = s.getOutputStream()
    }

    override fun write(text: String) {
        ensureOpen()
        val out = output ?: throw IllegalStateException("channel belum terbuka")
        out.write(text.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    override fun readUntil(terminators: Set<Char>, timeoutMs: Long): String? {
        ensureOpen()
        val inp = input ?: throw IllegalStateException("channel belum terbuka")
        val deadline = System.currentTimeMillis() + timeoutMs
        val sb = StringBuilder()
        while (System.currentTimeMillis() < deadline) {
            val b = inp.read()
            if (b < 0) break
            val ch = b.toChar()
            sb.append(ch)
            if (terminators.contains(ch)) break
        }
        return sb.toString().takeIf { it.isNotBlank() }
    }

    override fun close() {
        runCatching { socket?.close() }
        socket = null
        input = null
        output = null
    }
}
