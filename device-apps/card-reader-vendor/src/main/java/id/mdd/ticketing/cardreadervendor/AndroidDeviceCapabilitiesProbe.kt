package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.nfc.NfcAdapter
import android.util.Log
import id.mdd.ticketing.shared.device.CardReaderHeuristics
import id.mdd.ticketing.shared.device.NfcCapability
import id.mdd.ticketing.shared.device.ReaderCapabilities
import id.mdd.ticketing.shared.device.UsbDeviceInfo
import java.io.File

/**
 * ⭐⭐⭐ PROBE KEMAMPUAN PEMBACA KARTU DI PERANGKAT.
 *
 * 28 Des 2026 — tujuan:
 * APK Gate (dan Loket) harus bisa **melapor kemampuannya sendiri**, karena
 * perangkat Gate yang sesungguhnya diklaim punya **reader built-in** yang
 * belum tentu reader DECARD USB `257B:A001` seperti di tablet Loket.
 *
 * Tanpa probe ini, semua kegagalan berujung pesan yang sama
 * ("Kartu tidak ditemukan") ⇒ teknisi klien mengira kartunya salah,
 * padahal perangkatnya yang tidak punya jalur baca yang cocok.
 *
 * ⭐ Isi laporan **tidak memuat** UID kartu, saldo, token, atau credential.
 */
object AndroidDeviceCapabilitiesProbe {

    private const val TAG = "DeviceCapabilities"

    /** ⭐ Probe kemampuan perangkat — aman dipanggil kapan saja. */
    fun probe(context: Context): ReaderCapabilities {
        val app = context.applicationContext

        // ── USB ────────────────────────────────────────────────────────────
        val manager = runCatching { app.usbManagerOrNull() }.getOrNull()
        val mgr = manager
        val usbDevices = mgr?.deviceList?.values.orEmpty().map { device ->
            val product = device.productName ?: ""
            val manufacturer = device.manufacturerName ?: ""
            UsbDeviceInfo(
                vendorId = device.vendorId,
                productId = device.productId,
                productName = product,
                manufacturerName = manufacturer,
                hasPermission = runCatching { mgr?.hasPermission(device) == true }.getOrDefault(false),
                isDecardReader = CardReaderHeuristics.looksLikeSmartCardReader(
                    vendorId = device.vendorId,
                    productId = device.productId,
                    productName = product,
                    manufacturerName = manufacturer,
                ),
            )
        }.sortedBy { it.vidPidHex }

        // ⭐ Reader **proven** (cocok eksak) punya prioritas; kandidat lain
        //   tetap dilaporkan supaya teknisi bisa memastikan.
        val knownDecard = usbDevices.any {
            CardReaderHeuristics.isKnownDecardReader(it.vendorId, it.productId)
        }
        val candidateDecard = usbDevices.any { it.isDecardReader }
        val decardPresent = knownDecard || candidateDecard

        // ── NFC ────────────────────────────────────────────────────────────
        val nfc = runCatching {
            val adapter = NfcAdapter.getDefaultAdapter(app)
            NfcCapability(
                adapterPresent = adapter != null,
                enabled = runCatching { adapter?.isEnabled == true }.getOrDefault(false),
                readerModeSupported = runCatching { adapter?.isReaderOptionSupported == true }
                    .getOrDefault(false),
            )
        }.getOrNull()

        // ── Port serial (untuk palang / reader serial) ────────────────────
        val serialPorts = runCatching {
            File("/dev").listFiles()
                ?.filter { it.name.startsWith("tty") }
                ?.map { it.absolutePath }
                ?.sorted()
                .orEmpty()
        }.getOrDefault(emptyList())

        val caps = ReaderCapabilities(
            usbDevices = usbDevices,
            decardReaderPresent = decardPresent,
            decardPermissionGranted = decardPresent && usbDevices.any {
                it.isDecardReader && it.hasPermission
            },
            nfc = nfc,
            serialPorts = serialPorts,
        )

        Log.i(TAG, "probe kemampuan: ${caps.summary().replace("\n", " | ")}")
        return caps
    }
}
