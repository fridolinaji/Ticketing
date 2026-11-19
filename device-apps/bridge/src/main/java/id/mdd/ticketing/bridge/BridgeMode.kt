package id.mdd.ticketing.bridge

/**
 * ⭐ Mode kerja bridge.
 *
 * Satu APK, dua mode (keputusan Aji 18 Nov 2026):
 *   - [GATE]  → Gerbang (buka/tutup barrier, scan tiket).
 *   - [LOKET] → Loket/kasir (transaksi, cetak struk, isi kartu).
 *
 * Endpoint yang salah mode → **403** (bukan diam-diam berhasil).
 */
enum class BridgeMode {
    GATE,
    LOKET;

    companion object {
        /**
         * Parse mode dari konfigurasi. Nilai tak dikenal → [GATE] (mode paling
         * dibatasi: barrier tidak bisa dibuka tanpa izin eksplisit).
         */
        fun from(raw: String?): BridgeMode = when (raw?.trim()?.lowercase()) {
            "loket", "counter", "kiosk" -> LOKET
            else -> GATE
        }
    }
}
