package id.mdd.ticketing.gatediagnostic

/**
 *  MODEL + LOGIKA PURE untuk APK diagnostik Gate.
 *
 *  Tujuan modul ini (28 Des 2026):
 * Klien melaporkan "kode 5 / kartu tidak ditemukan" di perangkat Gate
 * yang memakai **reader built-in** — sementara APK Gate kita hanya bisa
 * baca lewat **DECARD USB** (`VID 257B / PID A001`, hardcode di 4 tempat).
 *
 *  Kita TIDAK punya perangkat Gate asli  perangkatnya harus melapor
 *   kemampuannya sendiri. Modul ini collects + merapikan laporan itu.
 *
 *  Logika di sini **murni** (tanpa Android)  bisa diuji JVM.
 */
object DiagnosticReport {

    /**  Vendor reader DECARD yang dipakai di tablet Loket (proven). */
    const val KNOWN_READER_VENDOR = 0x257B
    const val KNOWN_READER_PRODUCT = 0xA001

    /** USB class = Smart Card (bukan reader MIFARE, tapi smartcard-ish). */
    const val USB_CLASS_SMART_CARD = 0x0B

    /** USB class = HID (beberapa reader USB muncul sebagai HID). */
    const val USB_CLASS_HID = 0x03

    /**  Batas device USB yang dicoba `dc_open` (tiap percobaan ~5-8 dtk). */
    const val MAX_OPEN_ATTEMPTS = 6

    /** Format hex 4 digit kecil — persis format yang dipakai driver DECARD. */
    fun hex4(value: Int): String = "%04x".format(value and 0xFFFF)

    /**
     *  Device USB yang dilihat OS.
     *
     * @param hasPermission apakah app sudah punya izin akses device tsb.
     */
    data class UsbDeviceInfo(
        val vendorId: Int,
        val productId: Int,
        val productName: String?,
        val manufacturer: String?,
        val deviceClass: Int,
        val interfaceCount: Int,
        val hasPermission: Boolean,
    ) {
        val vidPid: String get() = "${hex4(vendorId)}:${hex4(productId)}"
        val isKnownDecardReader: Boolean
            get() = vendorId == KNOWN_READER_VENDOR && productId == KNOWN_READER_PRODUCT
    }

    /**
     *  Kandidat reader, diurutkan Likely  mungkin.
     *
     * 1. Reader DECARD yang sudah dikenal (257B:a001) — proven di tablet Loket.
     * 2. Device USB smartcard-ish (class Smart Card / HID)  **kandidat
     *    reader built-in Gate** (vendor/ID-nya belum kita tahu).
     * 3. Device USB lain — tetap dicoba (beberapa reader reporting class
     *    generik 0x00 / 0xFF).
     */
    fun candidateReaders(devices: List<UsbDeviceInfo>): List<UsbDeviceInfo> =
        devices.sortedWith(
            compareBy(
                { if (it.isKnownDecardReader) 0 else 1 },
                { if (it.deviceClass == USB_CLASS_SMART_CARD) 0 else if (it.deviceClass == USB_CLASS_HID) 1 else 2 },
                { it.vendorId },
                { it.productId },
            ),
        ).take(MAX_OPEN_ATTEMPTS)

    /**
     *  Path untuk `BasicOper.dc_open` — **VID:PID device yang terdeteksi**,
     * bukan hardcode  inilah yang membuktikan apakah reader built-in Gate
     * bisa dibuka oleh driver DECARD.
     */
    fun openPath(device: UsbDeviceInfo): String =
        "${hex4(device.vendorId)}:${hex4(device.productId)}:bulk:bulk"

    /**  Ringkasan satu device USB untuk ditampilkan. */
    fun describeDevice(device: UsbDeviceInfo): String {
        val perms = if (device.hasPermission) "izin:YA" else "izin:BELUM"
        val cls = when (device.deviceClass) {
            USB_CLASS_SMART_CARD -> "SmartCard"
            USB_CLASS_HID -> "HID"
            0x00 -> "perangkat"
            else -> "class-${device.deviceClass}"
        }
        val name = device.productName?.takeIf { it.isNotBlank() } ?: "(tanpa nama)"
        val maker = device.manufacturer?.takeIf { it.isNotBlank() } ?: "(tanpa pabrikan)"
        val tag = if (device.isKnownDecardReader) "  <== READER DECARD KNOWN" else ""
        return "${device.vidPid}  $name / $maker  [$cls, iface=${device.interfaceCount}]  $perms$tag"
    }

    /**
     *  Hasil satu percobaan `dc_open` + baca anti-collision.
     *
     * @param openResult nilai balik `dc_open` (>0 = sukses).
     * @param cardStatus hasil `dc_card_n_hex` mentah, mis. "0000|ABCDEF" / "1003|...".
     */
    data class OpenAttempt(
        val vidPid: String,
        val openResult: Int,
        val cardStatus: String?,
        val uid: String?,
        val error: String? = null,
    ) {
        val openOk: Boolean get() = openResult > 0
        val cardFound: Boolean get() = uid != null
    }

