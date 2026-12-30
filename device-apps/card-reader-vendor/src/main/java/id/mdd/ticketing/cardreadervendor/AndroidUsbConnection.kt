package id.mdd.ticketing.cardreadervendor

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import id.mdd.ticketing.shared.device.CardReaderHeuristics

/**
 * ⭐⭐ Implementasi [UsbConnection] di atas `android.hardware.usb`.
 *
 * ⭐ Ini adalah **satu-satunya** tempat di seluruh codebase yang menyentuh
 *   Android USB API —Everything lain cukup bicara [UsbConnection] /
 *   [UsbHostTransport], sehingga bisa diuji tanpa hardware.
 *
 * Data endpoint reader DECARD (terverifikasi di D2 Mini, 26 Nov 2026):
 * ```
 * UsbInterface[mId=0, mClass=11]                    ← SmartCard class
 *   UsbEndpoint[mAddress=131, mMaxPacketSize=32]      ← bulk IN
 *   UsbEndpoint[mAddress=3,   mMaxPacketSize=32]      ← bulk OUT
 *   UsbEndpoint[mAddress=135, mMaxPacketSize=8]       ← interrupt
 * ```
 */
class AndroidUsbConnection(
    private val device: UsbDevice,
    private val usbInterface: UsbInterface,
    private val bulkIn: UsbEndpoint?,
    private val bulkOut: UsbEndpoint?,
    private val interrupt: UsbEndpoint?,
) : UsbConnection {

    private var connection: UsbDeviceConnection? = null

    override fun claimInterface(iface: Int, force: Boolean): Boolean {
        val ctx = appContext ?: return false
        val manager = ctx.usbManagerOrNull() ?: return false
        val conn = manager.openDevice(device) ?: return false
        val ok = conn.claimInterface(usbInterface, force)
        if (ok) connection = conn else conn.close()
        return ok
    }

    override fun releaseInterface(iface: Int) {
        val conn = connection ?: return
        runCatching { conn.releaseInterface(usbInterface) }
    }

    override fun bulkTransfer(
        endpoint: Int,
        buffer: ByteArray,
        length: Int,
        offset: Int,
        timeoutMillis: Int,
        outEndpoint: Boolean,
    ): Int {
        val conn = connection ?: return -1
        val ep = if (outEndpoint) bulkOut else bulkIn
            ?: return -1
        return conn.bulkTransfer(ep, buffer, length, offset, timeoutMillis)
    }

    override fun bulkTransfer(
        endpoint: Int,
        buffer: ByteArray,
        length: Int,
        offset: Int,
        timeoutMillis: Int,
    ): Int {
        val conn = connection ?: return -1
        val ep = bulkIn ?: return -1
        return conn.bulkTransfer(ep, buffer, length, offset, timeoutMillis)
    }

    override fun interruptTransfer(
        endpoint: Int,
        buffer: ByteArray,
        length: Int,
        timeoutMillis: Int,
    ): Int {
        val conn = connection ?: return -1
        val ep = interrupt ?: return -1
        // ⚠️ `UsbDeviceConnection.interruptTransfer` baru ada di API 26+.
        // D2 Mini = Android 7.1 (API 25) ⇒ fallback ke bulkTransfer pada
        // endpoint interrupt. Reader DECARD membalas status lewat endpoint ini.
        return conn.bulkTransfer(ep, buffer, length, 0, timeoutMillis)
    }

    override fun close() {
        val conn = connection ?: return
        runCatching { conn.releaseInterface(usbInterface) }
        runCatching { conn.close() }
        connection = null
    }

    companion object {
        /** Context aplikasi — di-set sekali oleh `UsbReaderProvider`. */
        @Volatile
        private var appContext: Context? = null

        /** Set context aplikasi (dipanggil sekali saat app start). */
        fun installContext(context: Context) {
            appContext = context.applicationContext
        }

        /**
         * Cari reader DECARD yangterhubung & sudah punya permission.
         *
         * @return device + transport siap pakai, atau `null` kalau reader tidak
         *         ada / permission belum diberikan.
         */
        fun openReader(timeoutMs: Int = UsbHostTransport.DEFAULT_TIMEOUT_MS): UsbHostTransport? {
            val ctx = appContext ?: return null
            val manager = ctx.usbManagerOrNull() ?: return null

            // ⭐⭐⭐ 30 Des 2026 — JANGAN hardcode `257B:A001`.
            // Reader on-board Gate asli (Decard P18Q) = chip NFC NXP
            // (VID 0x0471) ⇒ device itu **tidak pernah** bisa dibuka ⇒
            // `openReader()` null ⇒ **kartu tidak pernah terbaca**.
            //
            // Urutan kandidat:
            //  1. DECARD `257B:A001` (proven, tablet Loket).
            //  2. Kandidat DINAMIS dari `UsbReaderProvider.findCandidateReader()`
            //     (heuristik: DECARD, NXP on-board, USB class smart-card 0x0B,
            //     nama produk ber-"smart card"/"mifare"/"pcsc").
            //     ⇒ tidak membuka perangkat USB non-reader.
            val decard = manager.deviceList.values.firstOrNull { d ->
                d.vendorId == UsbHostTransport.READER_VENDOR_ID &&
                    d.productId == UsbHostTransport.READER_PRODUCT_ID
            }
            val dynamic = UsbReaderProvider.findCandidateReader(ctx)
            val candidates = listOfNotNull(decard, dynamic)
                .distinctBy { it.deviceName }

            for (device in candidates) {
                if (!manager.hasPermission(device)) continue

                val iface = device.findReaderInterface() ?: continue
                val transport = UsbHostTransport(
                    connection = AndroidUsbConnection(
                        device = device,
                        usbInterface = iface,
                        bulkIn = iface.findBulkIn(),
                        bulkOut = iface.findBulkOut(),
                        interrupt = iface.findInterrupt(),
                    ),
                    bulkInEndpoint = iface.findBulkIn()?.address ?: -1,
                    bulkOutEndpoint = iface.findBulkOut()?.address ?: -1,
                    interruptEndpoint = iface.findInterrupt()?.address ?: -1,
                    readTimeoutMs = timeoutMs,
                )
                if (transport.open()) return transport
            }
            return null
        }

        /** USB permission intent untuk reader ini. */
        fun permissionIntent(context: Context, device: UsbDevice): PendingIntent {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_IMMUTABLE
            } else {
                0
            }
            return PendingIntent.getBroadcast(
                context,
                0,
                Intent(ACTION_USB_PERMISSION),
                flags,
            )
        }

        /** Broadcast action saat user menyetujui/menolak permission USB. */
        const val ACTION_USB_PERMISSION = "id.mdd.ticketing.cardreadervendor.USB_PERMISSION"

        /** Extra device pada intent permission. */
        const val EXTRA_DEVICE = "device"
    }
}

