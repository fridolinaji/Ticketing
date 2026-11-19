package id.mdd.ticketing.bridge.print

import java.io.ByteArrayOutputStream

/**
 * ⭐ F6.10 — Cetak struk (ESC/POS) pada bridge.
 *
 * ⭐ Formatstruk FINAL (isi) masih menunggu contoh struk asli dari klien
 *   (field work). Yang dikunci di sini adalah **bingkai ESC/POS** yang
 *   standar dan sudah terverifikasi:
 *   - `1B 40` → ESC @ (reset printer)
 *   - `1B 61 n` → ESC a n (align)
 *   - `1B 64 n` → ESC d n (feed baris)
 *   - `1B 4A n` → ESC J n (feed titik)
 *   - `1D 56 00` → GS V 0 (potong kertas)
 */
class PrintService {

    /** Bingkai ESC/POS untuk isi struk. */
    fun buildReceipt(lines: List<String>): ByteArray {
        val out = ByteArrayOutputStream()

        // ESC @ → reset printer
        out.write(byteArrayOf(0x1B, 0x40))

        // ESC a 1 → align center
        out.write(byteArrayOf(0x1B, 0x61, 0x01))

        lines.forEach { line ->
            out.write(line.toByteArray(Charsets.UTF_8))
            out.write(0x0A)
        }

        // ESC d 3 → feed 3 baris
        out.write(byteArrayOf(0x1B, 0x64, 0x03))

        return out.toByteArray()
    }

    /** Potong kertas (GS V 0). */
    fun buildCut(): ByteArray = byteArrayOf(0x1D, 0x56, 0x00)

    /** Feed titik (ESC J n) — untuk dorong kertas tanpa memotong. */
    fun buildFeed(dots: Int): ByteArray = byteArrayOf(0x1B, 0x4A, dots.toByte())
}
