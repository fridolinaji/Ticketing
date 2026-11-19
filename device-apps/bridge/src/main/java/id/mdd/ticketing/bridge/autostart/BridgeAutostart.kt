package id.mdd.ticketing.bridge.autostart

/**
 * ⭐ F6.11 — Keputusan autostart bridge.
 *
 * Logikanya dipisah dari Android supaya **bisa diuji tanpa perangkat** ✓.
 */
object BridgeAutostart {

    const val ACTION_BOOT_COMPLETED = "android.intent.action.BOOT_COMPLETED"
    const val ACTION_LOCKED_BOOT_COMPLETED = "android.intent.action.LOCKED_BOOT_COMPLETED"
    const val ACTION_MY_PACKAGE_REPLACED = "android.intent.action.MY_PACKAGE_REPLACED"

    /**
     * Apakah bridge harus dijalankan otomatis untuk aksi ini?
     *
     * `LOCKED_BOOT_COMPLETED` ikut ditangani supaya bridge hidup **sebelum**
     * pengguna membuka kunci layar (device gate dipakai saat booth dibuka).
     */
    fun shouldStart(action: String?): Boolean = when (action) {
        ACTION_BOOT_COMPLETED,
        ACTION_LOCKED_BOOT_COMPLETED,
        ACTION_MY_PACKAGE_REPLACED,
        -> true

        else -> false
    }
}
