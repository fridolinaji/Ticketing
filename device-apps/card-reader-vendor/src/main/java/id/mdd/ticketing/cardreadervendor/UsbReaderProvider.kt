package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.util.Log
import id.mdd.ticketing.shared.device.CardReaderHeuristics
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐ F8.2b — Provider tunggal untuk reader DECARD.
 *
 * Tanggung jawab:
 *  1. Cari reader DECARD yang terhubung (VID:PID `257B:A001`).
 *  2. Pastikan **permission USB** sudah diberikan ⇒ kalau belum, minta.
 *  3. Menyediakan [UsbHostTransport] yang sudah ter-open.
 *
 * ⭐ **Permission fail-closed**: tanpa izin, [openTransport] mengembalikan
 *   `null` — bukan membaca reader secara diam-diam.
 *
 * ⚠️ **Syarat hardware (terverifikasi 26 Nov 2026, D2 Mini):**
 *   Device harus dalam mode **USB HOST**. Mencolok kabel USB ke PC membuatnya
 *   mode GADGET ⇒ port USB-A mati power ⇒ reader tidak terlihat.
 */
object UsbReaderProvider {

    private const val TAG = "UsbReaderProvider"

    private val permissionRequested = AtomicBoolean(false)

    /**
     * ⭐⭐ F8.2d — Apakah operator **pernah** menyetujui reader ini?
     *
     * Di-ingat lintas re-enumerate (reader DECARD reset USB tiap ±74 detik ⇒
     * device path berubah ⇒ grant lama basi). Tanpa ingatan ini, setiap
     * re-enumerate memunculkan dialog "Allow" lagi dan operator tidak bisa
     * memakai app.
     *
     * Bukti (D2 Mini, 30 Nov 2026) — `dumpsys usb` "Device preferences":
     * `DeviceFilter[mVendorId=9595,mProductId=40961,…]: id.mdd.ticketing.loket.debug`
     * ⇒ Android **auto-grant** device yang cocok saat attach, tanpa dialog.
     */
    @Volatile
    private var operatorApprovedReader: Boolean = false

    /**
     * ⭐⭐⭐ True kalau engine ticketing vendor SUDAH aktif di proses ini.
     *
     * ⚠️ Penting untuk [MddProbe]: probe membuat instance `mddMoneyLib`
     * **sendiri** ⇒ konteks kunci/halDriver tidak ada ⇒ panggilan balik
     * native→Java memakai method ID NULL ⇒ **SIGABRT ⇒ app mati**
     * (bukti 3 Des 2026). Jadi probe **harus dilewati** kalau engine app
     * sedang aktif — reader juga sudah ter-open (double open ⇒ chaos).
     */
    @Volatile
    var engineActive: Boolean = false

    /** ⭐ Hasil permintaan terakhir: ditolak operator? */
    @Volatile
    private var lastRequestDenied: Boolean = false

    /** Digest permission terakhir (untuk monitoring). */
    @Volatile
    var lastPermissionGranted: Boolean? = null
        private set

    /**
     * Pasang context aplikasi. Panggil sekali saat app start.
     */
    fun install(context: Context) {
        AndroidUsbConnection.installContext(context)
    }

    /**
     * Cari reader DECARD yang terhubung.
     *
     * @return device reader, atau `null` kalau tidak ada.
     */
    fun findReader(context: Context): UsbDevice? {
        val manager = context.usbManagerOrNull() ?: return null
        return manager.deviceList.values.firstOrNull { device ->
            device.vendorId == UsbHostTransport.READER_VENDOR_ID &&
                device.productId == UsbHostTransport.READER_PRODUCT_ID
        }
    }

    /**
     * ⭐ Daftar semua device USB yang ter-enumerate (vid, pid).
     *
     * Dipakai mesin kandidat pembuka reader (mode `AUSB`).
     */
    fun usbDevices(context: Context): List<Pair<Int, Int>> {
        val manager = context.usbManagerOrNull() ?: return emptyList()
        return manager.deviceList.values.map { it.vendorId to it.productId }
    }

