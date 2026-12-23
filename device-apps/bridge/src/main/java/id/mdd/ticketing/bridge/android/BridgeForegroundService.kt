package id.mdd.ticketing.bridge.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import id.mdd.ticketing.bridge.BridgeRuntime
import id.mdd.ticketing.bridge.gate.BarrierService
import id.mdd.ticketing.bridge.InMemoryBridgeConfig
import id.mdd.ticketing.bridge.print.PrintService
import id.mdd.ticketing.bridge.print.TcpPrintTransport
import id.mdd.ticketing.gate.hardware.BarrierTransportHolder
import id.mdd.ticketing.shared.device.DeviceConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * ⭐ F6.11 — Foreground service yang holding bridge tetap hidup.
 *
 * ⭐ Dipakai karena:
 *  1. Android boleh killing service background → bridge mati → gerbang tidak
 *     bisa dibuka. Foreground service = alat yang benar.
 *  2. Notifikasi memberi tanda ke operator bahwa bridge aktif.
 */
class BridgeForegroundService : Service() {

    override fun onCreate() {
        super.onCreate()

        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        // ⭐ P0-1 — konfigurasi device (mode/port/token/printer) dimuat dulu,
        //   baru server dinyalakan. Gagal start TIDAK boleh crash service.
        BridgeRuntime.config = InMemoryBridgeConfig()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            applyDeviceSettings()
            BridgeRuntime.start()
        }
    }

    /**
     * ⭐ Terapkan konfigurasi tersimpan ke [BridgeRuntime].
     *
     * Printer hanya dipasang kalau host-nya diisi — kalau kosong, endpoint
     * cetak akan menjawab "printer belum dikonfigurasi" (bukan crash) ✓.
     */
    private suspend fun applyDeviceSettings() {
        val settings = DeviceConfig(applicationContext).settings.first()

        BridgeRuntime.configure(
            mode = BridgeLauncher.resolveMode(settings.bridgeMode),
            port = settings.bridgePort,
            token = settings.bridgeToken,
            deviceId = settings.deviceId,
            deviceSecret = settings.deviceSecret,
            serverBaseUrl = settings.baseUrl,
        )

        val origins = BridgeLauncher.parseOrigins(settings.bridgeOrigins)

        if (origins.isNotEmpty()) {
            BridgeRuntime.allowedOrigins = origins
        }

        // ⭐⭐⭐ FASE 6 — bridge memakai transport palang YANG SAMA dengan APK
        // Gate (dari `BarrierTransportHolder`).
        //
        // Provider di-resolve **saat request** ⇒ transport yang dipasang /
        // diganti / dicabut belakangan tetap ikut terpakai, dan saat tidak
        // ada transport ⇒ `503 barrier_unavailable` (fail-closed).
        BridgeRuntime.barrierProvider = {
            val tr = BarrierTransportHolder.transport
            if (tr == null) {
                null
            } else {
                BarrierService { command -> tr.send(command) }
            }
        }

        if (settings.printerHost.isNotBlank()) {
            BridgeRuntime.printer = PrintService(
                TcpPrintTransport(settings.printerHost, settings.printerPort),
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // ⭐ START_STICKY → service otomatis hidup lagi setelah dibunuh sistem.
        return START_STICKY
    }

    override fun onDestroy() {
        BridgeRuntime.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val manager = getSystemService(NotificationManager::class.java) ?: return

        val channel = NotificationChannel(
            CHANNEL_ID,
            "Bridge Tiketing",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Menjaga bridge lokal (gerbang & reader) tetap aktif."
            setShowBadge(false)
        }

        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        return builder
            .setContentTitle("Bridge Tiketing aktif")
            .setContentText("Layanan gerbang lokal berjalan.")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "ticketing_bridge"
        private const val NOTIFICATION_ID = 4101
    }
}
