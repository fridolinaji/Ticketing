package id.mdd.ticketing.gate

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import id.mdd.ticketing.gate.data.GateRepository
import id.mdd.ticketing.gate.ui.GateBarrierSetupSection
import id.mdd.ticketing.gate.ui.GateVendorGateAppLauncher
import id.mdd.ticketing.gate.hardware.GateAdbTcpController
import id.mdd.ticketing.gate.ui.GateReaderDiagnosticsDialog
import id.mdd.ticketing.gate.ui.GateReaderDiagnosticsSection
import id.mdd.ticketing.gate.ui.GateScreen
import id.mdd.ticketing.gate.ui.GateViewModel
import id.mdd.ticketing.gate.domain.CardServiceUidReader
import id.mdd.ticketing.gate.domain.GateBarrierController
import id.mdd.ticketing.gate.domain.GateBarrierInstaller
import id.mdd.ticketing.gate.hardware.SerialPortDiscovery
import id.mdd.ticketing.gate.hardware.IoProfileDto
import id.mdd.ticketing.gate.hardware.IoProfile
import id.mdd.ticketing.gate.hardware.BarrierTransportFactory
import id.mdd.ticketing.gate.domain.GateCardCoordinator
import id.mdd.ticketing.gate.domain.GateFeeCache
import id.mdd.ticketing.gate.domain.PrepaidGateCardApi
import id.mdd.ticketing.bridge.android.BridgeLauncher
import id.mdd.ticketing.bridge.card.CardServiceFactory
import id.mdd.ticketing.shared.api.PrepaidApi
import id.mdd.ticketing.shared.device.DeviceConfig
import id.mdd.ticketing.shared.device.DeviceClaimClient
import id.mdd.ticketing.shared.device.DeviceSettings
import id.mdd.ticketing.shared.device.DeviceSetupScreen
import id.mdd.ticketing.shared.gate.DeviceKeyCeremony
import id.mdd.ticketing.shared.gate.DeviceKeyInstaller
import id.mdd.ticketing.shared.gate.DeviceKeyReadiness
import id.mdd.ticketing.shared.gate.GateApi
import id.mdd.ticketing.shared.gate.KeyCeremonyClient
import id.mdd.ticketing.shared.network.ApiClientFactory
import id.mdd.ticketing.cardreadervendor.MddNativeEngine
import id.mdd.ticketing.cardreadervendor.ReaderProfileHolder
import id.mdd.ticketing.cardreadernfc.AndroidMifareGateway
import id.mdd.ticketing.cardreadernfc.NfcCardReader
import id.mdd.ticketing.cardreadernfc.NfcReaderFactory
import id.mdd.ticketing.shared.card.ProbeableCardReader
import id.mdd.ticketing.cardreadervendor.UsbReaderProvider
import id.mdd.ticketing.cardreadervendor.VenuePayloadProvider

/**
 * ⭐ Gate
 *
 * ⭐ APK Gate — validasi tiket QR & kartu di gerbang wahana.
 *
 * Flow: scan QR → inquiry → redeem → buka barrier → sensor → exit.
 * State machine ada di `GateFlow` (murni, teruji tanpa perangkat).
 */
class MainActivity : ComponentActivity() {

    /**
     * ⭐⭐⭐ PEMBACA KARTU DINAMIS (28 Des 2026, Aji).
     *
     * Kandidat transport ke-2: **NFC built-in**.
     *
     * ⚠️ Hanya disiapkan kalau perangkat benar-benar mendukung reader mode
     * MIFARE Classic — tablet T2mini `isReaderOptionSupported = false` ⇒
     * **tidak** ⇒ rantai transport otomatis melewati jalur ini (nol regresi
     * untuk perangkat DECARD yang sudah terbukti).
     */
    @Volatile
    private var nfcReader: ProbeableCardReader? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ⭐ P0-1 — nyalakan bridge lokal (HTTP 127.0.0.1:8xxx) supaya PWA
        //   bisa buka gerbang & cetak struk di perangkat ini.
        BridgeLauncher.start(applicationContext, BridgeLauncher.MODE_GATE)

