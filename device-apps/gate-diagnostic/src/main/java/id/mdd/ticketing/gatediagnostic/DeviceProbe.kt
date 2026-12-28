package id.mdd.ticketing.gatediagnostic

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * PROBE perangkat — mengumpulkan fakta kemampuan perangkat Gate.
 *
 * Semua operasi berat (USB open, native DECARD) jalan di thread background
 * supaya UI tidak beku.
 */
class DeviceProbe(private val context: Context) {

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Listener status (progress) — dipanggil di thread utama. */
    var onProgress: ((String) -> Unit)? = null

/**
     * ⭐⭐ KIRIM PROGRESS SELALU DI THREAD UI.
     *
     * ⭐ BUG 28 Des 2026 (ditemukan di tablet T2mini):
     * `onProgress` dipanggil dari thread executor (background) ⇒ di
     * MainActivity callback-nya menyentuh `statusView.text` ⇒
     * `CalledFromWrongThreadException: Only the original thread that
     * created a view hierarchy can touch its views` ⇒ diagnostik gagal
     * total di perangkat lapangan.
     *
     * ⇒ Semua notifikasi progress WAJIB lewat [main.post].
     */
    private fun postProgress(message: String) {
        main.post { onProgress?.invoke(message) }
    }

    /** Hasil lengkap (teks laporan). */
    var report: String = ""
        private set

    // ---------------------------------------------------------------- USB

    /** Daftar device USB yang terlihat OS. */
    fun listUsbDevices(): List<DiagnosticReport.UsbDeviceInfo> {
        val manager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return emptyList()
        return manager.deviceList.values.map { device ->
            DiagnosticReport.UsbDeviceInfo(
                vendorId = device.vendorId,
                productId = device.productId,
                productName = device.productName,
                manufacturer = device.manufacturerName,
                deviceClass = device.deviceClass,
                interfaceCount = device.interfaceCount,
                hasPermission = manager.hasPermission(device),
            )
        }.sortedWith(compareBy({ it.vendorId }, { it.productId }))
    }