/** Helper: ambil `UsbManager` dari context. */
internal fun Context.usbManagerOrNull(): UsbManager? =
    getSystemService(Context.USB_SERVICE) as? UsbManager

/** Helper: cari interface SmartCard pada device. */
internal fun UsbDevice.findReaderInterface(): UsbInterface? {
    val ifaces = (0 until interfaceCount).map { getInterface(it) }
    // ⭐ `UsbConstants.USB_CLASS_SMART_CARD` tidak tersedia di SDK level ini.
    // Nilai class SmartCard = 11 (USB Device Class Definition).
    return ifaces.firstOrNull { it.interfaceClass == USB_CLASS_SMART_CARD }
        ?: ifaces.firstOrNull()
}

/** USB Device Class: Smart Card = 11 (per USB Device Class Definition). */
internal const val USB_CLASS_SMART_CARD = 11

/** Helper: endpoint bulk IN. */
internal fun UsbInterface.findBulkIn(): UsbEndpoint? =
    (0 until endpointCount).map { getEndpoint(it) }
        .firstOrNull { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == UsbConstants.USB_DIR_IN }

/** Helper: endpoint bulk OUT. */
internal fun UsbInterface.findBulkOut(): UsbEndpoint? =
    (0 until endpointCount).map { getEndpoint(it) }
        .firstOrNull { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == UsbConstants.USB_DIR_OUT }

/** Helper: endpoint interrupt. */
internal fun UsbInterface.findInterrupt(): UsbEndpoint? =
    (0 until endpointCount).map { getEndpoint(it) }
        .firstOrNull { it.type == UsbConstants.USB_ENDPOINT_XFER_INT }