    /**
     * ⭐⭐⭐ KANDIDAT READER — **tidak hardcode** satu VID:PID.
     *
     * 28 Des 2026 (Aji): reader harus **dinamis** sesuai device yang dipakai.
     * Perangkat Gate klien diklaim punya **reader built-in** ⇒ modelnya belum
     * tentu `257B:A001` ⇒ asumsi lama membuat reader tak pernah ditemukan.
     *
     * ⇒_DEVICE YANG TERDETEKSI_ yang jadi target `dc_open` — bukan ID bawaan.
     * Urutan picking:
     *  1. Reader DECARD yang sudah proven (`257B:A001`).
     *  2. Device USB yang *terlihat* sebagai smartcard (nama produk /
     *     class smartcard / HID).
     *  3. Device USB lain — tetap jadi kandidat (beberapa reader reporting
     *     class generik `0x00`/`0xFF`).
     *
     * ⭐ Membaca kartu tetap jadi **pembeda** ⇒ kandidat yang bukan reader
     * akan gagal saat `dc_card_n_hex` dan dilewati oleh rantai transport.
     */
    fun findCandidateReader(context: Context): UsbDevice? {
        val manager = context.usbManagerOrNull() ?: return null
        val devices = manager.deviceList.values
        val known = devices.firstOrNull { device ->
            device.vendorId == UsbHostTransport.READER_VENDOR_ID &&
                device.productId == UsbHostTransport.READER_PRODUCT_ID
        }
        if (known != null) return known

        return devices
            .filter { device ->
                CardReaderHeuristics.looksLikeSmartCardReader(
                    vendorId = device.vendorId,
                    productId = device.productId,
                    productName = device.productName ?: "",
                    manufacturerName = device.manufacturerName ?: "",
                    // ⭐⭐⭐ 30 Des 2026 — teruskan USB class device ⇒ reader
                    // class smart-card (0x0B) dengan productName kosong pun
                    // terdeteksi.
                    deviceClass = device.deviceClass,
                )
            }
            .minByOrNull { device -> device.interfaceCount }
    }

    /**
     * ⭐⭐⭐ Reader yang **hanya** bisa ditemukan lewat heuristik.
     *
     * 30 Des 2026 — `findReader()` (cocok **eksak** `257B:A001`) dipakai
     * engine produksi Gate ⇒ device dengan VID:PID lain **tidak pernah**
     * mendapat izin USB ⇒ `dc_open` = -1 ⇒ kartu tidak pernah terbaca.
     *
     * ⇒ Semua jalur yang butuh device USB (izin, buka transport) memakai
     *   kandidat **dinamis** ini. `findCandidateReader()` sudah memprioritaskan
     *   reader DECARD yang proven, jadi tidak ada regresi untuk tablet uji.
     */
    fun findAnyReader(context: Context): UsbDevice? = findCandidateReader(context)

    /**
     * Apakah reader ada **dan** permission-nya sudah diberikan?
     */
    fun isReaderReady(context: Context): Boolean {
        val manager = context.usbManagerOrNull() ?: return false
        val device = findAnyReader(context) ?: return false
        return manager.hasPermission(device)
    }

    /**
     * Minta permission USB reader (memicu dialog Android).
     *
     * Aman dipanggil berkali-kali — request kedua diabaikan.
     *
     * @return true kalau permission sudah ada (tidak perlu dialog).
     */
    fun requestPermission(context: Context, force: Boolean = false): Boolean {
        val manager = context.usbManagerOrNull() ?: return false
        // ⭐⭐⭐ Pakai kandidat DINAMIS, bukan cocok eksak `257B:A001`.
        //   Reader Gate model lain tidak punya ID itu ⇒ izin tidak pernah
        //   diminta ⇒ `dc_open` selalu -1 ⇒ kartu tidak pernah terbaca.
        val device = findAnyReader(context) ?: return false

        if (manager.hasPermission(device)) {
            lastPermissionGranted = true
            return true
        }

        // ⭐ `force` dipakai setelah reader RE-ENUMERATE: device path berubah ⇒
        // grant lama basi ⇒ one-shot flag tidak boleh menghalangi request baru.
        if (!force && !permissionRequested.compareAndSet(false, true)) return false

        val pendingIntent = AndroidUsbConnection.permissionIntent(context, device)
        manager.requestPermission(device, pendingIntent)
        Log.i(TAG, "Permission USB reader diminta (device=${device.deviceName})")
        return false
    }

    /**
     * Buka transport reader.
     *
     * @return transport yang sudah ter-open, atau `null` kalau reader tidak ada
     *         / permission belum diberikan.
     */
    fun openTransport(context: Context): UsbHostTransport? {
        val manager = context.usbManagerOrNull() ?: return null
        // ⭐⭐⭐ Kandidat DINAMIS (lihat `findAnyReader`).
        val device = findAnyReader(context) ?: return null

        if (!manager.hasPermission(device)) {
            lastPermissionGranted = false
            return null
        }
        lastPermissionGranted = true

        return AndroidUsbConnection.openReader()
    }

