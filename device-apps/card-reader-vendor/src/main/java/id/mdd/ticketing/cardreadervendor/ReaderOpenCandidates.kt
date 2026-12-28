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
     */
    fun build(
        profile: ReaderConfig?,
        usbDevices: List<UsbDeviceRef> = emptyList(),
        boardPaths: List<String> = emptyList(),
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

        // ② USB auto-pick (persis gaya vendor).
        out += Attempt(MODE_AUSB, null, 0, "ausb:auto")

        // ③ USB per device yang terdeteksi (VID:PID hex lowercase).
        usbDevices.forEach { d ->
            val arg = "%04x:%04x:bulk:bulk".format(d.vendorId, d.productId)
            out += Attempt(MODE_AUSB, arg, 0, "ausb:$arg")
        }

        // ④ ⭐ BOARD/SPI reader — mode COM (INI yang dipakai Gate asli).
        boardPaths.forEach { path ->
            out += Attempt(MODE_COM, path, 115_200, "com:$path")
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