    /**
     *  Kesimpulan otomatis — ini yang dibaca teknisi klien.
     *
     * Tidak boleh menebak: kalau tidak ada reader yang bisa dibuka,_app
     * harus bilang **"reader tidak tersedia"**, BUKAN "kartu tidak ditemukan".
     */
    fun conclusion(
        devices: List<UsbDeviceInfo>,
        attempts: List<OpenAttempt>,
        nfcPresent: Boolean,
        nfcReaderSupported: Boolean,
        serialPorts: List<String>,
    ): String {
        val lines = mutableListOf<String>()
        val working = attempts.filter { it.openOk }
        when {
            working.isEmpty() -> {
                lines += "KESIMPULAN: TIDAK ADA reader USB yang bisa dibuka oleh driver DECARD."
                lines += if (devices.isEmpty()) {
                    "  - Perangkat tidak punya device USB sama sekali (bukan USB host?),"
                    "    atau reader-nya built-in (bukan USB) => Gate WAJIB pakai jalur lain."
                } else {
                    "  - Device USB ada (${devices.size}) tapi tidak cocok untuk driver DECARD."
                }
                if (nfcPresent) {
                    lines += "  - NFC: ada di perangkat ini" +
                        if (nfcReaderSupported) {
                            " dan reader mode DIDUKUNG => jalur NFC built-indimaybe dipakai."
                        } else {
                            " tapi reader mode TIDAK didukung => MIFARE Classic via NFC tidak bisa."
                        }
                } else {
                    lines += "  - NFC: tidak ada di perangkat ini."
                }
                lines += "  => Gate TIDAK bisa membaca kartu dengan asumsi reader USB DECARD."
            }

            working.any { it.cardFound } -> {
                val ok = working.first { it.cardFound }
                lines += "KESIMPULAN: reader USB DECARD BEKERJA di perangkat ini."
                lines += "  - Device ${ok.vidPid} terbuka (dc_open=${ok.openResult}), kartu terbaca UID=${ok.uid}."
            }

            else -> {
                lines += "KESIMPULAN: reader USB DECARD TERBUKA, tapi kartu TIDAK terbaca (status 1003)."
                lines += "  - Reader: ${working.joinToString { it.vidPid + " (dc_open=" + it.openResult + ")" }}"
                lines += "  - Artinya: kartu belum menyentuh reader / reader tidak merefleksikan UID."
                lines += "  - Ulangi dengan kartu menempel, atau cek: kartu venue bukan MIFARE Classic."
            }
        }
        if (serialPorts.isNotEmpty()) {
            lines += "  - Port serial terdeteksi: ${serialPorts.joinToString(", ")} (kandidat palang)."
        }
        return lines.joinToString("\n")
    }

    /**
     *  Rakit laporan lengkap (teks polos, aman dikirim via WhatsApp).
     */
    fun render(
        deviceInfo: List<String>,
        devices: List<UsbDeviceInfo>,
        attempts: List<OpenAttempt>,
        nfcLines: List<String>,
        serialLines: List<String>,
        extraNotes: List<String> = emptyList(),
        /**
         * ⭐⭐⭐ Hasil uji mode `COM` (reader board/SPI).
         *
         * Gate asli punya reader SPI on-board (`/dev/dc_spi32765.0`) ⇒
         * diagnostik ini membuktikan mode mana yang benar-benar jalan.
         */
        boardLines: List<String> = emptyList(),
    ): String {
        val sb = StringBuilder()
        sb.appendLine("=== DIAGNOSTIK GATE — TICKETING WAHANA ===")
        sb.appendLine("Waktu: ${Timestamp.now()}")
        sb.appendLine()
        sb.appendLine("--- 1. INFORMASI PERANGKAT ---")
        deviceInfo.forEach { sb.appendLine("  $it") }
        sb.appendLine()
        sb.appendLine("--- 2. DEVICE USB ---")
        if (devices.isEmpty()) {
            sb.appendLine("  (tidak ada device USB)")
        } else {
            devices.forEach { sb.appendLine("  ${describeDevice(it)}") }
        }
        sb.appendLine()
        sb.appendLine("--- 3. UJI BUKA READER (BasicOper.dc_open) ---")
        if (attempts.isEmpty()) {
            sb.appendLine("  (tidak ada percobaan)")
        } else {
            attempts.forEach { a ->
                val status = a.error?.let { "ERROR $it" } ?: "dc_open=${a.openResult}"
                sb.appendLine("  ${a.vidPid}: $status" + (a.cardStatus?.let { ", card=$it" } ?: "") +
                    (a.uid?.let { ", UID=$it" } ?: ""))
            }
        }
        sb.appendLine()
        sb.appendLine("--- 4. NFC (built-in) ---")
        nfcLines.forEach { sb.appendLine("  $it") }
        sb.appendLine()
        sb.appendLine("--- 5. PORT SERIAL (kandidat palang) ---")
        serialLines.forEach { sb.appendLine("  $it") }
        boardLines.forEach { line ->
            sb.appendLine(line)
        }
        if (extraNotes.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("--- 6. CATATAN ---")
            extraNotes.forEach { sb.appendLine("  $it") }
        }
        sb.appendLine()
        sb.appendLine(conclusion(devices, attempts, nfcLines.any { it.contains("NFC: ada") },
            nfcLines.any { it.contains("reader mode DIDUKUNG") }, serialPortsForConclusion(serialLines)))
        return sb.toString()
    }

    /** Ambil daftar port dari baris "Port serial: ..." (dipakai untuk kesimpulan). */
    private fun serialPortsForConclusion(serialLines: List<String>): List<String> =
        serialLines.mapNotNull { line ->
            val idx = line.indexOf(' ')
            if (idx > 0) line.substring(idx + 1).trim().removePrefix("/dev/").takeIf { it.isNotBlank() } else null
        }
}

/** Timestamp sederhana tanpa dependency (WIB-ish lokal device). */
object Timestamp {
    fun now(): String = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", java.util.Locale.US).format(java.util.Date())
}
