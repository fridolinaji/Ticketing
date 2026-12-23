package id.mdd.ticketing.bridge

import id.mdd.ticketing.bridge.autostart.BridgeAutostart
import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.bridge.gate.BarrierService
import id.mdd.ticketing.bridge.print.PrintService
import id.mdd.ticketing.bridge.heartbeat.BridgeHealth
import id.mdd.ticketing.bridge.heartbeat.HeartbeatClient
import id.mdd.ticketing.bridge.http.BridgeCors
import id.mdd.ticketing.bridge.http.BridgeRoutes
import id.mdd.ticketing.bridge.http.BridgeRouter
import id.mdd.ticketing.bridge.http.BridgeServer
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * ⭐ F6.11 — Runtime bridge: server lokal + loop heartbeat.
 *
 * Dipakai oleh `BridgeForegroundService` (dijalankan otomatis saat boot).
 */
object BridgeRuntime {

    /** Konfigurasi aktif (diisi setelah key ceremony). */
    @Volatile
    var config: BridgeConfig = InMemoryBridgeConfig()

    /**
     * ⭐ P0-1 — Printer opsional (diisi dari konfigurasi device).
     *
     * Kosong = printer belum dikonfigurasi ⇒ endpoint cetak menjawab
     * "printer belum dikonfigurasi" (bukan crash) ✓.
     */
    @Volatile
    var printer: PrintService? = null

    /**
     * ⭐⭐⭐ **FASE 6** — sumber barrier yang dibaca **saat request**.
     *
     * Bridge memakai transport palang **yang sama** dengan APK Gate
     * (lihat `BarrierTransportHolder` di `:shared`) ⇒ tidak ada dua jalur
     * buka palang yang berbeda fail-closed-nya.
     *
     * Mengembalikan `null` ⇒ `503 barrier_unavailable` (fail-closed).
     */
    @Volatile
    var barrierProvider: () -> BarrierService? = { null }

    /** Origin yang boleh memanggil bridge (halaman web di perangkat ini). */
    @Volatile
    var allowedOrigins: Set<String> = setOf("http://127.0.0.1:8137", "https://127.0.0.1:8137")

    @Volatile
    private var server: BridgeServer? = null

    private var heartbeatExecutor: ScheduledExecutorService? = null

    val isRunning: Boolean
        get() = server?.isRunning == true

    /**
     * ⭐ P0-1 — Terapkan konfigurasi perangkat ke bridge.
     *
     * Dipanggil oleh `BridgeForegroundService` sebelum server dinyalakan,
     * supaya mode / port / token **tidak pernah** hardcode.
     */
    fun configure(
        mode: String,
        port: Int,
        token: String,
        deviceId: String = "",
        deviceSecret: String = "",
        serverBaseUrl: String = "",
    ) {
        config = InMemoryBridgeConfig(
            deviceId = deviceId,
            deviceSecret = deviceSecret,
            bridgeToken = token,
            serverBaseUrl = serverBaseUrl,
            mode = mode,
            port = if (port > 0) port else 8143,
        )
    }

    /**
     * Jalankan server bridge + heartbeat.
     *
     * @return true kalau server berhasil bind.
     */
    fun start(
        card: CardService? = null,
        barrier: BarrierService? = null,
        printer: PrintService? = this.printer,
        barrierProvider: (() -> BarrierService?)? = this.barrierProvider,
    ): Boolean {
        if (server?.isRunning == true) return true

        val mode = when (config.mode.lowercase()) {
            "loket" -> BridgeMode.LOKET
            else -> BridgeMode.GATE
        }

        val router = BridgeRouter(
            mode = mode,
            cors = BridgeCors(allowedOrigins),
            authToken = config.bridgeToken.ifEmpty { null },
            routes = BridgeRoutes.standard(
                card = card,
                barrier = barrier,
                printer = printer,
                barrierProvider = barrierProvider ?: { barrier },
            ),
        )

        val started = BridgeServer(router = router, port = config.port)

        return try {
            started.start()
            server = started
            startHeartbeat()
            true
        } catch (e: Exception) {
            false
        }
    }

    fun stop() {
        heartbeatExecutor?.shutdownNow()
        heartbeatExecutor = null
        server?.stop()
        server = null
    }

    /**
     * Loop heartbeat. Jeda default 5 menit — cukup untuk "perangkat hidup"
     * tanpa membanjiri server.
     */
    fun startHeartbeat(intervalSeconds: Long = HEARTBEAT_INTERVAL_SECONDS) {
        if (heartbeatExecutor != null) return

        val executor = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "bridge-heartbeat").apply { isDaemon = true }
        }

        heartbeatExecutor = executor

        executor.scheduleWithFixedDelay(
            { beat() },
            HEARTBEAT_INITIAL_DELAY_SECONDS,
            intervalSeconds,
            TimeUnit.SECONDS,
        )
    }

    /** Kirim satu heartbeat (dipisahkan supaya bisa dipanggil manual/test). */
    fun beat(): HeartbeatClient.Result {
        val current = config

        if (current.deviceId.isEmpty() || current.deviceSecret.isEmpty() || current.serverBaseUrl.isEmpty()) {
            return HeartbeatClient.Result.Unreachable("konfigurasi belum lengkap")
        }

        val health = BridgeHealth(
            readerOk = false,
            barrierOk = false,
            printerOk = false,
            mode = current.mode,
            appVersion = APP_VERSION,
        )

        return HeartbeatClient(
            baseUrl = current.serverBaseUrl,
            deviceId = current.deviceId,
            deviceSecret = current.deviceSecret,
        ).beat(health)
    }

    const val HEARTBEAT_INTERVAL_SECONDS = 300L
    const val HEARTBEAT_INITIAL_DELAY_SECONDS = 30L
    const val APP_VERSION = "1.0.0"
}
