package id.mdd.ticketing.shared.gate

import id.mdd.ticketing.shared.device.DeviceSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * ⭐⭐⭐ Status kesiapan kunci perangkat — pondasi **fail-closed**.
 *
 * ⭐ Kenapa kelas ini ada (2 Des 2026):
 * `DeviceKeyInstaller` (A3) sudah bisa menjalankan key ceremony + memverifikasi
 * parity device↔server, tapi **tidak pernah dipanggil siapa pun** ⇒
 * key ceremony itu dead code dan gerbang tetap bisa membuka palang tanpa
 * bukti kunci yang benar.
 *
 * ⭐⭐⭐ ATURAN KESALAHAN (fail-closed)
 * ------------------------------------
 * Status [KeyReadinessStatus.VERIFIED] **HANYA** bisa dicapai kalau
 * `isParityVerified = true` — artinya kunci yang dibaca dari native
 * (`getKeyJNI()`) identik dengan material yang dipegang server.
 *
 * Kunci canonical produksi itu **binary** (2 byte non-ASCII di depan) ⇒
 * `setRandom` tidak bisa mengangkutnya 1:1 ⇒ jalur install bukan bukti
 * yang sah. Parity-lah satu-satunya bukti.
 *
 * ⇒ Kalau ceremony gagal, server menolak, atau parity tidak cocok ⇒
 *   status [KeyReadinessStatus.FAILED] ⇒ **gerbang/loket menolak bekerja**.
 */
enum class KeyReadinessStatus {
    /** Belum diperiksa. */
    UNKNOWN,

    /** Terverifikasi: parity device = server. */
    VERIFIED,

    /** Gagal — perangkat tidak boleh beroperasi. */
    FAILED,
}

/**
 * Cuplinan status kesiapan kunci.
 *
 * @property status status saat ini.
 * @property message pesan yang layak ditampilkan ke operator.
 * @property isParityVerified true kalau kunci native terbukti identik
 *   dengan material server.
 */
data class KeyReadinessState(
    val status: KeyReadinessStatus = KeyReadinessStatus.UNKNOWN,
    val message: String = "Kunci perangkat belum diperiksa",
    val isParityVerified: Boolean = false,
) {
    /** True kalau perangkat boleh beroperasi. */
    val isVerified: Boolean get() = status == KeyReadinessStatus.VERIFIED
}

/**
 * ⭐⭐⭐ Antarmuka kesiapan kunci — supaya bisa di-fake di unit test.
 *
 * DeviceKeyReadiness (kelas konkret) mengimplementasikan ini. ViewModel
 * loket TIDAK butuh kelas konkret — cukup kontrak ini — supaya alur bisa
 * diuji tanpa native engine.
 */
interface KeyReadinessGate {
    /** Status kesiapan kunci — diamati UI. */
    val state: StateFlow<KeyReadinessState>

    /** True kalau kunci sudah terverifikasi. */
    val isVerified: Boolean

    /** Jalankan key ceremony + verifikasi parity. */
    suspend fun verify(settings: DeviceSettings): KeyReadinessState
}

/**
 * ⭐⭐⭐ Penaga kesiapan kunci perangkat.
 *
 * Menyatukan [DeviceKeyInstaller] dengan satu state yang bisa dibaca UI dan
 * dipakai sebagai **gerbang fail-closed** oleh gate & loket.
 */
class DeviceKeyReadiness(
    private val installer: DeviceKeyInstaller,
) : KeyReadinessGate {

    private val _state = MutableStateFlow(KeyReadinessState())

    /** Status kesiapan kunci — diamati UI. */
    override val state: StateFlow<KeyReadinessState> = _state.asStateFlow()

    /** True kalau kunci sudah terverifikasi. */
    override val isVerified: Boolean get() = _state.value.isVerified

    /**
     * Jalankan key ceremony + verifikasi parity.
     *
     * ⭐ **Tidak pernah melempar exception** — kegagalan jadi
     * [KeyReadinessStatus.FAILED], bukan crash. Device harus tetap bisa
     * menampilkan pesan ke operator.
     *
     * @param settings konfigurasi device (shared key, token, SN).
     * @return status terbaru.
     */
    override suspend fun verify(settings: DeviceSettings): KeyReadinessState {
        if (!settings.isKeyCeremonyReady) {
            return publish(
                KeyReadinessStatus.FAILED,
                "Shared key device belum terpasang — jalankan provisioning lebih dulu",
            )
        }

        val result = try {
            installer.install(settings)
        } catch (t: Throwable) {
            return publish(
                KeyReadinessStatus.FAILED,
                "Key ceremony gagal: " + (t.message ?: t.javaClass.simpleName),
            )
        }

        // ⭐⭐⭐ Syarat VERIFIED: sukses **DAN** parity terbukti.
        // `isInstalled` saja tidak cukup — jalur install (ASCII) tidak
        // membuktikan device & server memegang kunci yang sama.
        return if (result.isInstalled && result.isParityVerified) {
            publish(
                KeyReadinessStatus.VERIFIED,
                "Kunci perangkat terverifikasi (parity device = server)",
            )
        } else {
            publish(
                KeyReadinessStatus.FAILED,
                result.errorMessage.ifBlank { "Key ceremony tidak dapat diverifikasi" },
            )
        }
    }

    /** Set status tanpa menjalankan ceremony (mis. reset setelah provisioning). */
    fun reset(): KeyReadinessState = publish(KeyReadinessStatus.UNKNOWN, "Kunci perangkat belum diperiksa")

    private fun publish(status: KeyReadinessStatus, message: String): KeyReadinessState {
        val next = KeyReadinessState(
            status = status,
            message = message,
            isParityVerified = status == KeyReadinessStatus.VERIFIED,
        )
        _state.value = next
        return next
    }
}
