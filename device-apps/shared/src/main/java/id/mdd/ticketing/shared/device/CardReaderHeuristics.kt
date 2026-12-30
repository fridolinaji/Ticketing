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
     * ⭐⭐⭐ VID **NXP Semiconductors** (`0x0471`) — chip NFC on-board.
     *
     * 30 Des 2026 — dari log driver `libdc_mobile_mate.so` di Gate asli
     * (Decard P18Q):
     * ```
     * UsbPortCManage Open --> VidPid : 0471:A112:control:control:32:32
     * UsbPortCManage Open --> VidPid : 0471:A12A:control:control:32:32
     * UsbPortCManage Open --> VidPid : 0471:A133:control:control:32:32
     * UsbPortCManage Open --> VidPid : 0471:7002:interrupt:control:64:64
     * ```
     * → PN512 (A112) / PN5180 (A12A) / PN7160 (A133) / PN7002 (7002).
     *
     * ⭐ **WAJIB** — tanpa ini reader on-board TIDAK TERDETEKSI:
     *  · USB class-nya `control` (`0x00`), **BUKAN** smart-card (`0x0B`)
     *    ⇒ cabang `deviceClass == USB_CLASS_SMART_CARD` tidak pernah kena.
     *  · `productName` Typically "PN512"/"NXP..." ⇒ tidak mengandung
     *    "smart card"/"mifare"/"pcsc" ⇒ cabang teks juga tidak kena.
     *  · `isKnownDecardReader` hanya 257B:A001.
     * ⇒ `findCandidateReader()` mengembalikan null ⇒ `requestPermission()`
     *    tak pernah dipanggil ⇒ `openTransport()` null ⇒ **kartu tak
     *    pernah terbaca** di Gate P18Q.
     */
    const val NXP_VENDOR_ID = 0x0471

    /** PID chip NFC on-board yang dipakai driver DECARD. */
    val NXP_ONBOARD_PRODUCT_IDS: Set<Int> = setOf(0xA112, 0xA12A, 0xA133, 0x7002)

    /** ⭐ Chip NFC on-board NXP yang dikenali. */
    fun isKnownNxpOnboardReader(vendorId: Int, productId: Int): Boolean =
        vendorId == NXP_VENDOR_ID && productId in NXP_ONBOARD_PRODUCT_IDS

    /**
     * ⭐⭐⭐ VID **Microchip Technology** (`0x0424`) — reader on-board Gate P18Q.
     *
     * 30 Des 2026, 23:05 — data **langsung dari device asli** via
     * `adb shell` (Gate `p18q_dual_extend`):
     * ```
     * /sys/bus/usb/devices/2-1/
     *   idVendor        = 0424   (Microchip Technology)
     *   idProduct       = 2514
     *   bDeviceClass    = 09     (HID)
     *   bDeviceSubClass = 00
     *   bDeviceProtocol = 02     (HID)
     *   bNumInterfaces  = 1
     *   interface 2-1:1.0  class=09 sub=00 proto=02
     *   terhubung lewat HUB  2-1.2
     * ```
     *
     * ⭐⭐⭐ **INI BUKAN NXP.** Hipotesis lama (NXP `0x0471`) terbukti SALAH
     * untuk Gate P18Q ⇒ entri USB NXP tak pernah cocok ⇒ Android tak pernah
     * memberi izin USB ⇒ **reader mustahil dibuka**.
     *
     * ⭐ Catatan: class-nya **HID (`0x09`)**, bukan Smart Card (`0x0B`).
     * ⇒ Cabang `deviceClass == USB_CLASS_SMART_CARD` juga tidak kena.
     * ⇒ Karena HID dipakai banyak perangkat lain (keyboard/mouse/gamepad),
     *   deteksi **harus** pakai VID:PID persis — bukan "class 9 = reader".
     */
    const val MICROCHIP_VENDOR_ID = 0x0424

    /** PID reader on-board Microchip yang terverifikasi di device asli. */
    val MICROCHIP_ONBOARD_PRODUCT_IDS: Set<Int> = setOf(0x2514)

    /** ⭐ Reader on-board Microchip (HID) yang dikenali. */
    fun isKnownMicrochipOnboardReader(vendorId: Int, productId: Int): Boolean =
        vendorId == MICROCHIP_VENDOR_ID && productId in MICROCHIP_ONBOARD_PRODUCT_IDS

    /**
     * ⭐ USB class **Smart Card** (`0x0B`) — class resmi untuk PC/SC reader.
     *
     * Reader built-in Gate tidak punya nama produk yang bisa dibaca
     * (`productName` sering NULL di Android) ⇒ deteksi berbasis nama gagal
     * ⇒ reader yang ADA tetap dilaporkan "tidak ada".
     */
    const val USB_CLASS_SMART_CARD = 0x0B

    /**
     * ⭐ Apakah perangkat USB ini **kemungkinan** pembaca kartu?
     *
     * Ciri yang dipakai:
     *  - **class USB `0x0B` (Smart Card)** ⭐ — paling unreliable-proof:
     *    nama produk boleh kosong.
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
        deviceClass: Int = -1,
    ): Boolean {
        if (isKnownDecardReader(vendorId, productId)) return true
        // ⭐⭐⭐ Chip NFC on-board NXP (Gate P18Q) — lihat `isKnownNxpOnboardReader`.
        if (isKnownNxpOnboardReader(vendorId, productId)) return true
        // ⭐⭐⭐ Reader on-board Microchip HID (Gate P18Q, terverifikasi 30 Des 2026).
        if (isKnownMicrochipOnboardReader(vendorId, productId)) return true
        // ⭐ Class Smart Card — nama produk boleh kosong (banyak reader internal).
        if (deviceClass == USB_CLASS_SMART_CARD) return true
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