    /**
     * ⭐ Minta izin USB untuk device (dialog Android) lalu tunggu hasil.
     *
     * Tanpa izin, `dc_open` pasti gagal ⇒ probe jadi bohong.
     */
    private fun ensurePermission(device: UsbDevice, timeoutMs: Long = 25_000): Boolean {
        val manager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
        if (manager.hasPermission(device)) return true

        val granted = java.util.concurrent.atomic.AtomicBoolean(false)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED ||
                    intent?.action == UsbManager.ACTION_USB_DEVICE_DETACHED
                ) {
                    @Suppress("DEPRECATION")
                    val attached = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                    if (attached != null && attached.deviceName == device.deviceName) {
                        granted.set(manager.hasPermission(attached))
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
        try {
            val pending = android.app.PendingIntent.getBroadcast(
                context,
                0,
                Intent("id.mdd.ticketing.gatediagnostic.USB_PERMISSION"),
                android.app.PendingIntent.FLAG_IMMUTABLE,
            )
            manager.requestPermission(device, pending)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                if (manager.hasPermission(device)) return true
                Thread.sleep(250)
            }
            return manager.hasPermission(device)
        } catch (e: Exception) {
            Log.w(TAG, "requestPermission gagal: ${e.message}")
            return false
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    /**
     * ⭐⭐⭐ Uji BUKA reader untuk tiap kandidat (penentu experiment).
     *
     * Membuka dengan VID:PID **yang terdeteksi** ⇒ inilah yang membuktikan
     * apakah reader built-in Gate bisa dibuka driver DECARD.
     */
    private fun attemptOpen(info: DiagnosticReport.UsbDeviceInfo): DiagnosticReport.OpenAttempt {
        val manager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        val device: UsbDevice? = manager?.deviceList?.values?.firstOrNull {
            it.vendorId == info.vendorId && it.productId == info.productId
        }
        if (device != null && !ensurePermission(device)) {
            return DiagnosticReport.OpenAttempt(
                vidPid = info.vidPid,
                openResult = -99,
                cardStatus = null,
                uid = null,
                error = "izin USB tidak diberikan (dialog ditolak/tidak muncul)",
            )
        }
        val path = DiagnosticReport.openPath(info)
        return try {
            if (!BasicOper.loadLibrary()) {
                return DiagnosticReport.OpenAttempt(info.vidPid, -98, null, null, "library native gagal dimuat")
            }
            val openResult = BasicOper.dc_open("AUSB", context, path, 0)
            if (openResult <= 0) {
                DiagnosticReport.OpenAttempt(info.vidPid, openResult, null, null, "dc_open gagal")
            } else {
                runCatching { BasicOper.dc_config_card(0) }
                val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrNull()
                val status = raw?.substringBefore('|')
                val uid = raw?.substringAfter('|')?.takeIf { it.isNotBlank() && status == "0000" }
                DiagnosticReport.OpenAttempt(info.vidPid, openResult, raw, uid)
            }
        } catch (e: Throwable) {
            DiagnosticReport.OpenAttempt(info.vidPid, -97, null, null, "${e.javaClass.simpleName}: ${e.message}")
        } finally {
            runCatching { BasicOper.dc_exit() }
        }
    }

    // ---------------------------------------------------------------- NFC

    /** Fakta kapabilitas NFC built-in. */
    /**
     * ⭐⭐⭐ PROBE MODE `COM` — reader **board/SPI** (bukan USB).
     *
     * ⚠️ Gate asli (rekon 11 Nov 2026): reader-nya **SPI on-board** ⇒
     * `dc_open("COM", null, "/dev/dc_spi32765.0", 115200)`.
     * APK kita (sebelum ini) hanya mencoba mode `AUSB` ⇒ di sana reader
     * **tidak pernah** terbaca ⇒ "Kartu tidak ditemukan" selamanya.
     *
     * ⇒ Diagnostik ini mencoba **semua** node kandidat board reader
     *   (`/dev/dc_*`, `/dev/spidev*`) supaya teknisi bisa **membuktikan**
     *   mode mana yang jalan di perangkat asli.
     */
    fun probeBoardReaders(): List<String> {
        val lines = mutableListOf<String>()
        lines += "--- 3b. UJI BUKA READER BOARD (BasicOper.dc_open COM) ---"

        val candidates = boardReaderPaths()
        if (candidates.isEmpty()) {
            lines += "  (tidak ada node kandidat board reader: /dev/dc_*, /dev/spidev*)"
            return lines
        }

        if (!loadDecardLibrary(lines)) return lines

        candidates.forEach { path ->
            val baud = 115_200
            val open = runCatching {
                BasicOper.dc_open("COM", null, path, baud)
            }.getOrElse {
                lines += "  $path: dc_open EXCEPTION ${it.javaClass.simpleName}: ${it.message}"
                return@forEach
            }
            if (open <= 0) {
                lines += "  $path: dc_open=$open (gagal)"
                return@forEach
            }
            runCatching { BasicOper.dc_config_card(0) }
            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrNull()
            val status = raw?.take(4)
            lines += "  $path: dc_open=$open, card=$status"
            runCatching { BasicOper.dc_exit() }
        }
        return lines
    }

    /** ⭐ Kandidat node board reader (`/dev/dc_*`, `/dev/spidev*`). */
    fun boardReaderPaths(): List<String> {
        val dev = java.io.File("/dev")
        val list = dev.listFiles()?.map { it.absolutePath } ?: return emptyList()
        return list.filter { p ->
            p.contains("/dc_") || p.contains("/dcspi") || p.startsWith("/dev/spidev")
        }.sorted()
    }

    /** ⭐ Muat library DECARD (bila belum). */
    private fun loadDecardLibrary(lines: MutableList<String>): Boolean {
        val loaded = runCatching { BasicOper.loadLibrary() }.getOrDefault(false)
        if (!loaded) lines += "  library DECARD gagal dimuat — mode COM tidak bisa diuji"
        return loaded
    }

    fun probeNfc(): List<String> {
        val lines = mutableListOf<String>()
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(context) }.getOrNull()
        if (adapter == null) {
            lines += "NFC: tidak ada adapter di perangkat ini"
            return lines
        }
        lines += "NFC: ada adapter"
        val readerSupported = runCatching { adapter.isReaderOptionSupported }.getOrDefault(false)
        lines += "NFC: reader mode DIDUKUNG = $readerSupported"
        val features = context.packageManager.hasSystemFeature("android.hardware.nfc")
        val hce = context.packageManager.hasSystemFeature("android.hardware.nfc.hce")
        lines += "NFC: feature nfc=$features hce=$hce"
        lines += "NFC: NfcAdapter class = ${adapter.javaClass.name}"
        // ⭐ Info adapter NFC (nama chip/controller) — berguna saat diagnostik device Gate.
        val adapterInfo = runCatching {
            val method = adapter.javaClass.methods.firstOrNull { it.name == "getNfcHardwareInfo" }
            method?.invoke(adapter)
        }.getOrNull()
        lines += "NFC: hardware info = ${adapterInfo ?: "n/a"}"
        return lines
    }

    // ------------------------------------------------------------- SERIAL

    /** Port serial yang terlihat (kandidat palang gerbang). */
    fun probeSerialPorts(): List<String> {
        val lines = mutableListOf<String>()
        val names = runCatching { File("/dev").list() }.getOrNull().orEmpty()
            .filter { it.startsWith("tty") }
            .sorted()
        if (names.isEmpty()) {
            lines += "Port serial: (tidak ada /dev/tty*)"
            return lines
        }
        names.forEach { name ->
            val path = "/dev/$name"
            val readable = runCatching { File(path).canRead() }.getOrDefault(false)
            val writable = runCatching { File(path).canWrite() }.getOrDefault(false)
            lines += "Port serial: $path baca=$readable tulis=$writable"
        }
        return lines
    }

    // -------------------------------------------------------------- DEVICE

    /** Informasi perangkat + properti sistem (sebagian lewat hidden API). */
    fun probeDeviceInfo(): List<String> {
        val lines = mutableListOf<String>()
        lines += "Model: ${Build.MANUFACTURER} ${Build.MODEL}"
        lines += "Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
        lines += "Build: ${Build.DISPLAY}"
        lines += "Hardware: ${Build.HARDWARE} / board ${Build.BOARD}"
        lines += "Fingerprint: ${Build.FINGERPRINT}"
        lines += "App: ${context.packageName} ${DiagnosticVersion.VERSION_NAME}"
        listOf(
            "ro.product.model" to "model.prop",
            "ro.build.version.incremental" to "build.incr",
            "ro.hardware" to "hardware.prop",
            "ro.boot.hardware" to "boot.hardware",
            "ro.sf.lcd_density" to "lcd.density",
            "ro.build.characteristics" to "characteristics",
        ).forEach { (key, label) ->
            val value = readSystemProperty(key)
            if (!value.isNullOrBlank()) lines += "$label ($key) = $value"
        }
        return lines
    }

    /** Baca properti sistem lewat API tersembunyi (best-effort). */
    private fun readSystemProperty(key: String): String? = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        val get = clazz.getMethod("get", String::class.java)
        get.invoke(null, key) as? String
    }.getOrNull()

