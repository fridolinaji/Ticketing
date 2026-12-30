package id.mdd.ticketing.gate.hardware

import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * ⭐⭐⭐ DIAGNOSIS PALANG & READER **TANPA ADB / TANPA USB** (30 Des 2026).
 *
 * ⭐ Latar belakang — Gate asli Decard P18Q:
 *  · port USB device **tertutup** ⇒ ADB via USB mustahil;
 *  · `adb shell` tidak bisa dijalankan ⇒ `gate-barrier-test.sh` tidak bisa dipakai;
 *  · tapi app kita **sudah** bisa POST ke server (lewat WiFi) ⇒
 *    **server = saluran telemetri**.
 *
 * ⇒ Solusi: app ini melakukan probe sendiri di device, lalu **mengirim laporan
 *   mentahnya ke server**. Teknisi cukup menekan 1 tombol; tidak perlu kabel.
 *
 * ⭐⭐⭐ Yang DICATAT (ini inti diagnostiknya):
 *  · setiap node device: ada? bisa baca? bisa tulis?
 *  · setiap kandidat (port × baud × channel):
 *      - **alasan gagal buka** (`Permission denied` / `No such file or directory` /
 *        `Device or resource busy`) — ini yang selama ini HILANG,
 *      - jumlah byte yang benar-benar ditulis,
 *      - **respons mentah** board (hex + teks).
 *
 * ⭐ Perintah yang dikirim hanya `*OUT<n>OFF#` (perintah **tutup**) ⇒ aman:
 * probe ini tidak pernah membuka palang.
 */
object GateDiagnosticsCollector {

    private const val TAG = "GateDiagnostics"

    /** ⭐ Port yang dicoba (urutan Likely). */
    private val PORTS = listOf(
        "/dev/ttyS2", // default vendor (GATE_INTERFACE_PORT)
        "/dev/ttyS1",
        "/dev/ttyS3",
        "/dev/ttyS0",
        "/dev/ttyHSL1",
        "/dev/ttyHSL2",
        "/dev/ttyHSL3",
        "/dev/ttyUSB0",
    )

    /** ⭐ Baud yang dicoba. */
    private val BAUDS = listOf(9600, 115200, 19200, 38400, 57600)

    /** ⭐ Channel relay — vendor mendukung **1..4** ("OUT 1".."OUT 4"). */
    private val CHANNELS = listOf(1, 2, 3, 4)

    /** ⭐ Node reader on-board DECARD (SPI, bukan TTY). */
    private val READER_NODES = listOf("/dev/dc_spi32765.0")

    /**
     * Jalankan diagnosa penuh.
     *
     * @param deadlineMs deadline baca per kandidat (ms)
     * @param maxCandidates batas kandidat agar diagnosa tidak terlalu lama
     * @return laporan teks (siap dikirim ke server)
     */
    fun collect(deadlineMs: Long = 400L, maxCandidates: Int = 60): String {
        val sb = StringBuilder()
        sb.append("=== DIAGNOSIS PALANG/READER ").append(ts()).append(" ===\n")

        sb.append("\n[1] NODE DEVICE\n")
        for (p in PORTS + READER_NODES) {
            val f = File(p)
            if (!f.exists()) {
                sb.append("  $p  (TIDAK ADA)\n")
                continue
            }
            sb.append("  $p  ada | read=").append(readable(f)).append(" write=").append(writable(f)).append('\n')
        }

        sb.append("\n[2] PROBE KANDIDAT (port x baud x channel)\n")
        sb.append("    perintah: *OUT<n>OFF# (tutup — aman)\n")
        var done = 0
        var anyResponse = false
        for (port in PORTS) {
            val f = File(port)
            if (!f.exists()) continue
            for (baud in BAUDS) {
                for (ch in CHANNELS) {
                    if (done >= maxCandidates) break
                    done++
                    val r = probe(port, baud, ch, deadlineMs)
                    sb.append("  ").append(r).append('\n')
                    if (r.contains("RESPON=")) anyResponse = true
                }
            }
        }
        sb.append("  total kandidat dicoba: ").append(done).append('\n')
        sb.append("  ada kandidat yang membalas: ").append(if (anyResponse) "YA" else "TIDAK").append('\n')

        sb.append("\n[3] STATUS USB HOST\n")
        sb.append("  sys.usb.state = ").append(prop("sys.usb.state")).append('\n')
        sb.append("  sys.usb.config = ").append(prop("sys.usb.config")).append('\n')

        sb.append("\n[4] PENGECEKAN HAK AKSES\n")
        sb.append("  app adalah user-app biasa (bukan system app).\n")
        sb.append("  /dev/ttyS* di Android 9 umumnya bergrup 'uart'/'radio' (mode 0660)\n")
        sb.append("  => user-app NORMAL tidak bisa membukanya. Lihat openError di atas.\n")
        sb.append("  app vendor co.id.mdd.gatep18q = SYSTEM app (punya READ_PRIVILEGED_PHONE_STATE)\n")
        sb.append("  => app vendor bisa membuka port; app kita belum tentu.\n")

        sb.append("\n=== SELESAI ").append(ts()).append(" ===")
        val out = sb.toString()
        Log.i(TAG, out)
        return out
    }

    /** ⭐ Probe satu kandidat; hasil = 1 baris + hex respons. */
    private fun probe(port: String, baud: Int, channel: Int, deadlineMs: Long): String {
        var out: FileOutputStream? = null
        var inp: FileInputStream? = null
        return try {
            out = FileOutputStream(port)
            inp = FileInputStream(port)
            val cmd = "*OUT${channel}OFF#"
            val bytes = cmd.toByteArray(Charsets.UTF_8)
            out.write(bytes)
            out.flush()

            val buf = StringBuilder()
            val deadline = System.currentTimeMillis() + deadlineMs
            val chunk = ByteArray(256)
            while (System.currentTimeMillis() < deadline) {
                val n = try {
                    inp.read(chunk)
                } catch (e: Exception) {
                    -1
                }
                if (n > 0) {
                    buf.append(String(chunk, 0, n, Charsets.UTF_8))
                } else {
                    try {
                        Thread.sleep(20)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
            val raw = buf.toString()
            val hex = raw.toByteArray(Charsets.UTF_8).joinToString("") { "%02X".format(it) }
            "$port baud=$baud ch=$channel OPEN=OK WRITE=${bytes.size}B RESPON=" +
                if (raw.isBlank()) "(kosong)" else "\"$raw\" hex=$hex"
        } catch (e: Exception) {
            // ⭐⭐⭐ INI YANG SEBELUMNYA HILANG — alasan gagalnya.
            "$port baud=$baud ch=$channel OPEN=GAGAL (${
                e.javaClass.simpleName}: ${e.message ?: "-"})"
        } finally {
            runCatching { out?.close() }
            runCatching { inp?.close() }
        }
    }

    private fun readable(f: File): Boolean = runCatching { f.canRead() }.getOrDefault(false)
    private fun writable(f: File): Boolean = runCatching { f.canWrite() }.getOrDefault(false)

    private fun prop(key: String): String = runCatching {
        val p = ProcessBuilder("getprop", key).redirectErrorStream(true).start()
        p.inputStream.bufferedReader().readText().trim()
    }.getOrDefault("(tidak terbaca)")

    private fun ts(): String = runCatching {
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
            .format(java.util.Date())
    }.getOrDefault("-")
}
