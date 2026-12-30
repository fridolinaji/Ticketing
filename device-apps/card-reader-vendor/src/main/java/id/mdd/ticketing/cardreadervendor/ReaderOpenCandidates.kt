package id.mdd.ticketing.cardreadervendor

import id.mdd.ticketing.gate.hardware.ReaderConfig
import id.mdd.ticketing.gate.hardware.ReaderMode

/**
 * ⭐⭐⭐ KANDIDAT PEMBUKA READER — multi-mode, **murni** (bisa diuji tanpa perangkat).
 *
 * 28 Des 2026 (Aji): reader harus **dinamis** sesuai device yang dipakai.
 *
 * ─────────────────────────────────────────────────────────────────────────
 * ⚠️⚠️ TEMUAN PENTING (rekon tablet Gate asli 11 Nov 2026 + SDK DECARD vendor):
 *
 * ```
 * // reader BOARD/SPI di Gate asli:
 * BasicOper.dc_open("COM", null, "/dev/dc_spi32765.0", 115200)
 * // reader USB (dipakai vendor & tablet uji T2mini):
 * BasicOper.dc_open("AUSB", ctx, "257b:a001:bulk:bulk", 0)
 * BasicOper.dc_open("AUSB", ctx, "", 0)     // auto-pick
 * ```
 *
 * Tablet Gate asli **tidak punya reader USB** ⇒ memakai `AUSB` saja ⇒
 * "Kartu tidak ditemukan" selamanya ⇒ **akar "Kode 5" di klien**.
 *
 * ⇒ Karena itu kandidat dibuka **multi-mode**: profil server → USB auto-pick →
 *   USB per device → **COM/board** → hint vendor.
 */
object ReaderOpenCandidates {

    /** ⭐ Mode USB (`dc_open` argumen ke-1). */
    const val MODE_AUSB = "AUSB"

    /** ⭐ Mode board/serial (`dc_open` argumen ke-1). */
    const val MODE_COM = "COM"

    /**
     * ⭐⭐⭐ Mode **PC/SC** (`dc_open` argumen ke-1).
     *
     * 30 Des 2026 (rekon device Gate asli **Decard P18Q**):
     * `/dev/dc_spi32765.0` **BUKAN TTY** ⇒ `stty` balas `tcgetattr: Invalid
     * argument` (ENOTTY) ⇒ adapter COM/termios di lib DECARD **selalu gagal**
     * (`open()` sukses fd=91, lalu `tcgetattr() failed` ⇒ `g_handle = -1`).
     *
     * String mode yang ada di `libdc_mobile_mate.so`: `AUSB` · `PCSC` · `LUSB`
     * (dekat `g_handle = `) + fungsi `Reader_OpenAuto`. Mode **PCSC/AUTO/LUSB
     * belum pernah dicoba** ⇒ reader on-board P18Q kemungkinan besar cuma
     * bisa dibuka lewat salah satu mode itu.
     */
    const val MODE_PCSC = "PCSC"

    /** ⭐⭐⭐ Mode **AUTO** — driver mendeteksi reader sendiri. */
    const val MODE_AUTO = "AUTO"

    /** ⭐⭐⭐ Mode **LUSB** — USB internal vendor. */
    const val MODE_LUSB = "LUSB"

    /**
     * ⭐⭐⭐ Reader **NXP on-board** (Decard P18Q) — argumen `dc_open("AUSB", …)`.
     *
     * 30 Des 2026 — dari log driver `libdc_mobile_mate.so`:
     * ```
     * UsbPortCManage Open --> VidPid : 0471:A112:control:control:32:32
     * UsbPortCManage Open --> VidPid : 0471:A12A:control:control:32:32
     * UsbPortCManage Open --> VidPid : 0471:A133:control:control:32:32
     * UsbPortCManage Open --> VidPid : 0471:7002:interrupt:control:64:64
     * ```
     * VID `0x0471` = NXP (PN512 / PN5180 / PN7160 / PN7002).
     */
    val KNOWN_USB_READERS: List<Pair<String, String>> = listOf(
        "0471:a112:control:control:32:32" to "0471:a112",
        "0471:a12a:control:control:32:32" to "0471:a12a",
        "0471:a133:control:control:32:32" to "0471:a133",
        "0471:7002:interrupt:control:64:64" to "0471:7002",
        "257b:a001:bulk:bulk:64:64" to "257b:a001",
        "257b:a003:bulk:bulk:64:64" to "257b:a003",
    )

    /** ⭐ Device USB terdeteksi (vendorId, productId). */
    data class UsbDeviceRef(val vendorId: Int, val productId: Int)

    /**
     * ⭐ Satu percobaan membuka reader.
     *
     * @param mode `AUSB` atau `COM`.
     * @param argument VID:PID (`AUSB`) atau path device (`COM`); null = auto-pick.
     * @param baud baud untuk mode COM (0 = tidak relevan).
     */
    data class Attempt(
        val mode: String,
        val argument: String?,
        val baud: Int,
        val label: String,
    )

