package id.mdd.ticketing.shared.device

/**
 * ⭐⭐⭐ HEURISTIK DETEKSI PEMBACA KARTU USB.
 *
 * 28 Des 2026 — kenapa perlu:
 * `UsbReaderProvider.findReader()` memakai **cocok eksak** VID `0x257B` /
 * PID `0xA001` (reader DECARD eksternal yang dipakai tablet Loket).
 * Perangkat Gate yang sesungguhnya diklaim punya **reader built-in** ⇒
 * very mungkin **modelnya berbeda** ⇒ asumsi "cocok eksak" membuat Gate
 * tidak pernah menemukan reader ⇒ "Kartu tidak ditemukan" selamanya.
 *
 * ⇒ Heuristik ini dipakai untuk **mendeteksi kandidat reader** (lalu teknisi
 * atau log yang mengonfirmasi), BUKAN untuk membuka reader secara buta:
 * `dc_open` tetap memakai VID:PID device yang benar-benar ditemukan.
 */
object CardReaderHeuristics {

    /** VID reader DECARD yang sudah proven (26 Nov 2026, tablet T2mini). */
    const val DECARD_VENDOR_ID = 0x257B

    /** PID reader DECARD yang sudah proven. */
    const val DECARD_PRODUCT_ID = 0xA001

    /** Reader DECARD yang sudah proven persis. */
    fun isKnownDecardReader(vendorId: Int, productId: Int): Boolean =
        vendorId == DECARD_VENDOR_ID && productId == DECARD_PRODUCT_ID

    /**
     * ⭐ Apakah perangkat USB ini **kemungkinan** pembaca kartu?
     *
     * Ciri yang dipakai (nama perangkat &mdash; bukan ID acak):
     *  - "Smart Card Reader" (nama yang dipakai reader DECARD & reader PC alike)
     *  - "Card Reader"
     *  - CCID / PCSC (class USB smartcard)
     *  - MIFARE / ACR122 (nama produk yang umum)
     */
    fun looksLikeSmartCardReader(
        vendorId: Int,
        productId: Int,
        productName: String,
        manufacturerName: String,
    ): Boolean {
        if (isKnownDecardReader(vendorId, productId)) return true
        val text = "$productName $manufacturerName".lowercase()
        return listOf(
            "smart card",
            "smartcard",
            "card reader",
            "ccid",
            "pcsc",
            "mifare",
            "acr122",
        ).any { text.contains(it) }
    }
}