    // --------------------------------------------------------------- RUN

    /**
     * Jalankan seluruh probe (di thread background) lalu susun laporan.
     */
    fun run(onDone: (String) -> Unit) {
        executor.execute {
            try {
                val info = probeDeviceInfo()
                postProgress("Mengumpulkan device USB...")
                val devices = listUsbDevices()
                val candidates = DiagnosticReport.candidateReaders(devices)
                val attempts = mutableListOf<DiagnosticReport.OpenAttempt>()
                candidates.forEach { candidate ->
                    postProgress("Mencoba buka reader ${candidate.vidPid}...")
                    attempts += attemptOpen(candidate)
                }
                postProgress("Memeriksa NFC...")
                val nfc = probeNfc()
                postProgress("Memeriksa port serial...")
                val serial = probeSerialPorts()
                postProgress("Menguji reader board (mode COM)...")
                val board = probeBoardReaders()
                val notes = mutableListOf<String>()
                notes += "Jalur baca Gate: DECARD USB (VID:PID dari device terdeteksi) + mode COM (board/SPI) bila ada node /dev/dc_*."
                notes += "Kalau reader Gate built-in tidak bisa dibuka, informasikan hasil ini ke tim developer."
                notes += "Hasil mode COM = dasar untuk profil reader per perangkat (tanpa rebuild APK)."
                val text = DiagnosticReport.render(
                    deviceInfo = info,
                    devices = devices,
                    attempts = attempts,
                    nfcLines = nfc,
                    serialLines = serial,
                    extraNotes = notes,
                    boardLines = board,
                )
                report = text
                main.post { onDone(text) }
            } catch (e: Throwable) {
                val text = "GAGAL menjalankan diagnostik: ${e.javaClass.simpleName}: ${e.message}\n${Log.getStackTraceString(e)}"
                report = text
                main.post { onDone(text) }
            }
        }
    }

    companion object {
        private const val TAG = "GateDiagnostic"
    }
}

/** Versi APK diagnostik (dipisah agar mudah diubah). */
object DiagnosticVersion {
    const val VERSION_NAME = "1.0.0"
}
