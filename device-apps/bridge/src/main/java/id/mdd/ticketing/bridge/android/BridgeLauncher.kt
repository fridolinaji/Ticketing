package id.mdd.ticketing.bridge.android

import android.content.Context
import android.content.Intent
import android.os.Build
import id.mdd.ticketing.shared.device.DeviceConfig
import id.mdd.ticketing.shared.device.DeviceSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * ⭐ P0-1 — Entry point bridge untuk APLIKASI (gate / loket).
 *
 * ⭐ Kenapa kelas ini ada:
 *  Modul `bridge` adalah **library** ⇒ tidak bisa di-install sendiri. Supaya
 *  bridge benar-benar hidup di tablet, **APK gate/loket harus memakainya**:
 *
 *   1. depend ke modul `:bridge` ⇒ service + receiver + permission ikut ter-merge
 *   2. memanggil [start] ⇒ konfigurasi disimpan & foreground service dinyalakan
 *
 *  Tanpa langkah 1 & 2, tombol "Buka Gerbang" / "Cetak Struk" di PWA **mati**
 *  di lapangan (bridge tidak pernah listen).
 *
 * ⭐ Fungsi murni ([resolveMode], [parseOrigins]) sengaja dipisah agar bisa
 *   diuji tanpa perangkat.
 */
object BridgeLauncher {

    const val MODE_GATE = "gate"
    const val MODE_LOKET = "loket"

    /** Port default bridge lokal. */
    const val DEFAULT_PORT = 8143

    /**
     * ⭐ Normalisasi mode bridge.
     *
     * Hanya `gate` & `loket` yang valid; sisanya jatuh ke `gate`
     * (mode paling ketat: gerbang).
     */
    fun resolveMode(raw: String?): String =
        if (raw?.trim()?.lowercase() == MODE_LOKET) MODE_LOKET else MODE_GATE

    /**
     * ⭐ Parse daftar origin web app yang boleh memanggil bridge.
     *
     * Dipisah koma, spasi dibersihkan, entri kosong dibuang.
     */
    fun parseOrigins(raw: String?): Set<String> =
        raw.orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    /**
     * ⭐ Simpan mode bridge & nyalakan foreground service.
     *
     * @param mode `gate` atau `loket` (dinormalisasi).
     */
    fun start(context: Context, mode: String) {
        val app = context.applicationContext
        val resolved = resolveMode(mode)

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val config = DeviceConfig(app)
            val current: DeviceSettings = config.settings.first()

            // Mode & token tetap disimpan supaya autostart saat boot
            // (BridgeBootReceiver → foreground service) memakai konfigurasi sama.
            config.save(
                current.copy(
                    bridgeMode = resolved,
                    bridgePort = if (current.bridgePort > 0) current.bridgePort else DEFAULT_PORT,
                    bridgeToken = current.bridgeToken,
                ),
            )

            val intent = Intent(app, BridgeForegroundService::class.java)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                app.startForegroundService(intent)
            } else {
                app.startService(intent)
            }
        }
    }
}
