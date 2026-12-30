package id.mdd.ticketing.gate.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * ⭐⭐⭐ PELUNCUR APP "GATE INTERFACE" VENDOR (30 Des 2026).
 *
 * ⭐⭐⭐ KENAPA INI ADA:
 *
 * Bukti dari manifest app vendor `co.id.mdd.gatep18q`:
 *  · punya `android.permission.READ_PRIVILEGED_PHONE_STATE` ⇒ **SYSTEM app**;
 *  · punya `BootReceiver` ⇒ jalan otomatis tiap boot;
 *  · activity-nya `co.id.mdd.gatep18q.FullscreenActivity` (exported = true).
 *
 * ⇒ App vendor punya hak buka `/dev/ttyS2` (port palang), sedangkan app kita
 *   adalah **user app biasa** ⇒ kemungkinan besar **tidak** bisa membukanya
 *   (`/dev/ttyS*` di Android 9 bergrup `uart`/`radio`, mode 0660).
 *
 * ⭐ Jalur tanpa USB: app kita membuka UI app vendor (melalui Intent — tidak
 * butuh `adb shell`), lalu teknisi menekan tombol buka di sana. App vendor
 * yang memegang port palang ⇒ palang bisa bergerak.
 *
 * ⚠️ Ini **bukan** otomatisasi palang: app vendor tidak mengekspos API
 * broadcast/Intent untuk palang (hanya 1 activity exported). Jadi kita hanya
 * membuka UI-nya — keputusan tetap di tangan teknisi.
 */
object GateVendorGateAppLauncher {

    private const val TAG = "GateVendorApp"
    private const val VENDOR_PACKAGE = "co.id.mdd.gatep18q"
    private const val VENDOR_ACTIVITY = "co.id.mdd.gatep18q.FullscreenActivity"

    /** ⭐ App vendor sudah terpasang? */
    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(VENDOR_PACKAGE, 0)
        true
    }.getOrDefault(false)

    /**
     * ⭐ Buka UI app vendor Gate Interface.
     *
     * @return true kalau UI berhasil dibuka.
     */
    fun launch(context: Context): Boolean {
        // ⭐ Coba activity spesifik dulu (punya tombol palang).
        val explicit = Intent().setComponent(ComponentName(VENDOR_PACKAGE, VENDOR_ACTIVITY))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val ok = runCatching { context.startActivity(explicit); true }.getOrDefault(false)
        if (ok) {
            Log.i(TAG, "Gate Interface vendor dibuka via activity eksplisit")
            return true
        }

        // ⭐ Fallback: activity launcher dari package.
        val fallback = runCatching {
            context.packageManager.getLaunchIntentForPackage(VENDOR_PACKAGE)
        }.getOrNull()
        if (fallback != null) {
            fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok2 = runCatching { context.startActivity(fallback); true }.getOrDefault(false)
            if (ok2) {
                Log.i(TAG, "Gate Interface vendor dibuka via launch intent")
                return true
            }
        }

        Log.w(TAG, "Gagal membuka Gate Interface vendor (apakah terpasang?)")
        return false
    }
}
