package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.util.Log

/**
 * ⭐⭐ F8.2b — Receiver permission USB reader DECARD.
 *
 * Android meminta izin user (dialog) sebelum app boleh membuka perangkat
 * USB. TANPA izin ini, `UsbManager.openDevice()` selalu `null` ⇒ reader tidak
 * bisa dipakai sama sekali.
 *
 * ⚠️ **Perilaku yang sudah terverifikasi (D2 Mini, 26 Nov 2026):**
 *   - Vendor app memakai DeviceFilter yang sama persis
 *     (`DeviceFilter[mVendorId=9595,mProductId=40961,...]`) dan **tetap** bisa
 *     memakai reader setelah device di-reboot — tanpa perlu login ulang.
 *   - Permission **direset** saat reboot ⇒ `requestPermission()` dipanggil
 *     ulang setiap device start.
 *
 * Receiver ini **hanya mencatat hasil** — logika retry ada di
 * [UsbReaderProvider] supaya alur bridge tetap satu arah.
 */
class UsbPermissionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AndroidUsbConnection.ACTION_USB_PERMISSION) return

        @Suppress("DEPRECATION")
        val device: UsbDevice? = intent.getParcelableExtra(AndroidUsbConnection.EXTRA_DEVICE)
        val granted = intent.getBooleanExtra(UsbManagerCompat.EXTRA_PERMISSION_GRANTED, false)

        Log.i(
            TAG,
            "Permission USB reader: granted=$granted device=${device?.deviceName ?: "?"}",
        )

        // Beri tahu provider (kalau aktif) supaya bisa lanjutkan operasi.
        UsbReaderProvider.onPermissionResult(granted)
    }

    companion object {
        private const val TAG = "UsbPermission"
    }
}

/** Konstanta `UsbManager.EXTRA_PERMISSION_GRANTED` — dipisah agar mudah diuji. */
internal object UsbManagerCompat {
    const val EXTRA_PERMISSION_GRANTED = "permission"
}
