package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.util.Log
import com.decard.NDKMethod.BasicOper
import id.mdd.ticketing.gate.hardware.SerialPortDiscovery

/**
 * ⭐⭐⭐ PROBE PEMBUKA READER — **mencoba benar-benar** membuka reader.
 *
 * 30 Des 2026 — laporan lapangan (APK Gate di tablet klien):
 * layar diagnostik menunjukkan *"Reader tidak tersedia di perangkat ini"*
 * padahal tablet itu punya reader **SPI on-board** (`/dev/dc_spi32765.0`).
 *
 * ⭐ PENYEBAB: diagnostik lama hanya **menebak** (USB? NFC? port `tty*?`) dan
 * tidak pernah memanggil `dc_open` ⇒ laporan berbohong.
 *
 * ⇒ Di sini kita benar-benar mencoba membuka reader dengan urutan yang sama
 *   dengan `MddNativeEngine.ensureReaderOpen()`:
 *   1. profil dari server (kalau ada)
 *   2. USB auto-pick
 *   3. USB per device
 *   4. **board/SPI (mode `COM`)** ⭐ — inilah reader asli Gate
 *   5. hint vendor
 *
 * ⚠️ Efek samping: reader dibuka ±1 detik lalu ditutup (`dc_exit`). Engine
 *   produksi akan membuka ulang sendiri pada pemindaian berikutnya.
 *
 * ⚠️ Tidak pernah mencetak secret — hanya mode, path, dan hasil opening.
 */
object ReaderOpenProbe {

    private const val TAG = "ReaderOpenProbe"

    /** Hasil probing — dipakai untuk laporan diagnostik. */
    data class Result(
        /** Ringkasan singkat, mis. "COM:/dev/dc_spi32765.0 OK". */
        val status: String,
        /** Mode yang berhasil, null kalau tidak ada yang berhasil. */
        val openedMode: String? = null,
        /** Path/argumen yang berhasil, null kalau tidak ada yang berhasil. */
        val openedArgument: String? = null,
        /** Rincian tiap percobaan (label ⇒ hasil). */
        val attempts: List<String> = emptyList(),
        /** Engine native (pustaka DECARD) termuat? */
        val libraryLoaded: Boolean = false,
    ) {
        /** Reader benar-benar berhasil dibuka? */
        val opened: Boolean get() = openedMode != null
    }

    /**
     * Coba buka reader dan kembalikan hasil lengkapnya.
     *
     * Tidak melempar exception — semua error ditangkap dan dilaporkan.
     */
    fun probe(context: Context): Result {
        val attempts = mutableListOf<String>()

        // ── 0. Pustaka native DECARD ──────────────────────────────────
        val loaded = runCatching { BasicOper.loadLibrary() }.getOrDefault(false)
        if (!loaded) {
            val status = "pustaka native DECARD GAGAL dimuat (libdc_mobile_mate.so)"
            Log.e(TAG, status)
            return Result(status = status, libraryLoaded = false)
        }
        runCatching { BasicOper.dc_setLanguageEnv(1) }

        // ── 1. Susun kandidat (urutan prioritas sama dengan engine) ────
        val usbDevices = UsbReaderProvider.usbDevices(context)
        val boardPaths = SerialPortDiscovery.boardReaderPaths()
        val candidates = ReaderOpenCandidates.build(
            profile = ReaderProfileHolder.profile,
            usbDevices = usbDevices.map {
                ReaderOpenCandidates.UsbDeviceRef(it.first, it.second)
            },
            boardPaths = boardPaths,
            // ⭐ UART nyata (ttyS1 & friends) — node `dc_spi*` P18Q bukan tty.
            uartPaths = SerialPortDiscovery.readerUartPaths(),
        )

        if (candidates.isEmpty()) {
            val status = "tidak ada kandidat pembuka reader " +
                "(USB: ${usbDevices.size} device, board/SPI: ${boardPaths.size} node)"
            Log.w(TAG, status)
            return Result(status = status, libraryLoaded = true)
        }

        // ── 2. Coba satu per satu ─────────────────────────────────────
        var openedMode: String? = null
        var openedArgument: String? = null

        for (attempt in candidates) {
            val result = runCatching {
                BasicOper.dc_open(
                    attempt.mode,
                    if (attempt.mode == ReaderOpenCandidates.MODE_COM) null else context,
                    attempt.argument,
                    attempt.baud,
                )
            }.getOrElse {
                Log.e(TAG, "dc_open[${attempt.label}] EXCEPTION ${it.javaClass.simpleName}: ${it.message}")
                -1
            }

            attempts += "${attempt.label}=${if (result > 0) "OK" else "gagal($result)"}"

            if (result > 0) {
                openedMode = attempt.mode
                openedArgument = attempt.argument
                // ⭐ Setipe kartu — sama seperti engine produksi.
                runCatching { BasicOper.dc_config_card(0) }
                break
            }
        }

        // ── 3. Tutup reader kalau sempat dibuka ─────────────────────────
        if (openedMode != null) {
            runCatching { BasicOper.dc_exit() }
                .onFailure { Log.w(TAG, "dc_exit gagal: ${it.message}") }
        }

        val status = if (openedMode != null) {
            "reader TERBUKA via $openedMode${openedArgument?.let { " ($it)" } ?: ""}"
        } else {
            "semua ${candidates.size} kandidat gagal dibuka"
        }
        Log.i(TAG, "$status | attempts: ${attempts.joinToString(", ")}")

        return Result(
            status = status,
            openedMode = openedMode,
            openedArgument = openedArgument,
            attempts = attempts,
            libraryLoaded = true,
        )
    }
}