    /**
     * Dipanggil oleh [UsbPermissionReceiver] setelah user menjawab dialog.
     *
     * ⭐⭐ F8.2d — Ingat hasil ini **lintas re-enumerate**:
     * operator yang sudah menyetujui reader ini tidak boleh dilewati
     * dialog yang sama lagi saat reader reset USB (±74 detik).
     */
    fun onPermissionResult(granted: Boolean) {
        lastPermissionGranted = granted
        permissionRequested.set(false)
        if (granted) {
            operatorApprovedReader = true
            lastRequestDenied = false
        } else {
            lastRequestDenied = true
        }
        Log.i(
            TAG,
            "Hasil permission USB reader: $granted " +
                "(sudahDisetujuiOperator=$operatorApprovedReader, ditolakTerakhir=$lastRequestDenied)",
        )
    }

    /**
     * ⭐⭐ Dipanggil saat reader **re-enumerate** (broadcast
     * `USB_DEVICE_ATTACHED`).
     *
     * ⚠️ **Masalah yang ini katanya:** reader DECARD reset USB secara berkala
     * ⇒ device path berubah (`001/016` → `017` → …) ⇒ permission Android
     * yang terikat ke path lama jadi **basi**. Reader tidak bisa dibuka lagi
     * sampai user menyetujui dialog permission yang baru.
     *
     * Solusinya dua lapis:
     *  1. **"Always allow"** — dengan mendaftarkan DeviceFilter pada
     *     receiver `USB_DEVICE_ATTACHED`, app masuk daftar "Device
     *     preferences" ⇒ Android auto-grant tanpa dialog.
     *  2. **Re-request** — sebagai jaring pengaman, kalau permission tetap
     *     belum ada (user belum pernah centang "always allow"), minta ulang.
     *
     * @param context context aplikasi.
     * @param device device yang baru ter-attach.
     */
    fun onReaderAttached(context: Context, device: UsbDevice) {
        val manager = context.usbManagerOrNull() ?: return

        // ⭐⭐⭐ 30 Des 2026 — heuristik (bukan hardcode DECARD) ⇒ NXP on-board
        // (VID 0x0471) di Gate P18Q ikut dapat permission.
        val isOurReader = CardReaderHeuristics.looksLikeSmartCardReader(
            vendorId = device.vendorId,
            productId = device.productId,
            productName = device.productName ?: "",
            manufacturerName = device.manufacturerName ?: "",
            deviceClass = device.deviceClass,
        )

        // ⭐⭐ F8.2d — Keputusan pakai policy pure (bisa diuji tanpa Android).
        val decision = UsbPermissionPolicy.decide(
            hasPermissionNow = manager.hasPermission(device),
            isOurReader = isOurReader,
            operatorApprovedBefore = operatorApprovedReader,
            lastRequestWasDenied = lastRequestDenied,
        )

        Log.i(
            TAG,
            "Reader attach ${device.deviceName} → keputusan=$decision " +
                "(sudahDisetujuiOperator=$operatorApprovedReader, ditolakTerakhir=$lastRequestDenied)",
        )

        when (decision) {
            UsbPermissionPolicy.Decision.IGNORE -> return

            UsbPermissionPolicy.Decision.USE_EXISTING_PERMISSION -> {
                lastPermissionGranted = true
                Log.i(TAG, "Permission reader sudah ada untuk ${device.deviceName}")
                return
            }

            UsbPermissionPolicy.Decision.OPEN_WITHOUT_ASKING -> {
                // ⭐⭐ Inti fix F8.2d: operator SUDAH pernah menyetujui reader ini.
                // Re-enumerate hanya ganti path ⇒ grant lama basi, tapi jangan
                // ganggu operator dengan dialog yang sama lagi.
                // Android auto-grant device yang cocok DeviceFilter saat attach.
                lastPermissionGranted = true
                Log.i(
                    TAG,
                    "Reader re-attach ${device.deviceName} → operator sudah pernah menyetujui; " +
                        "buka tanpa dialog",
                )
                // Beri kesempatan Android auto-grant path baru.
                permissionRequested.set(false)
                return
            }

            UsbPermissionPolicy.Decision.REQUEST_PERMISSION -> {
                // Permission lama basi (path berubah) ⇒ minta ulang untuk path ini.
                // Reset flag supaya request ini benar-benar tereksekusi.
                permissionRequested.set(false)
                lastPermissionGranted = false
                Log.i(TAG, "Reader re-attach ${device.deviceName} → request permission ulang")
                requestPermission(context)
            }
        }
    }

    /** Reset state (dipakai saat device re-attach). */
    fun reset() {
        permissionRequested.set(false)
        lastPermissionGranted = null
    }
}
