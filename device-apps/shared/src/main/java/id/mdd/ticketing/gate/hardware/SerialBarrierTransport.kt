package id.mdd.ticketing.gate.hardware

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.Method

/**
 * ⭐⭐⭐ TRANSPORT PALANG via **device node serial** — multi-mekanisme, tanpa root.
 *
 * 28 Des 2026 (Aji): palang harus **sustain di segala kondisi**.
 *
 * ─────────────────────────────────────────────────────────────────────────
 * ⚠️ Kenapa butuh 3 mekanisme?
 * Tablet Gate asli (recon 11 Nov 2026): app vendor **berhasil** membuka
 * `/dev/ttyS2` sebagai app biasa (non-root) ⇒ hambatannya cuma izin file
 * (DAC), bukan root. Tapi **cara** membukanya berbeda per firmware:
 *
 *  1. ⭐ **Platform API `android.serialport.SerialPort`** (MediaTek) — **persis**
 *     yang dipakai vendor (`p18qlib.serial.SerialDevice`) ⇒ peluang berhasil
 *     tertinggi. API ini **tidak terdokumentasi** ⇒ diakses lewat refleksi.
 *  2. **Ndk/JNI + termios** — andal & lintas firmware, tapi perlu CMake baru.
 *  3. **File I/O mentah** (`FileInputStream`/`FileOutputStream`) — tanpa set baud;
 *     hanya andal kalau driver sudah default 9600 (mis. USB-serial CH340).
 *
 * Mekanisme dipilih **otomatis**: coba 1 → 2 → 3, ambil yang pertama berhasil.
 */
class SerialBarrierTransport(
    private val portPath: String,
    private val baud: Int = 9_600,
    private val timeoutMs: Long = 1_200L,
    /** ⭐ Injeksi untuk test JVM (default = mekanisme nyata). */
    private val opener: (String, Int, Long) -> SerialPortHandle? = { p, b, t ->
        openBestEffort(p, b, t)
    },
) : BarrierTransport {

    /** ⭐ Port device node (untuk diagnostik). */
    val port: String get() = portPath

    /** ⭐ Mekanisme yang berhasil dipakai (null = belum ada). */
    @Volatile
    var mechanism: String? = null
        private set

    @Volatile
    private var handle: SerialPortHandle? = null

    override fun send(command: String): String? {
        val h = handle ?: opener(portPath, baud, timeoutMs)?.also {
            handle = it
            mechanism = it.mechanism
        } ?: return null
        return try {
            h.write(command)
            val raw = h.readUntil(TcpBarrierTransport.TERMINATORS, timeoutMs)
            if (raw == null) closeQuietly()
            raw
        } catch (e: Exception) {
            closeQuietly()
            null
        }
    }

    /** Tutup handle (palang keluar / ganti kandidat). */
    fun close() = closeQuietly()

    private fun closeQuietly() {
        try {
            handle?.close()
        } catch (_: Exception) {
            // fail-closed, bukan crash
        } finally {
            handle = null
        }
    }

    companion object {
        /**
         * ⭐ Coba platform API MediaTek → file I/O mentah.
         * (Mekanisme NDK/JNI menyusul bila terbukti dibutuhkan.)
         */
        fun openBestEffort(portPath: String, baud: Int, timeoutMs: Long): SerialPortHandle? {
            PlatformSerialPort.open(portPath, baud)?.let { return it }
            return RawFileSerialPort.open(portPath, timeoutMs)
        }
    }
}

/**
 * ⭐ Handle port serial — implementasi bisa platform API, NDK, atau file mentah.
 */
interface SerialPortHandle {
    /** ⭐ Nama mekanisme (untuk diagnostik). */
    val mechanism: String

    fun write(text: String)
    fun readUntil(terminators: Set<Char>, timeoutMs: Long): String?
    fun close()
}

