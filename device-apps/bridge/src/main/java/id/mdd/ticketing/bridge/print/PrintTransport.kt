package id.mdd.ticketing.bridge.print

/**
 * ⭐ F6.15 — Transport ke printer.
 *
 * ⭐ Bridge **satu-satunya** yang boleh bicara ke hardware printer ✓ —
 *   web app tidak pernah menyentuh printer langsung.
 *
 * Implementasi:
 *  - `TcpPrintTransport` — ESC/POS lewat TCP (port 9100, standar kiosk printer) ✓
 *  - implementasi USB/bluetooth ditambahkan lewat interface ini bila perangkatnya tersedia ✓
 */
fun interface PrintTransport {
    /**
     * Kirim byte ESC/POS ke printer.
     *
     * @return true kalau printer menerima (tanpa exception).
     */
    fun send(bytes: ByteArray): Boolean
}
