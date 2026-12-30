package id.mdd.ticketing.gate.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.mdd.ticketing.gate.data.GateRepository
import id.mdd.ticketing.gate.data.GateResult
import id.mdd.ticketing.gate.domain.CardGateState
import id.mdd.ticketing.gate.domain.GateBarrierController
import id.mdd.ticketing.gate.domain.GateBarrierInstaller
import id.mdd.ticketing.gate.domain.GateCardCoordinator
import id.mdd.ticketing.gate.domain.GateFlow
import id.mdd.ticketing.gate.domain.GateState
import id.mdd.ticketing.gate.domain.Operation
import id.mdd.ticketing.shared.api.TicketingCode
import id.mdd.ticketing.shared.device.DeviceSettings
import id.mdd.ticketing.shared.gate.DeviceKeyReadiness
import id.mdd.ticketing.gate.hardware.GateAdbTcpController
import id.mdd.ticketing.gate.hardware.GateDiagnosticsCollector
import id.mdd.ticketing.gate.hardware.IoProfileDto
import id.mdd.ticketing.shared.gate.GateSyncRequest
import id.mdd.ticketing.shared.gate.KeyReadinessState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ⭐ ViewModel alur gerbang.
 *
 * Meng-driving [GateFlow] (state machine murni) dengan I/O repository.
 */
