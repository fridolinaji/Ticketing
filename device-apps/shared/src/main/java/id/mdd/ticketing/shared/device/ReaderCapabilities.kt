package id.mdd.ticketing.shared.device

/**
 * ⭐⭐⭐ KEMAMPUAN PEMBACA KARTU PERANGKAT — data murni (tanpa Android).
 *
 * 28 Des 2026 — latar:
 * APK Gate (release & debug) **hanya** bisa baca kartu lewat reader DECARD USB
 * `257B:A001` (`MddNativeEngine.ensureReaderOpen()` → `dc_open("AUSB", …, "257b:a001:bulk:bulk")`).
 * Perangkat Gate yang sesungguhnya diklaim punya **reader built-in** ⇒ belum
 * tentu berupa USB DECARD ⇒ asumsi transport lama bisa membuat Gate selalu
 * "Kartu tidak ditemukan" di perangkat klien.
 *
 * ⇒class ini dipakai untuk dua hal:
 *  1. **Diagnostik**: perangkat melaporkan kemampuannya sendiri (kirim ke klien).
 *  2. **Pemilihan transport runtime**: DECARD_USB → NFC_BUILTIN → (serial).
 *
 * Sengaja tanpa dependensi Android ⇒ bisa diuji penuh di JVM.
 */

/** Transport pembaca kartu yang dikenali. */
enum class ReaderTransport {
    /** Reader DECARD USB (proven: tablet T2mini + reader `257B:A001`). */
    DECARD_USB,

    /** NFC built-in perangkat (MIFARE Classic via `enableReaderMode`). */
    NFC_BUILTIN,

    /** Tidak ada transport yang bisa dipakai. */
    NONE,
    ;

    val label: String
        get() = when (this) {
            DECARD_USB -> "DECARD_USB"
            NFC_BUILTIN -> "NFC_BUILTIN"
            NONE -> "NONE"
        }
}

/**
 * ⭐ Info satu perangkat USB — TANPA nilai sensitif (nama produk & vendor saja).
 *
 * @param isDecardReader true kalau VID:PID cocok keluarga reader DECARD.
 */
data class UsbDeviceInfo(
    val vendorId: Int,
    val productId: Int,
    val productName: String,
    val manufacturerName: String,
    val hasPermission: Boolean,
    val isDecardReader: Boolean,
) {
    /** VID:PID hex — bentuk standar `257b:a001`. */
    val vidPidHex: String get() = "%04x:%04x".format(vendorId, productId)
}

/**
 * ⭐ Kemampuan NFC perangkat.
 *
 * ⭐ Penting: di tablet SUNMI T2mini `isReaderOptionSupported()` = **false**
 * (controller ROM dikonfigurasi untuk SIM/eSE) ⇒ adapter ADA pun **bukan**
 * berarti bisa baca MIFARE Classic.
 */
data class NfcCapability(
    val adapterPresent: Boolean,
    val enabled: Boolean,
    val readerModeSupported: Boolean,
    val lastTagHex: String? = null,
) {
    /** Reader NFC bisa dipakai untuk MIFARE Classic? */
    val usableForMifare: Boolean get() = adapterPresent && readerModeSupported
}

/**
 * ⭐⭐⭐ SNAPSHOT KEMAMPUAN PERANGKAT.
 *
 * Dipakai untuk (a) laporan diagnostik dan (b) pemilihan transport runtime.
 */
data class ReaderCapabilities(
    val usbDevices: List<UsbDeviceInfo> = emptyList(),
    val decardReaderPresent: Boolean = false,
    val decardPermissionGranted: Boolean = false,
    val nfc: NfcCapability? = null,
    val serialPorts: List<String> = emptyList(),
) {

    /** Reader DECARD USB ada **dan** sudah diizinkan Android? */
    val hasDecardUsb: Boolean get() = decardReaderPresent && decardPermissionGranted

    /** Transport yang harus dipakai untuk baca kartu (null ⇒ tidak ada). */
    val activeTransport: ReaderTransport?
        get() = when {
            hasDecardUsb -> ReaderTransport.DECARD_USB
            nfc?.usableForMifare == true -> ReaderTransport.NFC_BUILTIN
            else -> null
        }

    /** Apakah perangkat ini punya jalur baca kartu yang bisa dipakai? */
    val canReadCard: Boolean get() = activeTransport != null

    /**
     * ⭐ Pesan error **jujur** saat tidak ada transport yang hidup.
     *
     * ⭐ Dulu semua kondisi ini dipaksa menjadi "Kartu tidak ditemukan" (kode 5)
     * ⇒ teknisi mengira kartunya salah, padahal perangkatnya yang bermasalah.
     */
    fun noTransportMessage(): String {
        val parts = mutableListOf<String>()
        parts += "Reader tidak tersedia di perangkat ini"
        parts += "(${ReaderTransport.DECARD_USB.label}: " + if (decardReaderPresent) {
            if (decardPermissionGranted) "ada & diizinkan" else "ada tapi izin USB belum diberikan"
        } else {
            "tidak ada"
        } + ")"
        parts += "(${ReaderTransport.NFC_BUILTIN.label}: " + when {
            nfc == null -> "tidak diperiksa"
            !nfc.adapterPresent -> "tidak ada adapter"
            !nfc.readerModeSupported -> "adapter ada, reader mode MIFARE tidak didukung"
            else -> "siap"
        } + ")"
        if (serialPorts.isNotEmpty()) {
            parts += "(port serial: " + serialPorts.joinToString(", ") + ")"
        }
        parts += "— hubungi teknisi; bukan masalah kartu"
        return parts.joinToString(" ")
    }

    /**
     * ⭐ Laporan diagnostik multi-baris — dikirim ke klien/technisi.
     *
     * Tidak memuat UID kartu, saldo, token, atau credential apa pun.
     */
    fun summary(): String = buildString {
        appendLine("== KEMAMPUAN PEMBACA KARTU ==")
        appendLine("transport aktif: ${activeTransport?.label ?: "NONE (tidak ada reader yang bisa dipakai)"}")
        appendLine("reader DECARD USB: " + if (decardReaderPresent) {
            "ada (izin=${decardPermissionGranted})"
        } else {
            "tidak ada"
        })
        appendLine("NFC: " + (nfc?.let {
            "adapter=${it.adapterPresent} enabled=${it.enabled} readerModeSupported=${it.readerModeSupported}"
        } ?: "tidak diperiksa"))
        if (usbDevices.isEmpty()) {
            appendLine("perangkat USB: (tidak ada)")
        } else {
            appendLine("perangkat USB (${usbDevices.size}):")
            usbDevices.forEach { d ->
                appendLine(
                    "  - ${d.vidPidHex} ${d.productName.ifBlank { "?" }} " +
                        "[${d.manufacturerName.ifBlank { "?" }}] izin=${d.hasPermission}" +
                        (if (d.isDecardReader) " <reader DECARD>" else ""),
                )
            }
        }
        appendLine("port serial: " + (serialPorts.joinToString(", ").ifBlank { "(tidak ada)" }))
    }
}
