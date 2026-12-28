package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.gate.hardware.BarrierTransport
import id.mdd.ticketing.gate.hardware.GateBarrierProtocol
import kotlinx.coroutines.delay

/**
 * ⭐⭐⭐ FASE 5 — **pemasang transport palang** + tombol "Tes Palang".
 *
 * Tugasnya:
 *  1. **Pasang** transport palang dari pengaturan perangkat (port, channel,
 *     durasi tahan) — dipanggil saat app start / saat pengaturan berubah.
 *  2. **Status** palang untuk layar setup (terpasang atau tidak, alasan bila
 *     tidak).
 *  3. **Tes Palang** — buka-tutup sekali untuk memastikan kabel & channel
 *     benar, tanpa transaksi sungguhan.
 *
 * ⚠️ **Pabrik transport** (`transportFactory`) diisi pada **Fase 3** —
 * implementasi I/O (NDK/JNI · platform API `android.serialport` · UsbSerial).
 * Sampai itu terpasang, `apply()` memasang **tidak ada** transport ⇒ palang
 * **tidak aktif** ⇒ fail-closed (aturan A/B/C tetap utuh) dan status
 * menyatakannya terus terang, bukan diam-diam.
 */
object GateBarrierInstaller {

    /** Pengaturan palang dari perangkat. */
    data class Settings(
        /** Port serial papan relay, mis. `/dev/ttyS2`. */
        val serialPort: String,
        /** Channel relay (1..4). */
        val channel: Int,
        /** Durasi palang terbuka sebelum ditutup otomatis (ms). */
        val openHoldMs: Long,
        /**
         * ⭐⭐⭐ PROFIL PALANG dari server (28 Des 2026) — media/port/baud/
         * perintah/ekspektasi. `null` ⇒ pakai default vendor (`/dev/ttyS2`).
         */
        val profile: id.mdd.ticketing.gate.hardware.BarrierConfig? = null,
    )

    /** Status palang saat ini (untuk UI & log). */
    data class Status(
        /** True kalau transport palang terpasang ⇒ palang bisa dipakai. */
        val transportInstalled: Boolean,
        /** Channel relay aktif. */
        val channel: Int,
        /** Durasi tahan aktif (ms). */
        val openHoldMs: Long,
        /** Alasan kalau ada masalah (null = tidak ada). */
        val lastError: String?,
    )

    /** Hasil tes palang. */
    data class TestResult(
        /** True kalau tes berhasil (palang benar-benar terbuka). */
        val ok: Boolean,
        /** Pesan untuk operator. */
        val message: String,
    )

    /** Berapa lama palang dibuka saat tes (ms). */
    const val TEST_OPEN_MS = 3_000L

    /**
     * ⭐ Pabrik transport palang — **diisi Fase 3**.
     *
     * Diberi [Settings] ⇒ implementasi bisa memilih media (UART / USB) dan
     * membuka port sesuai pengaturan. `null` = belum ada ⇒ palang tidak aktif.
     */
    @Volatile
    var transportFactory: ((Settings) -> BarrierTransport?)? = null

    /**
     * ⭐ Pasang transport palang sesuai [settings].
     *
     * Aman dipanggil berulang (mis. setiap kali pengaturan berubah).
     */
    fun apply(settings: Settings): Status {
        val channel = settings.channel.coerceIn(1, GateBarrierProtocol.CHANNEL_COUNT)
        val holdMs = settings.openHoldMs.coerceIn(500L, 60_000L)

        GateBarrierController.defaultChannel = channel
        GateBarrierController.openHoldMs = holdMs

        val factory = transportFactory
        val transport: BarrierTransport? = if (factory == null) {
            null
        } else {
            runCatching { factory(settings.copy(channel = channel, openHoldMs = holdMs)) }.getOrNull()
        }

        if (transport == null) {
            GateBarrierController.installTransport(null)
            val pesan = if (factory == null) {
                "Transport palang belum tersedia pada build ini — palang tidak aktif"
            } else {
                "Port ${settings.serialPort} tidak bisa dipakai — palang tidak aktif"
            }
            return Status(
                transportInstalled = false,
                channel = channel,
                openHoldMs = holdMs,
                lastError = pesan,
            )
        }

        GateBarrierController.installTransport(transport)
        return Status(
            transportInstalled = true,
            channel = channel,
            openHoldMs = holdMs,
            lastError = null,
        )
    }

    /**
     * ⭐ Status palang saat ini.
     */
    fun status(): Status = Status(
        transportInstalled = GateBarrierController.transport != null,
        channel = GateBarrierController.defaultChannel,
        openHoldMs = GateBarrierController.openHoldMs,
        lastError = GateBarrierController.lastError
            ?: if (GateBarrierController.transport == null) "Transport palang belum terpasang" else null,
    )

    /**
     * ⭐ **Tes Palang** — buka 3 detik lalu tutup.
     *
     * Dipakai installer untuk memastikan kabel & channel benar **tanpa**
     * transaksi sungguhan.
     */
    suspend fun test(): TestResult {
        if (GateBarrierController.transport == null) {
            return TestResult(
                ok = false,
                message = "Transport palang belum terpasang — palang tidak bisa dites",
            )
        }

        val ok = GateBarrierController.open()
        if (!ok) {
            return TestResult(
                ok = false,
                message = GateBarrierController.lastError ?: "Palang gagal dibuka",
            )
        }

        delay(TEST_OPEN_MS)
        GateBarrierController.close()
        return TestResult(
            ok = true,
            message = "Palang dibuka ${TEST_OPEN_MS / 1000} detik lalu ditutup — port & channel OK",
        )
    }
}