/**
 * ⭐⭐ Platform API tersembunyi `android.serialport.SerialPort` (MediaTek).
 *
 * Vendor memakai: `p18qlib.serial.SerialDevice` → `com.decard.driver.utils
 * .SerialPortFinder`. API platform-nya:
 * `android.serialport.SerialPort.open(String path, int baud)` → instance
 * dengan `read(byte[])`, `write(byte[])`, `close()`.
 *
 * ⚠️ API **tidak terdokumentasi publik** ⇒ diakses lewat refleksi & dipakai
 * hanya kalau kelasnya benar-benar ada di firmware.
 */
object PlatformSerialPort {

    private const val CLASS_NAME = "android.serialport.SerialPort"

    /** ⭐ Apakah API platform tersedia di firmware ini? */
    fun isAvailable(): Boolean = runCatching {
        Class.forName(CLASS_NAME)
        true
    }.getOrDefault(false)

    /** ⭐ Buka port lewat platform API (null kalau tidak tersedia/gagal). */
    fun open(portPath: String, baud: Int): SerialPortHandle? = runCatching {
        val clazz = Class.forName(CLASS_NAME)
        val open: Method = clazz.getMethod("open", String::class.java, Int::class.javaPrimitiveType)
        val instance = open.invoke(null, portPath, baud) ?: return null

        object : SerialPortHandle {
            override val mechanism: String = "platform_serialport"

            override fun write(text: String) {
                val bytes = text.toByteArray(Charsets.UTF_8)
                val m = instance.javaClass.methods.firstOrNull { it.name == "write" && it.parameterCount == 1 }
                    ?: return
                m.invoke(instance, bytes)
            }

            override fun readUntil(terminators: Set<Char>, timeoutMs: Long): String? {
                val read = instance.javaClass.methods.firstOrNull { it.name == "read" && it.parameterCount == 1 }
                    ?: return null
                val buffer = ByteArray(256)
                val sb = StringBuilder()
                val deadline = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < deadline) {
                    val n = read.invoke(instance, buffer) as? Int ?: break
                    if (n <= 0) continue
                    for (i in 0 until n) {
                        val ch = buffer[i].toInt().toChar()
                        sb.append(ch)
                        if (terminators.contains(ch)) return sb.toString()
                    }
                }
                return sb.toString().takeIf { it.isNotBlank() }
            }

            override fun close() {
                runCatching {
                    instance.javaClass.methods.firstOrNull { it.name == "close" }?.invoke(instance)
                }
            }
        }
    }.getOrNull()
}

/**
 * ⭐ Fallback terakhir: I/O file mentah ke device node.
 *
 * ⚠️ Tidak bisa mengatur baud ⇒ hanya andal bila driver sudah default
 * (mis. USB-serial CH340/FTDI ⇒ baudRi set driver).
 */
object RawFileSerialPort {
    fun open(portPath: String, timeoutMs: Long): SerialPortHandle? = runCatching {
        val file = File(portPath)
        if (!file.exists() || !file.canWrite()) return null
        val input: InputStream = FileInputStream(file)
        val output: OutputStream = FileOutputStream(file)

        object : SerialPortHandle {
            override val mechanism: String = "raw_file"

            override fun write(text: String) {
                output.write(text.toByteArray(Charsets.UTF_8))
                output.flush()
            }

            override fun readUntil(terminators: Set<Char>, timeoutMs: Long): String? {
                val buffer = ByteArray(256)
                val sb = StringBuilder()
                val deadline = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < deadline) {
                    val n = input.read(buffer)
                    if (n <= 0) continue
                    for (i in 0 until n) {
                        val ch = buffer[i].toInt().toChar()
                        sb.append(ch)
                        if (terminators.contains(ch)) return sb.toString()
                    }
                }
                return sb.toString().takeIf { it.isNotBlank() }
            }

            override fun close() {
                runCatching { input.close() }
                runCatching { output.close() }
            }
        }
    }.getOrNull()
}