        // ⭐⭐⭐ CLAIM READER DECARD (USB Host) sendiri — WAJIB DI GATE.
        //
        // ⭐⭐ BUG FIELD 28 Des 2026: `UsbReaderProvider.install()` HANYA
        //   dipanggil di app LOKET ⇒ Gate TIDAK PERNAH mendaftarkan konteks
        //   USB reader ⇒ `dc_open` tidak pernah jalan ⇒ Gate selalu
        //   "Kartu tidak ditemukan" walau reader sudah terpasang.
        //
        // ⚠️ Permission USB di Android = dialog sekali per device. Kalau
        //   operator menolak, `requestPermission` dipanggil lagi tiap app
        //   start supaya operator bisa menyetusnya di kemudian hari.
        //
        // ⚠️ Tablet harus mode USB HOST. Kalau dikabel ke PC (mode GADGET),
        //   port USB-A mati power ⇒ reader tidak terlihat.
        UsbReaderProvider.install(applicationContext)
        UsbReaderProvider.requestPermission(applicationContext)

        // ⭐⭐⭐ Siapkan kandidat transport NFC (reader mode WAJIB main thread).
        runCatching {
            val adapter = android.nfc.NfcAdapter.getDefaultAdapter(applicationContext)
            if (adapter != null) {
                val factory = NfcReaderFactory(adapter, this)
                if (factory.isReaderModeSupported()) {
                    factory.enable()
                    nfcReader = NfcCardReader(AndroidMifareGateway.fromFactory(factory))
                }
            }
        }.onFailure {
            Log.w("GateNfc", "siapkan NFC reader gagal: ${it.message}")
        }

        // ⭐⭐⭐ P1 — PASANG TRANSPORT PALANG (multi-media, dari profil server).
        //
        // ★ Sebelumnya `transportFactory` = null ⇒ palang selalu "belum
        //   terpasang" ⇒ fail-closed ⇒ palang tidak pernah bisa membuka.
        // ★ Sekarang: kandidat dihitung **saat runtime** (serial/TCP + auto
        //   discovery port) ⇒ perangkat yang dicolak-colak langsung ketemu
        //   tanpa restart app; kandidat gagal punya cooldown 30 detik.
        // ★ Probe = perintah **TUTUP** relay (fail-safe).
        GateBarrierInstaller.transportFactory = { settings ->
            BarrierTransportFactory.buildAuto(
                config = settings.profile,
                probeChannel = settings.channel,
                // ⭐ Node reader board (SPI) TIDAK boleh dipakai palang.
                exclude = SerialPortDiscovery.boardReaderPaths().toSet(),
            )
        }

        // ⭐⭐ Muat harga gate dari cache lokal — dipakai untuk jalur
        // tap-kartu supaya **offline tetap bisa memotong saldo**.
        GateFeeCache.load(applicationContext)

        val config = DeviceConfig(applicationContext)

