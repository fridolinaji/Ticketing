package id.mdd.ticketing.gate.hardware

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * ⭐⭐⭐ MENYALAKAN **ADB OVER TCP (5555)** DARI DALAM APP GATE (30 Des 2026).
 *
 * ⭐⭐⭐ KENAPA INI ADA:
 *
 * Gate asli Decard P18Q **port USB-nya tertutup** ⇒ `adb shell` mustahil dari
 * PC ⇒ tidak bisa menjalankan `adb tcpip 5555` dari luar. Padahal ADB TCP
 * **tidak butuh USB sama sekali** — cukup `adbd` membaca property TCP.
 *
 * ⇒ Diperlukan 3 hal, dan ketiganya bisa dicek/baru dikerjakan **dari dalam
 *   device**, tanpa kabel:
 *
 * | # | Yang dibutuhkan | Cara |
 * |--|:--|:--|
 * | 1 | `persist.adb.tcp.port` = 5555 | set via `su` (kalau device root) |
 * | 2 | `adbd` start ulang setelah property di-set | `stop adbd; start adbd` (butuh root) |
 * | 3 | Kalau tidak ada root | toggle "USB debugging" OFF→ON di Developer options ⇒ `adbd` restart & baca property yang sudah tersimpan |
 *
 * ⭐⭐⭐ **Yang paling penting: app bisa MEMBACA statusnya** (`persist.adb.tcp.port`,
 * `service.adb.tcp.port`, `ro.debuggable`, ada/tidaknya `su`) lalu
 * **melaporkannya ke server**. Jadi kita tahu jawabannya **tanpa perlu
 * USB sama sekali**.
 */
object GateAdbTcpController {

    private const val TAG = "GateAdbTcp"
    private const val PORT = 5555

