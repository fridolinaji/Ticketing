package id.mdd.ticketing.bridge.print

import java.io.ByteArrayOutputStream

/**
 * ⭐ F6.10/F6.15 — Cetak struk (ESC/POS) pada bridge.
 *
 * ⭐ Bingkai ESC/POS yang dipakai (sudah terverifikasi):
 *
 *   - `1B 40` → ESC @ (reset printer)
 *   - `1B 61 n` → ESC a n (align)
 *   - `1B 64 n` → ESC d n (feed baris)
 *   - `1B 4A n` → ESC J n (feed titik)
 *   - `1D 56 00` → GS V 0 (potong kertas)
 *
 * ⭐ Isi struk (teks) dikirim dari web app (punya data sale + tiket ✓) —
 *   bridge tidak/business-logic ✗, hanya merakit & mengirim byte ✓.
 */
class PrintService(private val transport: PrintTransport? = null) {

    /** Hasil percetakan. */
    data class PrintResult(
        val printed: Boolean,
        val bytes: Int,
        /** Alasan gagal (null kalau berhasil). */
        val error: String? = null,
    )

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

    /**
     * ⭐ F6.15 — Cetak struk sungguhan: rakit byte → kirim ke printer → potong kertas.
     *
     * ⭐ Gagal tidak melempar exception: hasilnya dikembalikan supaya operator
     *   bisa diberi pesan jelas & mencetak ulang ✓.
     */
    fun print(lines: List<String>, cut: Boolean = true): PrintResult {
        if (lines.isEmpty()) {
            return PrintResult(false, 0, "Isi struk kosong.")
        }

        val receipt = buildReceipt(lines)
        val payload = if (cut) receipt + buildCut() else receipt

        val target = transport
            ?: return PrintResult(false, payload.size, "Printer belum dikonfigurasi.")

        return try {
            if (target.send(payload)) {
                PrintResult(true, payload.size)
            } else {
                PrintResult(false, payload.size, "Printer tidak merespons.")
            }
        } catch (e: Exception) {
            PrintResult(false, payload.size, e.javaClass.simpleName)
        }
    }
}
