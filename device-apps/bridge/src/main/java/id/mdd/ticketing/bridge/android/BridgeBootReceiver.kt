package id.mdd.ticketing.bridge.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import id.mdd.ticketing.bridge.autostart.BridgeAutostart

/**
 * ⭐ F6.11 — Autostart bridge saat perangkat dinyalakan.
 *
 * Logika keputusan ada di `BridgeAutostart` (bisa diuji tanpa perangkat) ✓;
 * kelas ini hanya menerjemahkan intent Android → foreground service.
 */
class BridgeBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action

        if (!BridgeAutostart.shouldStart(action)) return

        val serviceIntent = Intent(context, BridgeForegroundService::class.java)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(serviceIntent)
        } else {
            context.startService(serviceIntent)
        }
    }
}
