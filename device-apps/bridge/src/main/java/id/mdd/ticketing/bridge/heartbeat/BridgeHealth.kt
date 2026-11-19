package id.mdd.ticketing.bridge.heartbeat

/**
 * ⭐ F6.11 — Snapshot kesehatan bridge yang dikirim ke server lewat heartbeat.
 *
 * Hanya berisi status perangkat — **tidak ada** kredensial, token, atau
 * key material di sini.
 */
data class BridgeHealth(
    /** Reader kartu siap? */
    val readerOk: Boolean,
    /** Gerbang siap? */
    val barrierOk: Boolean,
    /** Printer siap? */
    val printerOk: Boolean,
    /** Mode operasi bridge (gate/loket). */
    val mode: String,
    /** Versi aplikasi bridge. */
    val appVersion: String,
    /** Versi protokol bridge. */
    val protocolVersion: Int = PROTOCOL_VERSION,
) {
    fun toMap(): Map<String, Any> = mapOf(
        "reader_ok" to readerOk,
        "barrier_ok" to barrierOk,
        "printer_ok" to printerOk,
        "mode" to mode,
        "app_version" to appVersion,
        "protocol_version" to protocolVersion,
    )

    companion object {
        const val PROTOCOL_VERSION = 1
    }
}