        setContent {
            MaterialTheme {
                Surface {
                    val settings by config.settings.collectAsState(initial = DeviceSettings())

                    // ⭐⭐⭐ FASE 5 — pasang transport palang dari pengaturan
                    // perangkat (port serial, channel, durasi tahan).
                    //
                    // Dipanggil ulang setiap pengaturan berubah ⇒ kabel/
                    // perangkat baru langsung terdeteksi tanpa restart app.
                    //
                    // ⚠️ Sampai Fase 3 (implementasi I/O) terpasang, transport
                    // = null ⇒ palang TIDAK aktif ⇒ fail-closed (aturan A/B/C).
                    // ⭐⭐⭐ PROFIL I/O per perangkat (dari server `gate/sync`).
                    var ioProfileState by remember { mutableStateOf<IoProfile?>(null) }

                    // ⭐⭐⭐ Status palang untuk operator (28 Des 2026).
                    //    Di-refresh berkala ⇒ palang yang mati/tidak terkonfigurasi
                    //    langsung terlihat, bukan diam-diam.
                    var barrierStatusText by remember { mutableStateOf<String?>(null) }
                    LaunchedEffect(Unit) {
                        while (true) {
                            val st = GateBarrierInstaller.status()
                            barrierStatusText = if (st.transportInstalled) {
                                "Palang: siap (ch ${st.channel})"
                            } else {
                                "Palang: belum terkonfigurasi — ${st.lastError ?: "periksa Setup"}"
                            }
                            delay(5_000)
                        }
                    }

                    LaunchedEffect(
                        settings.gateSerialPort,
                        settings.gateChannel,
                        settings.gateOpenHoldMs,
                        ioProfileState,
                    ) {
                        GateBarrierInstaller.apply(
                            GateBarrierInstaller.Settings(
                                serialPort = settings.gateSerialPort,
                                channel = settings.gateChannel,
                                openHoldMs = settings.gateOpenHoldMs,
                                // ⭐ Profil palang dari server (media/port/baud/
                                //   perintah/ekspektasi). Null ⇒ default vendor.
                                profile = ioProfileState?.barrier,
                            )
                        )
                    }

                    if (!settings.isConfigured) {
                        // ⭐ Opsi A — setup Gate hanya 3 field. SN diambil dari Android ID;
                        //   token/shared key/terminal/mid diterima dari endpoint pairing.
                        // ⭐ `context` wajib: pairing memakai HTTPS ke CA internal
                        //   yang dibundel di assets (tidak bisa relies on CA user).
                        // ⭐ CLAIM (P-A) — device cukup Kode Terminal + Kode Pairing.
                        val claimClient = remember {
                            DeviceClaimClient(context = applicationContext)
                        }
                        val deviceSn = remember {
                            android.provider.Settings.Secure.getString(
                                applicationContext.contentResolver,
                                android.provider.Settings.Secure.ANDROID_ID,
                            )?.takeIf { it.isNotBlank() && it != "9774d56d682e549c" }
                                ?.let { "ANDROID-$it" }
                                .orEmpty()
                        }
                        DeviceSetupScreen(
                            initial = settings,
                            deviceSn = deviceSn,
                            claimClient = claimClient,
                            onSave = { new -> config.save(new) },
                            // ⭐ FASE 5 — seksi gerbang (khusus APK Gate).
                            barrierSection = { port, ch, hold, onChange ->
                                Column {
                                    GateBarrierSetupSection(
                                        serialPort = port,
                                        channel = ch,
                                        openHoldMs = hold,
                                        onChange = onChange,
                                    )
                                    // ⭐⭐⭐ DIAGNOSTIK READER (28 Des 2026) —
                                    // perangkat Gate punya reader built-in ⇒
                                    // harus bisa melaporkan kemampuannya
                                    // sendiri (kita tidak memegang device asli).
                                    GateReaderDiagnosticsSection()
                                }
                            },
                        )
                    } else {
                        val factory = remember(settings) {
                            GateViewModelFactory(config, settings, applicationContext, nfcReader, { dto ->
                                val profile = dto?.let { IoProfile.from(it) }
                                ReaderProfileHolder.set(profile?.reader)
                                ioProfileState = profile
                            })
                        }
                        val vm: GateViewModel = viewModel(factory = factory)

                        // ⭐ Dialog diagnostik reader (28 Des 2026).
                        var showDiagnostics by remember { mutableStateOf(false) }

                        val state by vm.state.collectAsState()
                        val keyState by vm.keyState.collectAsState()
                        // ⭐⭐⭐ FASE 7 — gate yang dilayani device ini.
                        val kodeGate by vm.kodeGate.collectAsState()

                        // ⭐⭐⭐ Verifikasi kunci perangkat saat app dibuka —
                        // statusnya tampil di UI, dan gerbang tetap
                        // fail-closed kalau belum terverifikasi.
                        LaunchedEffect(Unit) { vm.refreshKeyReadiness() }

                        // ⭐⭐⭐ Sinkron HARGA GATE dari master server saat app
                        // dibuka. Tanpa ini, harga di cache = 0 forever ⇒
                        // gerbang menolak semua tap (fail-closed fee-0).
                        LaunchedEffect(Unit) { vm.refreshMasterFee() }

                        GateScreen(
                            state = state,
                            keyState = keyState,
                            // ⭐⭐⭐ FASE 7 — tampil gate yang dilayani.
                            kodeGate = kodeGate,
                            onQrDetected = { vm.onTicketScanned(it) },
                            onExitDetected = { vm.onExitDetected() },
                            onReset = { vm.reset() },
                            // ⭐⭐⭐ Jalur tap kartu: baca → potong saldo → palang.
                            onCardTapped = { vm.onCardTapped() },
                            // ⭐⭐⭐ Diagnostik reader — reachable juga setelah pairing.
                            onDiagnostics = { showDiagnostics = true },
                            // ⭐⭐⭐ Status palang untuk operator (28 Des 2026).
                            barrierStatusText = barrierStatusText,
                            // ⭐⭐⭐ Tes palang dari layar operator (28 Des 2026).
                            //    I/O blocking ⇒ harus di thread I/O, bukan main.
                            //    Jejak juga dikirim ke server (P3.4).
                            onTestBarrier = {
                                withContext(Dispatchers.IO) {
                                    vm.testBarrier()
                                }
                            },
                            // ⭐⭐⭐ BUKA PALANG MANUAL (P3.4) — tanpa potong
                            //    saldo, dengan konfirmasi di UI + jejak server.
                            onManualOpenBarrier = {
                                withContext(Dispatchers.IO) {
                                    vm.openBarrierManually()
                                }
                            },
                            // ⭐⭐⭐ KIRIM LAPORAN DIAGNOSA PERANGKAT KE SERVER
                            // (30 Des 2026). Satu-satunya cara melihat apa yang
                            // terjadi di port serial tanpa ADB/USB — Gate asli
                            // Decard P18Q punya port USB tertutup.
                            onSendDiagnostics = {
                                withContext(Dispatchers.IO) {
                                    vm.kirimDiagnosa()
                                }
                            },
                            // ⭐⭐⭐ Buka UI app Gate Interface vendor (system app
                            // ⇒ yang punya hak buka port palang).
                            onOpenVendorGateApp = {
                                GateVendorGateAppLauncher.launch(applicationContext)
                            },
                            // ⭐⭐⭐ ADB TCP (30 Des 2026) — Gate asli tidak bisa
                            // dipakai ADB lewat USB (port tertutup).
                            onCekAdbTcp = {
                                withContext(Dispatchers.IO) { vm.cekAdbTcp() }
                            },
                            onNyalakanAdbTcp = {
                                withContext(Dispatchers.IO) { vm.nyalakanAdbTcp() }
                            },
                            onOpenDeveloperOptions = {
                                GateAdbTcpController.openDeveloperOptions(applicationContext)
                            },
                        )

                        // ⭐⭐⭐ Dialog diagnostik reader (28 Des 2026).
                        if (showDiagnostics) {
                            GateReaderDiagnosticsDialog(onDismiss = { showDiagnostics = false })
                        }
                    }
                }
            }
        }
    }
}