    /**
     * ⭐ Susun daftar kandidat pembuka reader (urutan prioritas).
     *
     * @param profile profil reader dari server (boleh null).
     * @param usbDevices device USB yang ter-enumerate.
     * @param boardPaths node board reader yang ditemukan (`/dev/dc_*`).
     * @param uartPaths node UART **nyata** (bukan relay palang) yang mungkin
     *   jadi reader, mis. `/dev/ttyS1` pada Decard P18Q.
     */
    fun build(
        profile: ReaderConfig?,
        usbDevices: List<UsbDeviceRef> = emptyList(),
        boardPaths: List<String> = emptyList(),
        uartPaths: List<String> = emptyList(),
    ): List<Attempt> {
        val out = linkedSetOf<Attempt>()

        // ① PROFIL SERVER — kalau ada, itu yang paling dipercaya.
        profile?.let { p ->
            when (p.mode) {
                ReaderMode.AUTO_USB -> out += Attempt(MODE_AUSB, null, 0, "profil:ausb-auto")
                ReaderMode.USB_VIDPID -> p.vidPid?.let { vidPid ->
                    out += Attempt(MODE_AUSB, normalizeUsbArg(vidPid), 0, "profil:ausb-$vidPid")
                }
                ReaderMode.COM, ReaderMode.UART -> p.path?.let { path ->
                    out += Attempt(MODE_COM, path, p.baud, "profil:com-$path")
                }
            }
        }

        // ② ⭐ MODE TAMBAHAN vendor (lib DECARD: AUSB · PCSC · LUSB + Reader_OpenAuto).
        //    Dicoba lebih dulu karena node board P18Q (`/dev/dc_spi32765.0`)
        //    BUKAN tty ⇒ COM mustahil; PCSC/AUTO/LUSB belum pernah diuji.
        out += Attempt(MODE_PCSC, null, 0, "pcsc:auto")
        out += Attempt(MODE_AUTO, null, 0, "auto:auto")
        out += Attempt(MODE_LUSB, null, 0, "lusb:auto")

        // ③ USB auto-pick (persis gaya vendor).
        out += Attempt(MODE_AUSB, null, 0, "ausb:auto")

        // ③b ⭐⭐⭐ Reader NXP on-board (Decard P18Q) — VID:PID + interface dari
        //     log driver `libdc_mobile_mate.so` ("UsbPortCManage Open --> VidPid").
        //     Tried even when not enumerated yet, because the driver itself
        //     probes these PIDs. Format: vid:pid:iface:iface[:size:size].
        KNOWN_USB_READERS.forEach { (arg, label) ->
            out += Attempt(MODE_AUSB, arg, 0, "ausb:$label")
        }

        // ③ USB per device yang terdeteksi (VID:PID hex lowercase).
        usbDevices.forEach { d ->
            val arg = "%04x:%04x:bulk:bulk".format(d.vendorId, d.productId)
            out += Attempt(MODE_AUSB, arg, 0, "ausb:$arg")
        }

        // ④ ⭐ BOARD/SPI reader — mode COM (INI yang dipakai Gate asli).
        boardPaths.forEach { path ->
            out += Attempt(MODE_COM, path, 115_200, "com:$path")
            // ⭐ Node yang sama lewat mode PCSC/AUTO (kombinasinya belum diuji).
            out += Attempt(MODE_PCSC, path, 0, "pcsc:$path")
            out += Attempt(MODE_AUTO, path, 0, "auto:$path")
        }

        // ④b ⭐ UART NYATA (bukan relay palang) — baud 115200 lalu 9600.
        uartPaths.forEach { path ->
            out += Attempt(MODE_COM, path, 115_200, "com:$path")
            out += Attempt(MODE_COM, path, 9_600, "com9600:$path")
        }

        // ⑤ Hint known-good vendor (cadangan terakhir).
        ReaderConfig.VENDOR_BOARD_HINTS.forEach { (path, baud) ->
            out += Attempt(MODE_COM, path, baud, "com-hint:$path")
        }

        return out.toList()
    }

    /** ⭐ Normalisasi argumen USB: `257b:a001` ⇒ `257b:a001:bulk:bulk`. */
    fun normalizeUsbArg(vidPid: String): String {
        val clean = vidPid.trim().lowercase()
        val parts = clean.split(':').filter { it.isNotBlank() }
        return if (parts.size >= 3) {
            // ⭐ Sudah punya interface/bulk → jangan diubah.
            clean
        } else if (parts.size == 2) {
            // ⭐ "vid:pid" ⇒ tambahkan interface default.
            "$clean:bulk:bulk"
        } else {
            "$clean:bulk:bulk"
        }
    }
}
