package id.mdd.ticketing.bridge.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import id.mdd.ticketing.bridge.BridgeRuntime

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

        // ⭐ Gagal start TIDAK boleh crash service (mis. port sudah dipakai).
        BridgeRuntime.start()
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
