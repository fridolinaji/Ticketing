package id.mdd.ticketing.shared.device

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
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
/**
 * ⭐⭐⭐ Alamat server default untuk APK Gate & Loket.
 *
 * Server klien ticketing: `192.168.2.8` (LAN). Sertifikat HTTPS-nya memuat
 * IP ini di SAN ⇒ tablet boleh akses `https://192.168.2.8/` tanpa CA tambahan.
 *
 * Tujuannya: operator (bukan orang IT) **tak perlu mengetik URL** saat setup.
 * Masih bisa diubah di layar setup kalau server dipindah.
 */
const val DEFAULT_SERVER_BASE_URL = "https://192.168.2.8/"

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
    /**
     * ⭐⭐⭐ Nama operator kasir (jejak audit).
     *
     * Design doc 22 Des 2026 (D5): `username` yang dikirim ke endpoint
     * prepaid menandai **siapa** yang melakukan top-up / deduct. Sebelumnya
     * di-hardcode `"cashier"` ⇒ semua transaksi tercatat sebagai "cashier"
     * dan tak bisa ditelusuri ke orang.
     *
     * ⭐ Persisten (DataStore) ⇒ kasir tidak perlu mengetik ulang tiap
     *   restart aplikasi.
     */
    val operatorName: String = "",
    // ── ⭐ P0-1 — konfigurasi bridge (F6.9/F6.15) ───────────────────
    /** Mode bridge: `gate` atau `loket`. */
    val bridgeMode: String = "gate",
    /** Port HTTP lokal bridge. */
    val bridgePort: Int = 8143,
    /** Token bridge (wajib diisi di produksi; kosong = auth dimatikan). */
    val bridgeToken: String = "",
    /** Device secret untuk heartbeat lisensi. */
    val deviceSecret: String = "",
    /** Origin web app yang boleh memanggil bridge (dipisah koma). */
    val bridgeOrigins: String = "",
    /** Host printer ESC/POS (kosong = printer belum dikonfigurasi). */
    val printerHost: String = "",
    /** Port printer ESC/POS (standar kiosk = 9100). */
    val printerPort: Int = 9100,
    // ── ⭐ FASE 5 — konfigurasi palang gerbang ───────────────────────
    /**
     * ⭐ Port serial papan relay palang (mis. `/dev/ttyS2`).
     *
     * Default sama dengan `GATE_INTERFACE_PORT` di kontrak device vendor.
     */
    val gateSerialPort: String = "/dev/ttyS2",
    /** Channel relay palang (1..4). */
    val gateChannel: Int = 1,
    /** Berapa ms palang dibiarkan terbuka sebelum ditutup otomatis. */
    val gateOpenHoldMs: Long = 5_000L,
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
        // ⭐ FASE 5 — konfigurasi palang gerbang.
        val GATE_SERIAL_PORT = stringPreferencesKey("gate_serial_port")
        val GATE_CHANNEL = intPreferencesKey("gate_channel")
        val GATE_OPEN_HOLD_MS = longPreferencesKey("gate_open_hold_ms")
        // ⭐⭐⭐ Nama operator kasir (jejak audit, D5 22 Des 2026).
        val OPERATOR_NAME = stringPreferencesKey("operator_name")
        // ⭐ P0-1
        val BRIDGE_MODE = stringPreferencesKey("bridge_mode")
        val BRIDGE_PORT = intPreferencesKey("bridge_port")
        val BRIDGE_TOKEN = stringPreferencesKey("bridge_token")
        val DEVICE_SECRET = stringPreferencesKey("device_secret")
        val BRIDGE_ORIGINS = stringPreferencesKey("bridge_origins")
        val PRINTER_HOST = stringPreferencesKey("printer_host")
        val PRINTER_PORT = intPreferencesKey("printer_port")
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
            operatorName = p[Keys.OPERATOR_NAME].orEmpty(),
            bridgeMode = p[Keys.BRIDGE_MODE] ?: "gate",
            bridgePort = p[Keys.BRIDGE_PORT] ?: 8143,
            bridgeToken = p[Keys.BRIDGE_TOKEN].orEmpty(),
            deviceSecret = p[Keys.DEVICE_SECRET].orEmpty(),
            bridgeOrigins = p[Keys.BRIDGE_ORIGINS].orEmpty(),
            printerHost = p[Keys.PRINTER_HOST].orEmpty(),
            printerPort = p[Keys.PRINTER_PORT] ?: 9100,
            // ⭐ FASE 5 — konfigurasi palang.
            gateSerialPort = p[Keys.GATE_SERIAL_PORT] ?: "/dev/ttyS2",
            gateChannel = p[Keys.GATE_CHANNEL] ?: 1,
            gateOpenHoldMs = p[Keys.GATE_OPEN_HOLD_MS] ?: 5_000L,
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
            // ⭐⭐⭐ Nama operator — wajib ada (fail-closed di ViewModel).
            p[Keys.OPERATOR_NAME] = settings.operatorName
            // ⭐ P0-1
            p[Keys.BRIDGE_MODE] = settings.bridgeMode
            p[Keys.BRIDGE_PORT] = settings.bridgePort
            p[Keys.BRIDGE_TOKEN] = settings.bridgeToken
            p[Keys.DEVICE_SECRET] = settings.deviceSecret
            p[Keys.BRIDGE_ORIGINS] = settings.bridgeOrigins
            p[Keys.PRINTER_HOST] = settings.printerHost
            p[Keys.PRINTER_PORT] = settings.printerPort
            // ⭐ FASE 5 — konfigurasi palang.
            p[Keys.GATE_SERIAL_PORT] = settings.gateSerialPort
            p[Keys.GATE_CHANNEL] = settings.gateChannel
            p[Keys.GATE_OPEN_HOLD_MS] = settings.gateOpenHoldMs
        }
    }
}
