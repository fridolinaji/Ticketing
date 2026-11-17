package id.mdd.ticketing.shared.device

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: androidx.datastore.core.DataStore<Preferences> by
    preferencesDataStore(name = "ticketing_device_config")

/**
 * ⭐ Konfigurasi runtime device.
 *
 * APK baru kita tidak boleh hardcode base URL / terminal / device token —
 * semuanya diisi saat provisioning (kode QR atau layar setup).
 *
 * ⭐ `sharedKey` = shared key 24 byte untuk key ceremony. ⭐ **Tidak pernah**
 * dikirim ke server; hanya dipakai untuk mendekripsi `debug_response`.
 */
data class DeviceSettings(
    /** Base URL server ticketing, mis. `http://10.0.0.5:8080/` ⭐ WAJIB berakhir `/`. */
    val baseUrl: String = "",
    /** Kode merchant. */
    val mid: String = "",
    /** Kode terminal/gerbang. */
    val tid: String = "",
    /** Device token (dikirim sebagai `debug_token`). */
    val deviceToken: String = "",
    /** Nomor seri device. */
    val sn: String = "",
    /** Shared key 24 byte (hex 48 char) untuk key ceremony. */
    val sharedKeyHex: String = "",
    /** Device id untuk sync antrean offline. */
    val deviceId: String = "",
) {
    val isConfigured: Boolean get() = baseUrl.isNotBlank() && tid.isNotBlank()
    val isKeyCeremonyReady: Boolean get() = sharedKeyHex.length == 48
}

/**
 * ☐ Penyimpanan konfigurasi device (DataStore).
 */
class DeviceConfig(private val context: Context) {

    private object Keys {
        val BASE_URL = stringPreferencesKey("base_url")
        val MID = stringPreferencesKey("mid")
        val TID = stringPreferencesKey("tid")
        val DEVICE_TOKEN = stringPreferencesKey("device_token")
        val SN = stringPreferencesKey("sn")
        val SHARED_KEY = stringPreferencesKey("shared_key_hex")
        val DEVICE_ID = stringPreferencesKey("device_id")
    }

    /** Alur konfigurasi saat ini. */
    val settings: Flow<DeviceSettings> = context.dataStore.data.map { p ->
        DeviceSettings(
            baseUrl = p[Keys.BASE_URL].orEmpty(),
            mid = p[Keys.MID].orEmpty(),
            tid = p[Keys.TID].orEmpty(),
            deviceToken = p[Keys.DEVICE_TOKEN].orEmpty(),
            sn = p[Keys.SN].orEmpty(),
            sharedKeyHex = p[Keys.SHARED_KEY].orEmpty(),
            deviceId = p[Keys.DEVICE_ID].orEmpty(),
        )
    }

    /** Simpan konfigurasi hasil provisioning. */
    suspend fun save(settings: DeviceSettings) {
        context.dataStore.edit { p ->
            p[Keys.BASE_URL] = settings.baseUrl
            p[Keys.MID] = settings.mid
            p[Keys.TID] = settings.tid
            p[Keys.DEVICE_TOKEN] = settings.deviceToken
            p[Keys.SN] = settings.sn
            p[Keys.SHARED_KEY] = settings.sharedKeyHex
            p[Keys.DEVICE_ID] = settings.deviceId
        }
    }
}