/**
 * ⭐ Factory ViewModel — membangun repository dari konfigurasi device.
 */
private class GateViewModelFactory(
    private val config: DeviceConfig,
    private val settings: DeviceSettings,
    private val context: Context? = null,
    /**
     * ⭐⭐⭐ Kandidat transport ke-2 (NFC built-in) untuk rantai transport.
     * Null ⇒ hanya DECARD_USB (perilaku lama, sudah proven).
     */
    private val nfcReader: ProbeableCardReader? = null,
    /**
     * ⭐⭐⭐ PROFIL I/O dari server (reader & palang) — 28 Des 2026.
     *
     * Diteruskan ke ViewModel ⇒ profil tersimpan di app ⇒ transport palang
     * & mode reader dipasang ulang sesuai perangkat.
     */
    private val onIoProfile: (IoProfileDto?) -> Unit = {},
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val client = ApiClientFactory.okHttp(
            tokenProvider = { settings.deviceToken },
            debug = BuildConfig.DEBUG,
            context = context,
        )
        val retrofit = ApiClientFactory.retrofit(settings.baseUrl, client)
        val api = retrofit.create(GateApi::class.java)

        // ⭐⭐⭐ API KARTU GATE — server-authoritative (K-C).
        //
        // Gate TIDAK menulis kartu lagi: tap → baca UID → deduct di
        // server → palang. Endpoint `dolan/v1/card/*` (device.auth);
        // `kode_gate` ditentukan server dari mapping terminal.
        val prepaidApi = retrofit.create(PrepaidApi::class.java)

        val gateCardApi = PrepaidGateCardApi(prepaidApi)

        // ⭐⭐⭐ KOORDINATOR KARTU — jalur tap kartu di gerbang.
        //
        // Biaya gate diambil dari `gate/sync` (`product_price`), di-cache
        // lokal supaya **offline tetap bisa memotong saldo** — palang
        // tidak boleh menunggu server.
        // ⭐⭐⭐ SATU engine native dipakai bersama oleh coordinator kartu
        // dan verifier parity — supaya tidak ada dua handle reader native
        // yang berebut perangkat yang sama.
        val engine = runCatching {
            val ctx = requireNotNull(context) { "context aplikasi tidak tersedia" }
            // ⭐ WAJIB instance SHARED (28 Des 2026): dua engine native di
            //   satu proses = dua stack native yang berebut reader & state
            //   kartu ⇒ `20481 ERROR_MIFARE_AUTH` atau JNI abort.
            //   Loket, bridge, dan probe sudah memakai `shared`; Gate
            //   sebelumnya membuat instance sendiri ⇒ tidak konsisten.
            MddNativeEngine.shared(ctx)
        }.onFailure {
            Log.e("GateFactory", "Gagal membuat engine native: ${it.message}")
        }.getOrNull()

        // ⭐⭐⭐ KEY CEREMONY + VERIFIKASI PARITY.
        //
        // `KeyCeremonyClient` → `DeviceKeyCeremony` → `DeviceKeyInstaller`
        // → `DeviceKeyReadiness` (state yang dibaca UI & gerbang).
        //
        // Verifier parity = `MddNativeEngine.verifyRuntimeKeyParity()`:
        // membandingkan kunci yang dibaca native (`getKeyJNI()`) dengan
        // material yang dipegang server. Inilah **satu-satunya bukti** yang
        // sah untuk kunci canonical yang binary.
        val keyReadiness = engine?.let { eng ->
            val ceremony = DeviceKeyCeremony(KeyCeremonyClient(api))
            val installer = DeviceKeyInstaller(
                ceremony = ceremony,
                installer = { key -> eng.installRuntimeKey(key) },
                parityVerifier = { key -> eng.verifyRuntimeKeyParity(key) },
            )
            DeviceKeyReadiness(installer)
        }

        val coordinator = runCatching {
            val ctx = requireNotNull(context) { "context aplikasi tidak tersedia" }
            // PAYLOAD VENUE - disuplai LAZY.
            //
            // Pola sama dengan LOKET: file payload venue di storage privat app
            // (`vendor_dr_forged.hex` -> `vendor_dr.hex`), dengan forge
            // on-demand kalau `MDD_WK` venue tidak cocok dengan kartu.
            //
            // Gate butuh payload yang sama karena `mddTicketingDeductJNI`
            // juga butuh sesi kartu native.
            //
            // CATATAN: `CardService.deduct()` saat ini masih jalur DECARD -
            // sengaja tidak diubah di task ini. Provider ini menyalakan jalur
            // native top-up dan menyiapkan Gate untuk task berikutnya.
            //
            // Kalau payload tidak tersedia => fallback DECARD (aman).
            val cardService = CardServiceFactory.createWithMdd(
                ctx,
                engine = engine!!,
                nativePayloadProvider = VenuePayloadProvider.lazyProvider(ctx, engine),
                // ⭐⭐⭐ Rantai transport: kandidat ke-2 = NFC built-in (bila
                // perangkat mendukung). Tidak ada ⇒ hanya DECARD_USB (perilaku
                // lama yang sudah proven).
                nfcReader = nfcReader,
            )

            GateCardCoordinator(
                // ⭐ Reader HANYA untuk baca UID — TIDAK ada write ke kartu.
                uidReader = CardServiceUidReader(cardService),
                // ⭐ Server = sumber kebenaran saldo.
                gateApi = gateCardApi,
                openBarrier = { GateBarrierController.open(ctx) },
                // ⭐⭐⭐ FAIL-CLOSED: palang hanya boleh terbuka kalau kunci
                // perangkat terverifikasi (parity device = server).
                deviceReady = { keyReadiness?.isVerified == true },
                // ⭐⭐⭐ Identitas terminal — WAJIB pada request kartu.
                // Tanpa ini backend `device.auth` brute-force bcrypt semua
                // kredensial (±11 kandidat ⇒ ±17 detik) & bisa resolve ke
                // device lain (audit Gate asli Decard P18Q, 30 Des 2026).
                terminalCode = settings.tid,
                deviceSn = settings.sn,
                )
        }.onFailure {
            Log.e(
                "GateFactory",
                "Gagal merakit coordinator kartu: ${it.javaClass.simpleName}: ${it.message}",
            )
        }.getOrNull()

        return GateViewModel(
            repository = GateRepository(api),
            terminal = settings.tid,
            // ⭐⭐⭐ SN perangkat untuk laporan diagnosa (30 Des 2026).
            deviceSn = settings.sn,
            cardCoordinator = coordinator,
            keyReadiness = keyReadiness,
            deviceSettingsProvider = { settings },
            // ⭐⭐⭐ Simpan harga gate dari master ke cache lokal device,
            // supaya gerbang tetap punya harga yang benar walau offline.
            feeSaver = { price ->
                context?.applicationContext?.let { ctx -> GateFeeCache.save(ctx, price) }
            },
            // ⭐⭐⭐ FASE 7 — simpan harga PER GATE (tiap wahana punya harga
            //   sendiri; 1 terminal bisa melayani beberapa wahana).
            feePerGateSaver = { kodeGate, price ->
                context?.applicationContext?.let { ctx ->
                    GateFeeCache.save(GateFeeCache.PrefsStore(ctx), kodeGate, price)
                }
            },
            // ⭐⭐⭐ FASE 7 — catat gate yang dilayani device ini ⇒ fee saat
            //   potong memakai harga bucket yang benar.
            // ⭐⭐⭐ PROFIL I/O (reader & palang) dari server.
            //    Setter-nya datang dari pemanggil (scope Compose) ⇒ state
            //    profil & mode reader ikut diperbarui.
            ioProfileSetter = { dto ->
                val profile = dto?.let { IoProfile.from(it) }
                ReaderProfileHolder.set(profile?.reader)
                onIoProfile(dto)
            },
            activeGateSetter = { kodeGate ->
                GateFeeCache.setActiveGate(kodeGate)
            },
        ) as T
    }
}