class GateViewModel(
    private val repository: GateRepository,
    private val terminal: String,
    /**
     * ⭐⭐⭐ KOORDINATOR KARTU — jalur **tap kartu** di gerbang.
     *
     * Nullable supaya unit test & mode tiket-QR-only tetap jalan.
     * Kalau `null`, tap kartu tidak boleh diklaim berhasil (fail-closed).
     */
    private val cardCoordinator: GateCardCoordinator? = null,
    /**
     * ⭐⭐⭐ PENAGA KUNCI PERANGKAT — fail-closed.
     *
     * Nullable supaya unit test & mode tiket-QR-only tetap jalan.
     * Kalau `null` ⇒ **tap kartu ditolak** (fail-closed), bukan diteruskan.
     */
    private val keyReadiness: DeviceKeyReadiness? = null,
    /**
     * Sumber konfigurasi device (shared key, token, SN) untuk key ceremony.
     * Mengembalikan `null` kalau device belum diprovisioning.
     */
    private val deviceSettingsProvider: () -> DeviceSettings? = { null },
    /**
     * ⭐⭐⭐ PENYIMPAN HARGA GATE — cache lokal device.
     *
     * Harga gerbang diambil dari master server (`gate/sync`) lalu
     * disimpan supaya gerbang **tetap bisa menolak/memotong offline**.
     *
     * Default `{}` ⇒ tidak menyimpan apa pun (aman untuk unit test &
     * mode tiket-QR-only).
     */
    private val feeSaver: (Int) -> Unit = {},
    /**
     * ⭐⭐⭐ FASE 7 — PENYIMPAN FEE **PER GATE**.
     *
     * Server kirim `gate_fees[]` (harga tiap `kode_gate`). Device menyimpan
     * tiap harga di cache lokalnya ⇒ gerbang offline tetap tahu harga
     * wahana yang benar (bukan harga produk pertama).
     */
    private val feePerGateSaver: (Int, Int) -> Unit = { _, _ -> },
    /**
     * ⭐⭐⭐ FASE 7 — pencatat gate aktif device (dari sync `kode_gate`).
     *
     * Dipakai device untuk memilih fee saat potong saldo.
     */
    private val activeGateSetter: (Int) -> Unit = {},
    /**
     * ⭐⭐⭐ PENYIMPAN PROFIL I/O (reader & palang) dari server.
     *
     * 28 Des 2026: konfigurasi I/O per perangkat datang dari `gate/sync`
     * ⇒ perangkat berbeda tidak butuh rebuild APK.
     */
    private val ioProfileSetter: (IoProfileDto?) -> Unit = {},
    /**
     * ⭐⭐⭐ SN perangkat — untuk laporan diagnosa (30 Des 2026).
     *
     * Diisi dari `settings.sn`. Kosong ⇒ laporan tetap terkirim, tapi SN
     * diambil dari kredensial device di sisi server.
     */
    private val deviceSn: String = "",
) : ViewModel() {

    private val _state = MutableStateFlow<GateState>(GateState.Idle)
    val state: StateFlow<GateState> = _state.asStateFlow()

    /**
     * ⭐⭐⭐ FASE 7 — gate yang dilayani device ini (`kode_gate`).
     *
     * 0 = belum diketahui / ambigu. Dipakai UI (pita "GATE N") + pemilihan
     * fee saat potong saldo.
     */
    private val _kodeGate = MutableStateFlow(0)
    val kodeGate: StateFlow<Int> = _kodeGate.asStateFlow()

    /**
     * ⭐⭐⭐ Status kesiapan kunci perangkat — ditampilkan di UI.
     *
     * Gate **tidak boleh** membuka palang sebelum status ini
     * [KeyReadinessState.isVerified].
     */
    val keyState: StateFlow<KeyReadinessState> =
        keyReadiness?.state ?: MutableStateFlow(KeyReadinessState())

    /**
     * ⭐⭐⭐ Periksa & (kalau perlu) perbarui kesiapan kunci.
     *
     * - Sudah terverifikasi ⇒ **tidak ada panggilan jaringan** (aman offline).
     * - Belum terverifikasi ⇒ jalankan key ceremony + cek parity.
     *
     * @return true kalau perangkat boleh beroperasi.
     */
    suspend fun ensureKeyReady(): Boolean {
        val readiness = keyReadiness ?: return false
        if (readiness.isVerified) return true

        val settings = deviceSettingsProvider() ?: return false
        return readiness.verify(settings).isVerified
    }

    /**
     * ⭐⭐⭐ Verifikasi kunci saat aplikasi dibuka (status awal untuk UI).
     */
    fun refreshKeyReadiness() {
        viewModelScope.launch {
            ensureKeyReady()
        }
    }

    /**
     * ⭐⭐⭐ SINKRON HARGA GATE DARI MASTER SERVER.
     *
     * Tanpa ini, `GateFeeCache.fee` = 0 forever ⇒ coordinator menolak
     * semua tap (fail-closed fee-0, lihat `GateCardCoordinator`).
     *
     * Aturan:
     * - Harga **> 0** ⇒ disimpan ke cache device.
     * - Harga **0** / server gagal ⇒ **cache lama dipertahankan**
     *   (jangan timpa 0 — harga "belum diketahui" ≠ "gratis").
     *
     * Kegagalan tidak melempar — gerbang tetap jalan dengan harga cache.
     */
    fun refreshMasterFee() {
        viewModelScope.launch {
            when (val result = repository.sync(GateSyncRequest(terminal = terminal))) {
                is GateResult.Success -> {
                    val price = result.data.productPrice
                    if (price > 0) {
                        feeSaver(price)
                    }

                    // ⭐ FASE 7 — simpan harga PER GATE (tiap wahana bedah).
                    result.data.gateFees.forEach { fee ->
                        if (fee.price > 0) {
                            feePerGateSaver(fee.kodeGate, fee.price)
                        }
                    }

                    // ⭐ FASE 7 — gate milik terminal ini (0 = ambigu).
                    _kodeGate.value = result.data.kodeGate
                    activeGateSetter(result.data.kodeGate)
                    // ⭐⭐⭐ PROFIL I/O (28 Des 2026) — reader & palang.
                    ioProfileSetter(result.data.ioProfile)
                }
                is GateResult.Failure -> {
                    // Biarkan harga lama — harga 0 akan menolak semua tap.
                }
            }
        }
    }

    /** Tiket terakhir yang sukses redeemed — dipakai untuk `exit`. */
    private var activeTicket: String? = null

    /**
     * ⭐ Tiket di-scan.
     *
     * Flow: inquiry → (kalau ticket punya akses) redeem.
     */
    fun onTicketScanned(ticketNo: String) {
        if (!GateFlow.canScanNext(_state.value)) {
            // ⭐ Masih menunggu exit tiket sebelumnya.
            return
        }

        _state.value = GateState.Busy(Operation.INQUIRY)

        viewModelScope.launch {
            when (val result = repository.inquiry(ticketNo, terminal)) {
                is GateResult.Success -> {
                    val data = result.data
                    _state.value = GateFlow.onInquirySuccess(
                        ticketNo = data.ticketNo.ifBlank { ticketNo },
                        terminal = data.terminal.ifBlank { terminal },
                        expiredAt = data.expiredAt,
                    )

                    // ⭐ Lanjut otomatis ke redeem — flow gate: inquiry lalu redeem.
                    redeem(ticketNo)
                }

                is GateResult.Failure -> {
                    _state.value = GateFlow.onError(_state.value, result.code, result.message)
                }
            }
        }
    }

    /** Tukar tiket (dipanggil otomatis setelah inquiry sukses). */
    private fun redeem(ticketNo: String) {
        _state.value = GateState.Busy(Operation.REDEEM)

        viewModelScope.launch {
            when (val result = repository.redeem(ticketNo, terminal)) {
                is GateResult.Success -> {
                    activeTicket = ticketNo
                    _state.value = GateFlow.onRedeemSuccess(ticketNo, terminal)
                }

                is GateResult.Failure -> {
                    _state.value = GateFlow.onError(_state.value, result.code, result.message)
                }
            }
        }
    }

    /**
     * ⭐ Sensor detect melewati gerbang → catat exit.
     */
    fun onExitDetected() {
        val ticketNo = activeTicket ?: return

        _state.value = GateState.Busy(Operation.EXIT)

        viewModelScope.launch {
            when (val result = repository.exit(ticketNo, terminal)) {
                is GateResult.Success -> {
                    activeTicket = null
                    _state.value = GateFlow.onExitSuccess(ticketNo)
                }

                is GateResult.Failure -> {
                    _state.value = GateFlow.onError(_state.value, result.code, result.message)
                }
            }
        }
    }

    /** ⭐ Kembali ke idle (setelah operator menutup pesan). */
    fun reset() {
        if (GateFlow.canScanNext(_state.value)) {
            _state.value = GateState.Idle
        }
    }

    // ── JALUR KARTU ───────────────────────────────────────────────────

    /**
     * ⭐⭐⭐ TAP KARTU DI GERBANG — alur server-authoritative (K-C).
     *
     * ```
     * 1. kartu ditap
     * 2. ⭐ BACA UID saja (tidak ada write ke kartu)
     * 3. ⭐ DEDUCT di SERVER (server yang memotong saldo)
     * 4. buka palang (hanya kalau server bilang boleh)
     * ```
     *
     * ⭐ **Palang menunggu jawaban server** — server yang otoritatif atas
     *   saldo. Kalau server tak terjangkau ⇒ tap DITOLAK (fail-closed K-A1).
     *
     * @param timeoutMs timeout pencarian & operasi kartu.
     */
    fun onCardTapped(timeoutMs: Int = 8000) {
        val coordinatorRef = cardCoordinator

        // ⛔ Tanpa coordinator ⇒ tap kartu tidak boleh diklaim berhasil.
        if (coordinatorRef == null) {
            _state.value = GateState.Error(
                code = -1,
                message = "Reader kartu tidak siap — tap kartu tidak diproses.",
                operation = Operation.CARD_TAP,
            )
            return
        }

        viewModelScope.launch {
            // ⭐⭐⭐ FAIL-CLOSED: kunci perangkat harus terverifikasi DULU.
            //
            // Dicek sebelum kartu disentuh — jadi tidak ada baca saldo,
            // tidak ada potong saldo, tidak ada buka palang kalau kunci
            // belum terverifikasi.
            if (!ensureKeyReady()) {
                _state.value = GateState.Error(
                    code = TicketingCode.DEVICE_KEY_NOT_READY,
                    message = keyReadiness?.state?.value?.message
                        ?: "Kunci perangkat belum terverifikasi — tap kartu ditolak.",
                    operation = Operation.CARD_TAP,
                )
                return@launch
            }

            val outcome = runCatching {
                coordinatorRef.processTap(timeoutMs = timeoutMs)
            }

            val tap = outcome.getOrElse { e ->
                _state.value = GateState.Error(
                    code = -1,
                    message = "Gagal memproses kartu: ${e.message}",
                    operation = Operation.CARD_TAP,
                )
                return@launch
            }

            _state.value = when (val s = tap.state) {
                is CardGateState.Deducted -> {
                    // ⭐⭐⭐ Server sudah yang memotong saldo (server-authoritative).
                    // Tidak ada lagi sync async: deduct terjadi di server
                    // SEBELUM palang dibuka, jadi tidak ada laporan yang
                    // bisa tertinggal saat device offline.
                    GateFlow.onCardTapSuccess(
                        balanceAfter = tap.balanceAfter ?: 0,
                    )
                }

                is CardGateState.RolledBack -> GateState.Error(
                    code = -1,
                    message = "Palang gagal, saldo dikembalikan ke kartu.",
                    operation = Operation.CARD_TAP,
                )

                is CardGateState.Error -> GateState.Error(
                    code = s.code,
                    message = s.message,
                    operation = Operation.CARD_TAP,
                )

                else -> GateState.Error(
                    code = -1,
                    message = "Saldo kartu tidak cukup untuk biaya gate.",
                    operation = Operation.CARD_TAP,
                )
            }
        }
    }

    companion object {
        /** Timeout operasi kartu di gate (ms). */
        const val CARD_TIMEOUT_MS = 8000

        /** ⭐⭐⭐ Event palang — **buka manual** oleh operator (P3.4). */
        const val BARRIER_EVENT_MANUAL_OPEN = "gate.barrier.manual_open"

        /** ⭐⭐⭐ Event palang — **tes palang** oleh teknisi (P3.4). */
        const val BARRIER_EVENT_TEST = "gate.barrier.test"
    }

    /**
     * ⭐⭐⭐ **BUKA PALANG MANUAL** — tanpa potong saldo (P3.4).
     *
     * Untuk kasus: pelanggan minta bantuan, kartu bermasalah, tiket hilang.
     * Palang **tetap** butuh operator menekan tombol ini secara sadar
     * (konfirmasi di UI) ⇒ bukan ters unintentionally.
     *
     * ⭐ Jejak dikirim ke server (`dolan/v1/gate/barrier-event`) supaya
     *   tercatat siapa & gerbang mana. Endpoint ini **tidak** memberi izin
     *   — palang normal tetap hanya terbuka setelah `card/deduct` sukses.
     *
     * ⭐ Kalau server tak terjangkau ⇒ palang **tetap boleh dibuka**
     *   (darurat operasional), tapi operator diberi tahu jejaknya belum
     *   terkirim — jujur, bukan diam-diam.
     *
     * @return pesan untuk operator.
     */
    suspend fun openBarrierManually(): String {
        val ok = GateBarrierController.open()
        val pesanPalang = if (ok) {
            "Palang dibuka manual."
        } else {
            "Palang GAGAL dibuka manual: ${GateBarrierController.lastError ?: "alasan tidak diketahui"}"
        }
        // ⭐⭐⭐ 30 Des 2026 — tampilkan respons mentah papan relay di LAYAR.
        // Tanpa ADB, layar = satu-satunya kanal bukti untuk teknisi.
        val raw = GateBarrierController.lastRawResponse?.trim()
        val pesanRaw = if (raw.isNullOrEmpty()) {
            ""
        } else {
            "\nBalasan gerbang: [" + raw + "]"
        }

        val jejak = repository.barrierEvent(
            terminal = terminal,
            event = BARRIER_EVENT_MANUAL_OPEN,
            ok = ok,
        )

        val pesanJejak = when (jejak) {
            is GateResult.Success -> " Jejak tercatat di server."
            is GateResult.Failure -> " ⚠️ Jejak BELUM terkirim ke server (${jejak.message})."
        }

        return pesanPalang + pesanRaw + pesanJejak
    }

    /**
     * ⭐⭐⭐ **TES PALANG** — buka-tutup tanpa transaksi (P3.4).
     *
     * Jejak juga dikirim ke server ⇒ teknisi punya bukti di sisi server,
     * bukan hanya di logcat perangkat.
     */
    /**
     * ⭐⭐⭐ KIRIM LAPORAN DIAGNOSIS PERANGKAT KE SERVER (30 Des 2026).
     *
     * ⭐⭐⭐ Kenapa ini ada: Gate asli Decard P18Q **tidak bisa dipakai ADB
     * lewat USB** (port USB tertutup) ⇒ `adb shell` tidak bisa dijalankan
     * ⇒ teknisi tidak bisa melihat apa yang terjadi di port serial palang.
     *
     * ⇒ App mendiagnosis dirinya sendiri (node device, alasan gagal buka
     *   port, jumlah byte tertulis, respons mentah board) lalu mengirim
     *   laporannya ke server lewat kanal WiFi yang sudah dipakai device.
     *
     * ⭐ Perintah yang dikirim hanya `*OUT<n>OFF#` (tutup) ⇒ aman, probe ini
     *   tidak pernah membuka palang.
     *
     * @return pesan untuk teknisi.
     */
    suspend fun kirimDiagnosa(): String {
        val laporan = withContext(Dispatchers.IO) {
            GateDiagnosticsCollector.collect()
        }
        val jumlahMembalas = laporan.lines().count {
            it.contains("RESPON=") && !it.contains("RESPON=(kosong)")
        }
        // ⭐ Identitas TIDAK dikirim — server ambil dari kredensial device
        // (lihat GateRepository.sendDiagnostics).
        val hasil = repository.sendDiagnostics(report = laporan)
        return when (hasil) {
            is GateResult.Success ->
                "Laporan diagnosa terkirim ke server. Kandidat yang membalas: $jumlahMembalas."
            is GateResult.Failure ->
                "GAGAL mengirim laporan: ${hasil.message}"
        }
    }

    /**
     * ⭐⭐⭐ CEK STATUS ADB TCP DI DEVICE (30 Des 2026).
     *
     * ⭐ Gate asli P18Q tidak bisa dipakai ADB lewat USB (port tertutup)
     * ⇒ status `persist.adb.tcp.port` + keberadaan `su` **hanya bisa dibaca
     * dari dalam device**. App membacanya lalu melaporkannya ke server ⇒
     * kita tahu jawabannya **tanpa kabel**.
     */
    suspend fun cekAdbTcp(): String {
        val status = withContext(Dispatchers.IO) { GateAdbTcpController.readState() }
        val laporan = status.ringkas()
        repository.sendDiagnostics(report = "=== STATUS ADB TCP ===\n$laporan", kind = "adb_tcp")
        return laporan
    }

    /**
     * ⭐⭐⭐ NYALAKAN ADB TCP (5555) DARI DALAM APP (30 Des 2026).
     *
     * ⭐ Kalau device punya `su` ⇒ set `persist.adb.tcp.port` + restart `adbd`.
     * `persist` dipakai supaya **bertahan setelah reboot**.
     */
    suspend fun nyalakanAdbTcp(): String {
        val hasil = withContext(Dispatchers.IO) { GateAdbTcpController.enableViaSu() }
        repository.sendDiagnostics(
            report = "=== NYALAKAN ADB TCP ===\n$hasil",
            kind = "adb_tcp",
        )
        return hasil
    }

    suspend fun testBarrier(): String {
        val hasil = GateBarrierInstaller.test()
        val ok = hasil.ok

        repository.barrierEvent(
            terminal = terminal,
            event = BARRIER_EVENT_TEST,
            ok = ok,
        )

        val raw = GateBarrierController.lastRawResponse?.trim()
        val pesanRaw = if (raw.isNullOrEmpty()) "" else
            "\nBalasan gerbang: [" + raw + "]"

        return if (ok) {
            "Tes berhasil — ${hasil.message}" + pesanRaw
        } else {
            "Tes GAGAL — ${hasil.message}" + pesanRaw
        }
    }
}
