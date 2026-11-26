package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.util.Log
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
     * Apakah reader ada **dan** permission-nya sudah diberikan?
     */
    fun isReaderReady(context: Context): Boolean {
        val manager = context.usbManagerOrNull() ?: return false
        val device = findReader(context) ?: return false
        return manager.hasPermission(device)
    }

    /**
     * Minta permission USB reader (memicu dialog Android).
     *
     * Aman dipanggil berkali-kali — request kedua diabaikan.
     *
     * @return true kalau permission sudah ada (tidak perlu dialog).
     */
    fun requestPermission(context: Context): Boolean {
        val manager = context.usbManagerOrNull() ?: return false
        val device = findReader(context) ?: return false

        if (manager.hasPermission(device)) {
            lastPermissionGranted = true
            return true
        }

        if (!permissionRequested.compareAndSet(false, true)) return false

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
        val device = findReader(context) ?: return null

        if (!manager.hasPermission(device)) {
            lastPermissionGranted = false
            return null
        }
        lastPermissionGranted = true

        return AndroidUsbConnection.openReader()
    }

    /**
     * Dipanggil oleh [UsbPermissionReceiver] setelah user menjawab dialog.
     */
    fun onPermissionResult(granted: Boolean) {
        lastPermissionGranted = granted
        permissionRequested.set(false)
        Log.i(TAG, "Hasil permission USB reader: $granted")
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

        // Sudah ada permission untuk device ini? Tidak perlu apa-apa.
        if (manager.hasPermission(device)) {
            lastPermissionGranted = true
            Log.i(TAG, "Permission reader sudah ada untuk ${device.deviceName}")
            return
        }

        // Permission lama jadi basi karena path berubah ⇒ reset flag supaya
        // requestPermission() benar-benar memanggil dialog lagi.
        permissionRequested.set(false)
        lastPermissionGranted = false

        Log.i(TAG, "Reader re-attach ${device.deviceName} → request permission ulang")
        requestPermission(context)
    }

    /** Reset state (dipakai saat device re-attach). */
    fun reset() {
        permissionRequested.set(false)
        lastPermissionGranted = null
    }
}
