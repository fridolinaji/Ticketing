package id.mdd.ticketing.gate.hardware

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * ⭐⭐⭐ PROFIL I/O PERANGKAT — reader & palang, **dari server**.
 *
 * 28 Des 2026 (Aji): *"pikirkan cara agar palang ini benar-benar sustain di
 * segala kondisi ketika APK Gate sudah diinstal di device sesungguhnya."*
 *
 * ─────────────────────────────────────────────────────────────────────────
 * Kenapa perlu:
 *  · Reader Gate asli = **SPI on-board** (`dc_open("COM", null, "/dev/dc_spi32765.0", 115200)`),
 *    sedangkan APK kita (sebelum S2+) hanya mencoba mode **USB** ⇒ di sana
 *    "Kartu tidak ditemukan" selamanya.
 *  · Model palang / port / baud bisa berbeda per lokasi ⇒ kalau dipatok di
 *    dalam APK, setiap perangkat baru butuh **build ulang**.
 *
 * ⇒ Solusi: **profil per terminal** dikirim server lewat `dolan/v1/gate/sync`
 *   (`io_profile`). APK jadi **generik**; yang berubah per perangkat = data.
 *
 * ─────────────────────────────────────────────────────────────────────────
 * GATE-TRIGGER:
 *  · Server TIDAK pernah memerintahkan "buka palang" lewat profil — palang
 *    hanya boleh terbuka kalau **transaksi server** mengizinkan (K-A1).
 *  · Profil hanya berisi **konfigurasi** (port/baud/perintah), bukan izin.
 */
@Serializable
data class IoProfileDto(
    @SerialName("reader") val reader: ReaderProfileDto? = null,
    @SerialName("barrier") val barrier: BarrierProfileDto? = null,
)

/**
 * ⭐ Profil **reader** kartu.
 *
 * Mode:
 *  · `auto_usb`  → `dc_open("AUSB", ctx, "", 0)` (vendor juga pakai ini).
 *  · `usb_vidpid`→ `dc_open("AUSB", ctx, "<vid>:<pid>:bulk:bulk", 0)`.
 *  · `com`       → `dc_open("COM", null, "<path>", baud)` ⭐ **reader board/SPI**.
 *  · `uart`      → mode COM ke port UART (`/dev/tty*`).
 */
@Serializable
data class ReaderProfileDto(
    @SerialName("mode") val mode: String = MODE_AUTO_USB,
    @SerialName("path") val path: String? = null,
    @SerialName("baud") val baud: Int = 115_200,
    @SerialName("vid_pid") val vidPid: String? = null,
) {
    companion object {
        const val MODE_AUTO_USB = "auto_usb"
        const val MODE_USB_VIDPID = "usb_vidpid"
        const val MODE_COM = "com"
        const val MODE_UART = "uart"
    }
}

/**
 * ⭐ Profil **palang**.
 *
 * Media:
 *  · `serial` → device node (`/dev/ttyS2` — default **benar** untuk tablet Gate
 *    asli, sesuai `GATE_INTERFACE_PORT` vendor).
 *  · `tcp`   → palang di jaringan (juga jalur **uji tanpa device asli**).
 *
 * `open_command`/`close_command`/`expect_open`/`expect_close` boleh `null`
 * ⇒ pakai protokol default `GateBarrierProtocol` (relay4, 9600, `*OUT{n}ON#`).
 */
@Serializable
data class BarrierProfileDto(
    @SerialName("media") val media: String = MEDIA_SERIAL,
    @SerialName("port") val port: String = "",
    @SerialName("host") val host: String? = null,
    @SerialName("baud") val baud: Int = 9_600,
    @SerialName("channel") val channel: Int = 1,
    @SerialName("open_hold_ms") val openHoldMs: Long = 5_000,
    @SerialName("open_command") val openCommand: String? = null,
    @SerialName("close_command") val closeCommand: String? = null,
    @SerialName("expect_open") val expectOpen: String? = null,
    @SerialName("expect_close") val expectClose: String? = null,
    @SerialName("timeout_ms") val timeoutMs: Long = 1_200,
) {
    companion object {
        const val MEDIA_SERIAL = "serial"
        const val MEDIA_TCP = "tcp"
    }
}

/** Mode pembacaan reader yang dipahami mesin. */
enum class ReaderMode { AUTO_USB, USB_VIDPID, COM, UART }

/** Media palang yang dipahami mesin. */
enum class BarrierMedia { SERIAL, TCP }