    /** ⭐ Lokasi `su` yang umum di device rooted. */
    private val SU_PATHS = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/su/bin/su",
        "/magisk/.core/bin/su",
        "/debug_ramdisk/su",
    )

    /** ⭐ Status ADB TCP di device ini. */
    data class State(
        /** ⭐ `persist.adb.tcp.port` — kalau 5555 ⇒ **sudahemat di reboot**. */
        val persistPort: String,
        /** ⭐ `service.adb.tcp.port` — yang dipakai `adbd` saat start. */
        val servicePort: String,
        /** ⭐ `ro.debuggable` — 1 = userdebug/root build. */
        val debuggable: String,
        /** ⭐ `ro.build.type` — userdebug/user/release. */
        val buildType: String,
        /** ⭐ Device punya `su`? */
        val hasSu: Boolean,
        /** ⭐ `ro.product.model` — untuk identifikasi device. */
        val model: String,
    ) {
        /** ⭐ Sudahqrt => `persist.adb.tcp.port` = 5555 ⇒ reboot akan menghidupkannya. */
        val persistReady: Boolean get() = persistPort.trim() == PORT.toString()

        /** ⭐ ADB TCP aktif sekarang? */
        val activeNow: Boolean get() = servicePort.trim() == PORT.toString()

        /** ⭐ Ringkasan siap tampil di layar teknisi. */
        fun ringkas(): String = buildString {
            append("ADB TCP (5555)\n")
            append("  persist.adb.tcp.port = ").append(persistPort.ifBlank { "(kosong)" }).append('\n')
            append("  service.adb.tcp.port = ").append(servicePort.ifBlank { "(kosong)" }).append('\n')
            append("  ro.debuggable = ").append(debuggable.ifBlank { "-" }).append('\n')
            append("  ro.build.type = ").append(buildType.ifBlank { "-" }).append('\n')
            append("  su tersedia = ").append(if (hasSu) "YA" else "TIDAK").append('\n')
            append("  model = ").append(model.ifBlank { "-" }).append('\n')
            append('\n')
            when {
                activeNow ->
                    append("⇒ ADB TCP SUDAH AKTIF. Sambung dari PC: adb connect <IP>:5555")
                persistReady ->
                    append(
                        "⇒ persist sudah 5555 ⇒ REBOOT perangkat akan menghidupkan ADB TCP. " +
                            "Lalu: adb connect <IP>:5555",
                    )
                hasSu ->
                    append(
                        "⇒ Device punya 'su' ⇒ tekan \"Nyalakan ADB TCP\" (root dialog akan muncul). " +
                            "Lalu: adb connect <IP>:5555",
                    )
                else ->
                    append(
                        "⇒ Tanpa root: buka Developer options → matikan & nyalakan " +
                            "\"USB debugging\" (adbd restart & membaca persist.adb.tcp.port). " +
                            "Kalau persist masih kosong, jalankan sekali dari PC " +
                            "\"adb tcpip 5555\" saat USB masih bisa dipakai.",
                    )
            }
        }
    }

    /** ⭐ Baca status ADB TCP di device. */
    fun readState(): State = State(
        persistPort = getprop("persist.adb.tcp.port"),
        servicePort = getprop("service.adb.tcp.port"),
        debuggable = getprop("ro.debuggable"),
        buildType = getprop("ro.build.type"),
        hasSu = findSu() != null,
        model = getprop("ro.product.model").ifBlank { Build.MODEL.orEmpty() },
    )

    /**
     * ⭐ Nyalakan ADB TCP lewat `su` (device harus root).
     *
     * ⭐ Yang dilakukan: set `persist.adb.tcp.port` (agar **bertahan setelah
     * reboot**), set `service.adb.tcp.port`, lalu restart `adbd`.
     *
     * ⚠️ `stop adbd` **tidak** mematikan app ini (bukan adbd) — koneksi ADB
     * yang sedang berjalan akan putus, tapi `adbd` hidup kembali di port TCP.
     *
     * @return pesan hasil (untuk ditampilkan ke teknisi).
     */
    fun enableViaSu(): String {
        val su = findSu() ?: return "GAGAL: tidak ada 'su' di device ini (device belum root)."
        val cmd = "setprop persist.adb.tcp.port $PORT; setprop service.adb.tcp.port $PORT; " +
            "stop adbd; start adbd"
        val sb = StringBuilder()
        val proc = try {
            Runtime.getRuntime().exec(arrayOf(su, "-c", cmd))
        } catch (e: Exception) {
            return "GAGAL menjalankan su: ${e.javaClass.simpleName}: ${e.message}"
        }
        // ⭐ Jangan menggantung: superuser manager bisa menunggu persetujuan.
        val out = StringBuilder()
        val err = StringBuilder()
        val t = Thread {
            try {
                proc.inputStream.bufferedReader().forEachLine { out.append(it).append('\n') }
            } catch (_: Exception) {
            }
            try {
                proc.errorStream.bufferedReader().forEachLine { err.append(it).append('\n') }
            } catch (_: Exception) {
            }
        }
        t.isDaemon = true
        t.start()
        val finished = try {
            proc.waitFor(20, TimeUnit.SECONDS)
        } catch (_: Exception) {
            false
        }
        if (!finished) {
            runCatching { proc.destroy() }
            sb.append("⏱️ Timeout 20 detik — kemungkinan menunggu persetujuan " +
                "dialog superuser (pilih \"Allow\").\n")
        } else {
            sb.append("exit=").append(proc.exitValue()).append('\n')
        }
        if (out.isNotBlank()) sb.append("out: ").append(out.toString().trim()).append('\n')
        if (err.isNotBlank()) sb.append("err: ").append(err.toString().trim()).append('\n')
        sb.append('\n').append(readState().ringkas())
        Log.i(TAG, "enableViaSu:\n$sb")
        return sb.toString()
    }

    /**
     * ⭐⭐⭐ Buka layar **Developer options** langsung (1 ketukan).
     *
     * ⭐ Ini jalur tanpa root: user mematikan & menyalakan "USB debugging" ⇒
     * `adbd` restart ⇒ membaca `persist.adb.tcp.port` yang sudah tersimpan.
     */
    fun openDeveloperOptions(context: Context): Boolean = try {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    } catch (e: Exception) {
        Log.w(TAG, "Gagal membuka Developer options: ${e.message}")
        false
    }

    // ── helper ─────────────────────────────────────────────────────────────

    private fun findSu(): String? = SU_PATHS.firstOrNull { File(it).exists() }

    /**
     * ⭐ Baca system property — bisa dijalankan **app biasa** (tanpa permission
     * khusus), jadi statusnya bisa dilaporkan ke server tanpa USB.
     *
     * Cara 1: `getprop` (proses biasa).
     * Cara 2 (fallback): `android.os.SystemProperties` via refleksi.
     */
    private fun getprop(key: String): String {
        val viaCmd = try {
            val p = ProcessBuilder("getprop", key).redirectErrorStream(true).start()
            val text = p.inputStream.bufferedReader().readText().trim()
            p.waitFor(5, TimeUnit.SECONDS)
            text
        } catch (_: Exception) {
            ""
        }
        if (viaCmd.isNotBlank()) return viaCmd
        return viaReflection(key)
    }

    /** ⭐ Fallback: baca property lewat API tersembunyi Android. */
    private fun viaReflection(key: String): String = try {
        val clazz = Class.forName("android.os.SystemProperties")
        val get = clazz.getMethod("get", String::class.java, String::class.java)
        (get.invoke(null, key, "") as? String).orEmpty()
    } catch (_: Throwable) {
        ""
    }
}
