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
    /**
     * ⭐⭐⭐ Deadline **pendek** untuk probe/pemindaian kandidat.
     *
     * 30 Des 2026: karena channel palang bisa 1/2/3 dan baud bisa berbeda,
     * kandidat yang diprobe bertambah banyak. Probe tidak butuh jawaban
     * lengkap — cukup tahu "port ini hidup di baud ini". 400 ms cukup
     * untuk board yang sehat, dan membuat pemindaian penuh tetap cepat.
     */
    private val probeTimeoutMs: Long = 400L,
    /** ⭐ Injeksi untuk test JVM (default = mekanisme nyata). */
    private val opener: (String, Int, Long) -> SerialPortHandle? = { p, b, t ->
        openBestEffort(p, b, t)
    },
) : BarrierTransport, ProbeableBarrierTransport {

    /** ⭐ Port device node (untuk diagnostik). */
    val port: String get() = portPath

    /** ⭐ Baud rate yang dipakai (untuk diagnostik). */
    val baudRate: Int get() = baud

    /** ⭐ Mekanisme yang berhasil dipakai (null = belum ada). */
    @Volatile
    var mechanism: String? = null
        private set

    @Volatile
    private var handle: SerialPortHandle? = null

    override fun send(command: String): String? = exchange(command, timeoutMs)

    /**
     * ⭐ Probe dengan deadline pendek — untuk memindai kandidat (port × baud ×
     * channel) tanpa menunggu terlalu lama per kandidat.
     */
    override fun probe(command: String): String? = exchange(command, probeTimeoutMs)

    /** ⭐ Tukar perintah & baca balasan dengan deadline tertentu. */
    private fun exchange(command: String, waitMs: Long): String? {
        val h = handle ?: opener(portPath, baud, timeoutMs)?.also {
            handle = it
            mechanism = it.mechanism
        } ?: return null
        return try {
            h.write(command)
            val raw = h.readUntil(TcpBarrierTransport.TERMINATORS, waitMs)
            // ⭐⭐⭐ 30 Des 2026 — JANGAN tutup port saat respons null.
            //
            // Bug lama: `if (raw == null) closeQuietly()` ⇒ setiap percobaan
            // membuka port BARU dari nol ⇒ papan relay tak pernah "dengar"
            // perintah di port yang sama ⇒ gagal tanpa akhir.
            //
            // Sekarang: port tetap terbuka + reader thread tetap hidup ⇒
            // jawaban yang datang telat tetap di buffer ⇒ percobaan berikutnya
            // langsung menemukannya.
            //
            // ⚠️ Port hanya ditutup kalau `write`/`read` melempar exception.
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

            /** ⭐⭐⭐ Reader thread + buffer persisten (30 Des 2026). */
            private val lock = Object()
            private val buffer = StringBuilder()
            private var readerStarted = false

            override fun write(text: String) {
                val bytes = text.toByteArray(Charsets.UTF_8)
                val m = instance.javaClass.methods.firstOrNull { it.name == "write" && it.parameterCount == 1 }
                    ?: return
                m.invoke(instance, bytes)
            }

            /**
             * ⭐⭐⭐ Tunggu balasan **tanpa memblokir lebih lama dari deadline**.
             *
             * ⚠️ Bug lama (30 Des 2026): `read(byte[])` library
             * `android.serialport` itu **BLOCKING tanpa timeout** ⇒
             * `while (now < deadline)` tidak pernah sempat di-break ⇒ read
             * menggantung selamanya ⇒ controller dipotong di 1200 ms ⇒
             * **"Gerbang tidak merespons dalam 1200 ms"** di Gate asli
             * Decard P18Q (20:56 WIB).
             *
             * ✅ Fix: `read()` dipindah ke **thread background** (pola yang
             * sama dipakai app vendor DECARD: `SerialDevice.f$0/f$1` →
             * `onSerialRead`). `readUntil` hanya **menunggu** baris di buffer
             * sampai deadline.
             *
             * ⭐ Jawaban yang datang **setelah deadline TIDAK dibuang** — tetap
             * di buffer ⇒ percobaan berikutnya langsung menemukannya ⇒ board
             * yang lambat tetap bisa membuka palang.
             */
            override fun readUntil(terminators: Set<Char>, timeoutMs: Long): String? {
                startReader(terminators)
                val deadline = System.currentTimeMillis() + timeoutMs
                synchronized(lock) {
                    while (true) {
                        val idx = buffer.indexOfFirst { terminators.contains(it) }
                        if (idx >= 0) {
                            val out = buffer.substring(0, idx + 1)
                            buffer.delete(0, idx + 1)
                            return out
                        }
                        val sisa = deadline - System.currentTimeMillis()
                        if (sisa <= 0L) return null
                        lock.wait(sisa)
                    }
                }
            }

            /** ⭐ Mulai thread pembaca (hanya sekali per handle). */
            private fun startReader(terminators: Set<Char>) {
                synchronized(lock) {
                    if (readerStarted) return
                    readerStarted = true
                }
                val read = instance.javaClass.methods.firstOrNull { it.name == "read" && it.parameterCount == 1 }
                    ?: return
                Thread({
                    val buf = ByteArray(256)
                    try {
                        while (true) {
                            val n = read.invoke(instance, buf) as? Int ?: break
                            if (n <= 0) continue
                            synchronized(lock) {
                                for (i in 0 until n) buffer.append(buf[i].toInt().toChar())
                                lock.notifyAll()
                            }
                        }
                    } catch (_: Throwable) {
                        // port ditutup / error ⇒ thread berhenti (fail-closed)
                    }
                }, "barrier-serial-reader").apply {
                    isDaemon = true
                    start()
                }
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

            /** ⭐⭐⭐ Reader thread + buffer persisten (30 Des 2026). */
            private val lock = Object()
            private val buffer = StringBuilder()
            private var readerStarted = false

            override fun write(text: String) {
                output.write(text.toByteArray(Charsets.UTF_8))
                output.flush()
            }

            /**
             * ⭐⭐⭐ Sama seperti versi platform API: `InputStream.read()` itu
             * **BLOCKING** ⇒ deadline tidak bisa memutus ⇒ port menggantung.
             * Fix: baca di thread background, tunggu baris di buffer sampai
             * deadline, dan **jangan buang** jawaban yang datang telat.
             */
            override fun readUntil(terminators: Set<Char>, timeoutMs: Long): String? {
                startReader()
                val deadline = System.currentTimeMillis() + timeoutMs
                synchronized(lock) {
                    while (true) {
                        val idx = buffer.indexOfFirst { terminators.contains(it) }
                        if (idx >= 0) {
                            val out = buffer.substring(0, idx + 1)
                            buffer.delete(0, idx + 1)
                            return out
                        }
                        val sisa = deadline - System.currentTimeMillis()
                        if (sisa <= 0L) return null
                        lock.wait(sisa)
                    }
                }
            }

            /** ⭐ Mulai thread pembaca (hanya sekali per handle). */
            private fun startReader() {
                synchronized(lock) {
                    if (readerStarted) return
                    readerStarted = true
                }
                Thread({
                    val buf = ByteArray(256)
                    try {
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) continue
                            synchronized(lock) {
                                for (i in 0 until n) buffer.append(buf[i].toInt().toChar())
                                lock.notifyAll()
                            }
                        }
                    } catch (_: Throwable) {
                        // port ditutup / error ⇒ thread berhenti (fail-closed)
                    }
                }, "barrier-serial-reader").apply {
                    isDaemon = true
                    start()
                }
            }

            override fun close() {
                runCatching { input.close() }
                runCatching { output.close() }
            }
        }
    }.getOrNull()
}
