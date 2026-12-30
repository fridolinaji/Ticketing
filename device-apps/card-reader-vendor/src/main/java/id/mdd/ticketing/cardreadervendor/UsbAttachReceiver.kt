package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.util.Log
import id.mdd.ticketing.shared.device.CardReaderHeuristics

/**
 * ⭐⭐ F8.2b — Receiver **USB_DEVICE_ATTACHED** untuk reader DECARD.
 *
 * ## Kenapa receiver ini WAJIB ada (bukan cuma request permission saat start)
 *
 * ⭐ **Temuan empiris di D2 Mini (26 Nov 2026):**
 *   Reader DECARD melakukan **USB re-enumerate** secara berkala
 *   (`/dev/bus/usb/001/016` → `017` → `018` …). Setiap re-enumerate
 *   memberi **device path baru**, dan permission Android terikat ke path itu.
 *   ⇒ Permission yang sudah di-grant jadi **basi** dan reader tidak bisa
 *     dibuka lagi.
 *
 * ⭐ **Perbedaan dengan vendor app** (`com.mdd.dolan_tablet`):
 *   Vendor app mendaftarkan `DeviceFilter` pada component yang punya
 *   intent-filter **`android.hardware.usb.action.USB_DEVICE_ATTACHED`**
 *   (terbukti di `aapt2 dump xmltree` → `LauncherActivity`, meta-data
 *   `android.hardware.usb.action.USB_DEVICE_ATTACHED` → `@xml/...`).
 *
 *   Akibatnya vendor app masuk daftar **"Device preferences"** di
 *   `dumpsys usb` ⇒ user bisa centang **"Always allow from this
 *   application"** ⇒ Android **auto-grant** permission lagi setiap reader
 *   re-enumerate, **tanpa dialog**.
 *
 *   Receiver permission kita (action `USB_PERMISSION` milik sendiri) **tidak**
 *   mendaftarkan DeviceFilter ⇒ tidak masuk Device preferences ⇒ tidak bisa
 *   "always allow" ⇒ permission basi tiap reset.
 *
 * ## Solusi
 * Receiver ini mendaftarkan action `USB_DEVICE_ATTACHED` + DeviceFilter yang
 * **sama persis** dengan vendor app, sehingga:
 *  1. App masuk "Device preferences" ⇒ operator bisa centang "Always allow".
 *  2. Setiap reader re-enumerate ⇒ broadcast ini datang ⇒ app langsung
 *     request permission lagi untuk path yang baru.
 *
 * ## Perilaku
 * - Hanya memproses device yang cocok VID:PID `257B:A001`.
 * - Tidak melakukan operasi|USB di dalam receiver (dilarang — bisa ANR).
 *   Hanya mendaftarkan intent agar provider bisa lanjut di background.
 */
class UsbAttachReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_USB_DEVICE_ATTACHED) return

        @Suppress("DEPRECATION")
        val device: UsbDevice? = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        if (device == null) {
            Log.w(TAG, "USB_DEVICE_ATTACHED tanpa device")
            return
        }

        // ⭐⭐⭐ 30 Des 2026 — pakai heuristik (bukan hardcode DECARD) supaya
        // chip NFC on-board NXP (VID 0x0471) di Gate P18Q ikut dikenali ⇒
        // permission diminta saat attach.
        val isOurReader = CardReaderHeuristics.looksLikeSmartCardReader(
            vendorId = device.vendorId,
            productId = device.productId,
            productName = device.productName ?: "",
            manufacturerName = device.manufacturerName ?: "",
            deviceClass = device.deviceClass,
        )

        Log.i(
            TAG,
            "USB attach: ${device.deviceName} vid=${device.vendorId} " +
                "pid=${device.productId} ours=$isOurReader",
        )

        if (!isOurReader) return

        // Reader re-enumerate ⇒ path berubah ⇒ permission lama basi.
        // Minta ulang permission untuk device yang baru Attached.
        UsbReaderProvider.onReaderAttached(context, device)
    }

    companion object {
        private const val TAG = "UsbAttach"

        /**
         * Action standar Android untuk "perangkat USB baru terpasang".
         * ⭐ **WAJIB** ada di intent-filter receiver ini supaya app terdaftar
         *   di "Device preferences" dan bisa memakai "Always allow".
         */
        const val ACTION_USB_DEVICE_ATTACHED = "android.hardware.usb.action.USB_DEVICE_ATTACHED"
    }
}