/**
 * ⭐ Konfigurasi reader hasil validasi profil.
 */
data class ReaderConfig(
    val mode: ReaderMode,
    val path: String?,
    val baud: Int,
    val vidPid: String?,
) {
    companion object {
        /**
         * ⭐ **Hint known-good** dari recon tablet Gate asli (11 Nov 2026):
         * reader board/SPI di `/dev/dc_spi32765.0` @ 115200.
         *
         * Dipakai **sebagai kandidat cadangan**, bukan sebagai asumsi utama —
         * device bisa punya node berbeda (mis. `/dev/dc_spi32766.0`).
         */
        val VENDOR_BOARD_HINTS: List<Pair<String, Int>> = listOf(
            "/dev/dc_spi32765.0" to 115_200,
        )
    }
}

/**
 * ⭐ Konfigurasi palang hasil validasi profil.
 */
data class BarrierConfig(
    val media: BarrierMedia,
    val port: String,
    val host: String?,
    val baud: Int,
    val channel: Int,
    val openHoldMs: Long,
    val openCommand: String?,
    val closeCommand: String?,
    val expectOpen: String?,
    val expectClose: String?,
    val timeoutMs: Long,
) {
    /** ⭐ Port serial effector (kosong untuk media TCP). */
    val serialPort: String? get() = port.takeIf { media == BarrierMedia.SERIAL && it.isNotBlank() }

    /** ⭐ `host:port` untuk media TCP. */
    val tcpEndpoint: String? get() = if (media == BarrierMedia.TCP && !host.isNullOrBlank()) "$host:$port" else null
}

/**
 * ⭐ Profil I/O tervalidasi (null = tidak ada / tidak valid ⇒ pakai default aman).
 */
data class IoProfile(
    val reader: ReaderConfig?,
    val barrier: BarrierConfig?,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        /** ⭐ Parse dari string JSON (payload `gate/sync`). Null kalau rusak. */
        fun parse(raw: String?): IoProfile? {
            if (raw.isNullOrBlank()) return null
            return runCatching { json.decodeFromString<IoProfileDto>(raw) }
                .getOrNull()
                ?.let { from(it) }
        }

        /** ⭐ Konversi DTO → domain, dengan validasi & default aman. */
        fun from(dto: IoProfileDto): IoProfile = IoProfile(
            reader = dto.reader?.let { r ->
                val mode = when (r.mode.lowercase()) {
                    ReaderProfileDto.MODE_USB_VIDPID -> ReaderMode.USB_VIDPID
                    ReaderProfileDto.MODE_COM -> ReaderMode.COM
                    ReaderProfileDto.MODE_UART -> ReaderMode.UART
                    else -> ReaderMode.AUTO_USB
                }
                val pathOk = !r.path.isNullOrBlank()
                ReaderConfig(
                    mode = mode,
                    path = r.path?.takeIf { pathOk },
                    baud = r.baud.takeIf { it > 0 } ?: 115_200,
                    vidPid = r.vidPid?.trim()?.takeIf { it.isNotBlank() },
                )
            },
            barrier = dto.barrier?.let { b ->
                val media = when (b.media.lowercase()) {
                    BarrierProfileDto.MEDIA_TCP -> BarrierMedia.TCP
                    else -> BarrierMedia.SERIAL
                }
                val host = b.host?.trim()?.takeIf { it.isNotBlank() }
                val portOk = if (media == BarrierMedia.TCP) host != null else b.port.isNotBlank()
                if (!portOk) {
                    null
                } else {
                    BarrierConfig(
                        media = media,
                        port = b.port.trim(),
                        host = host,
                        baud = b.baud.takeIf { it > 0 } ?: 9_600,
                        channel = b.channel.coerceIn(1, GateBarrierProtocol.CHANNEL_COUNT),
                        openHoldMs = b.openHoldMs.coerceIn(500, 60_000),
                        openCommand = b.openCommand?.trim()?.takeIf { it.isNotEmpty() },
                        closeCommand = b.closeCommand?.trim()?.takeIf { it.isNotEmpty() },
                        expectOpen = b.expectOpen?.trim()?.takeIf { it.isNotEmpty() },
                        expectClose = b.expectClose?.trim()?.takeIf { it.isNotEmpty() },
                        timeoutMs = b.timeoutMs.coerceIn(200, 10_000),
                    )
                }
            },
        )

        /** ⭐ Profil kosong (server tidak mengirim apa pun). */
        fun empty(): IoProfile = IoProfile(reader = null, barrier = null)
    }
}
