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
    /** ⭐ USB class device (mis. `0x0B` = Smart Card). -1 ⇒ tidak diketahui. */
    val deviceClass: Int = -1,
    /** ⭐ USB subclass device. -1 ⇒ tidak diketahui. */
    val deviceSubclass: Int = -1,
    /** ⭐ Jumlah interface USB device — dipakai heuristik "device paling sederhana". */
    val interfaceCount: Int = 0,
) {
    /** VID:PID hex — bentuk standar `257b:a001`. */
    val vidPidHex: String get() = "%04x:%04x".format(vendorId, productId)

    /**
     * ⭐⭐⭐ Reader **NFC NXP on-board** (Decard P18Q)?
     *
     * 30 Des 2026 — log driver `libdc_mobile_mate.so` di Gate asli:
     * `0471:A112` (PN512) · `0471:A12A` (PN5180) · `0471:A133` (PN7160) ·
     * `0471:7002` (PN7002). VID `0x0471` = NXP Semiconductors.
     */
    val isNxpReader: Boolean get() = vendorId == 0x0471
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
    /**
     * ⭐ Node **board/SPI reader** yang ditemukan (mis. `/dev/dc_spi32765.0`).
     *
     * ⭐ PENTING: reader asli Gate adalah **SPI on-board** (mode `COM`), bukan
     * USB DECARD. Node-nya TIDAK berawalan `tty` ⇒ filter lama
     * (`name.startsWith("tty")`) **tidak pernah melihatnya** ⇒ laporan
     * diagnostik bilang "reader tidak ada" padahal reader-nya ada.
     */
    val boardReaderPaths: List<String> = emptyList(),
    /** ⭐ Status engine native reader (mis. "libnative-lib.so termuat"). */
    val nativeEngineStatus: String? = null,
    /**
     * ⭐ Rincian percobaan membuka reader (`label=hasil`).
     *
     * Ini bukti **decisive**: reader benar-benar dicoba dibuka atau tidak.
     */
    val readerOpenAttempts: List<String> = emptyList(),
    /**
     * ⭐⭐⭐ Status controller USB perangkat (`sys.usb.state`).
     *
     * PENTING (30 Des 2026, Gate asli Decard P18Q): kalau nilainya `adb` /
     * `configured`, controller sedang mode **GADGET** ⇒ **bus USB host
     * dimatikan** ⇒ reader NXP on-board **tidak pernah ter-enumerate** ⇒
     * "kartu tidak terbaca" bukan karena kartu. Jalan keluarnya: **cabut
     * kabel USB**.
     */
    val usbControllerState: String? = null,
) {

    /**
     * ⭐ Awalan nama node serial yang **layak** jadi kandidat nyata.
     *
     * `ttyC*` / `ttyGS*` / `ttyP*` / `ttyPD|PE|Pf` ⇒ port hantu kernel.
     * `ttyS<n>` ⇒ UART onboard (kandidat relay palang).
     * `ttyHSL*` / `ttyUSB*` / `ttyACM*` / `ttyMSM*` / `ttyXRUSB*` ⇒ UART/USB-serial nyata.
     */
    private val REAL_SERIAL_PATTERNS = listOf(
        "ttyS", "ttyHSL", "ttyUSB", "ttyACM", "ttyMSM", "ttyXRUSB",
    )

    /** Reader DECARD USB ada **dan** sudah diizinkan Android? */
    val hasDecardUsb: Boolean get() = decardReaderPresent && decardPermissionGranted

    /**
     * ⭐ Port serial yang **benar-benar** berpotensi jadi UART/USB-serial.
     *
     * Android menyediakan daftar `/dev/tty*` yang panjang ⇒ port hantu kernel
     * (`ttyC*`, `ttyGS*`, `ttyP*`, `ttyPD/PE/Pf`) **bukan** perangkat nyata.
     * Laporan lama sempat menampilkan 30 port hantu ⇒ teknisi tidak tahu
     * mana yang benar.
     */
    val realSerialPorts: List<String>
        get() = serialPorts.filter { path ->
            val name = path.substringAfterLast('/')
            REAL_SERIAL_PATTERNS.any { name.startsWith(it) }
        }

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
        parts += "(" + ReaderTransport.DECARD_USB.label + ": " + if (decardReaderPresent) {
            if (decardPermissionGranted) "ada & diizinkan" else "ada tapi izin USB belum diberikan"
        } else if (usbDevices.isEmpty()) {
            // ⭐ Bedakan "tidak ada USB sama sekali" vs "USB ada tapi tak dikenali".
            "tidak ada, dan TIDAK ada perangkat USB lain yang ter-enumerate"
        } else {
            // ⭐⭐⭐ Device USB ADA tapi tidak dikenali sebagai reader.
            "tidak ada, tapi ada ${usbDevices.size} perangkat USB lain " +
                "(${usbDevices.joinToString(", ") { it.vidPidHex }}) " +
                "yang tidak dikenali sebagai reader"
        } + ")"
        parts += "(" + ReaderTransport.NFC_BUILTIN.label + ": " + when {
            nfc == null -> "tidak diperiksa"
            !nfc.adapterPresent -> "tidak ada adapter"
            !nfc.readerModeSupported -> "adapter ada, reader mode MIFARE tidak didukung"
            else -> "siap"
        } + ")"
        if (boardReaderPaths.isNotEmpty()) {
            parts += "(node board/SPI reader: " + boardReaderPaths.joinToString(", ") + ")"
        }
        val real = realSerialPorts
        if (real.isNotEmpty()) {
            parts += "(port serial nyata: " + real.joinToString(", ") + ")"
        } else if (serialPorts.isNotEmpty()) {
            parts += "(port serial nyata: tidak ada — " +
                "${serialPorts.size} port kernel hantu (/dev/ttyC*, ttyGS*, ttyP*) diabaikan)"
        }
        if (nativeEngineStatus != null) {
            parts += "(engine native: " + nativeEngineStatus + ")"
        }
        usbControllerState?.let { st ->
            if (st == "adb" || st == "configured" || st.contains("gadget")) {
                parts += "(⛔ controller USB mode '$st' = GADGET ⇒ bus USB host " +
                    "DIMATIKAN ⇒ reader on-board tidak ter-enumerate ⇒ **CABUT " +
                    "KABEL USB** lalu tunggu 10 detik, reader akan muncul)"
            }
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
                    "  - ${d.vidPidHex} ${d.productName.ifBlank { "(tanpa nama)" }} " +
                        "[${d.manufacturerName.ifBlank { "?" }}] izin=${d.hasPermission}" +
                        " class=${d.deviceClass} iface=${d.interfaceCount}" +
                        (if (d.isDecardReader) " <reader DECARD>" else "") +
                        (if (d.isNxpReader) " <reader NXP>" else ""),
                )
            }
        }
        usbControllerState?.let { st ->
            appendLine("controller USB (sys.usb.state): $st" +
                (if (st == "adb" || st == "configured") {
                    // ⭐⭐⭐ 30 Des 2026 — instruksi LAMA ("CABUT KABEL USB")
                    // menyesatkan: pada Gate asli Decard P18Q, mencabut kabel
                    // **tidak** mengembalikan bus host internal selama tablet
                    // masih dalam mode gadget (`sys.usb.state=adb`) — dan
                    // `sys.usb.state` **tidak** kembali ke normal dengan
                    // sendirinya setelah kabel dicabut.
                    //
                    // ✅ Yang benar: **REBOOT perangkat** (mode gadget hilang
                    // ⇒ bus host hidup ⇒ reader USB on-board ter-enumerate),
                    // lalu **test tanpa kabel & tanpa ADB**.
                    "  ⛔ GADGET ⇒ bus host mati ⇒ REBOOT perangkat, lalu test tanpa kabel & tanpa ADB"
                } else {
                    ""
                }))
        }
        appendLine(
            "node board/SPI reader: " +
                (boardReaderPaths.joinToString(", ").ifBlank { "(tidak ada)" }),
        )
        appendLine("port serial nyata: " + (realSerialPorts.joinToString(", ").ifBlank { "(tidak ada)" }))
        appendLine(
            "port serial (semua, termasuk port hantu kernel): " +
                (serialPorts.joinToString(", ").ifBlank { "(tidak ada)" }),
        )
        appendLine("engine native: " + (nativeEngineStatus ?: "tidak diperiksa"))
        if (readerOpenAttempts.isNotEmpty()) {
            appendLine("percobaan buka reader:")
            readerOpenAttempts.forEach { appendLine("  - $it") }
        }
    }
}
