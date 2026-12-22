package id.mdd.ticketing.loket

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import id.mdd.ticketing.loket.data.LoketRepository
import id.mdd.ticketing.loket.ui.LoketScreen
import id.mdd.ticketing.loket.ui.LoketViewModel
import id.mdd.ticketing.loket.domain.LoketCardCoordinator
import id.mdd.ticketing.shared.api.PrepaidApi
import id.mdd.ticketing.bridge.android.BridgeLauncher
import id.mdd.ticketing.bridge.card.CardServiceFactory
import id.mdd.ticketing.cardreadervendor.MddCardReader
import id.mdd.ticketing.cardreadervendor.MddNativeEngine
import id.mdd.ticketing.cardreadervendor.UsbReaderProvider
import id.mdd.ticketing.cardreadervendor.VenuePayloadProvider
import id.mdd.ticketing.shared.device.DeviceConfig
import id.mdd.ticketing.shared.device.DeviceSettings
import id.mdd.ticketing.shared.device.DeviceClaimClient
import id.mdd.ticketing.shared.device.DeviceSetupScreen
import id.mdd.ticketing.loket.ui.OperatorNameScreen
import id.mdd.ticketing.shared.network.ApiClientFactory
import id.mdd.ticketing.shared.gate.DeviceKeyCeremony
import id.mdd.ticketing.shared.gate.DeviceKeyInstaller
import id.mdd.ticketing.shared.gate.DeviceKeyReadiness
import id.mdd.ticketing.shared.gate.GateApi
import id.mdd.ticketing.shared.gate.KeyCeremonyClient
import kotlinx.coroutines.launch

/**
 * ⭐ Loket
 *
 * ⭐ APK Loket — kasir top up / potong / refund kartu.
 *
 * Flow: baca kartu -> pilih nominal -> inquiry (approval code) -> CONFIRM.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ⭐ P0-1 — nyalakan bridge lokal (HTTP 127.0.0.1:8xxx) supaya PWA
        //   bisa buka gerbang & cetak struk di perangkat ini.
        BridgeLauncher.start(applicationContext, BridgeLauncher.MODE_LOKET)

        // ⭐⭐ F8.2b — claim reader DECARD (USB Host) sendiri.
        //
        // ⚠️ Kenapa di app kita, bukan mengandalkan vendor app
        //   `com.mdd.dolan_tablet`? Karena vendor app butuh **login** dulu
        //   sebelum bisa scan reader (`usb count = 0` di halaman login).
        //   Di device produksi kita TIDAK boleh bergantung pada vendor app.
        //
        // ⚠️ Permission USB di Android = dialog sekali per device. Kalau
        //   user menolak, `requestPermission` dipanggil ulang setiap app
        //   start supaya operator bisa menyetusnya di kemudian hari.
        UsbReaderProvider.install(applicationContext)
        UsbReaderProvider.requestPermission(applicationContext)

        // ⭐⭐⭐ DIAGNOSOSTIK TIDAK LAGI DIJALANKAN OTOMATIS SAAT APP START.
        //
        // ⚠️⚠️ **BUKTI FORCE-CLOSE (D2 Mini, 1 Des 2026):**
        // `MainActivity.onCreate` pernah menjalankan `CardProbe.run()` di thread
        // background. `CardProbe` memanggil `nativeLib.findCardJNI` ⇒
        // `jmethodID was NULL` ⇒ **SIGABRT** ⇒ SELURUH PROSES APP MATI
        // setiap kali APK dibuka.
        //
        // Selain crash, probe otomatis juga **merebut reader** (`dc_open`)
        // dari alur produksi top-up/deduct.
        //
        // ⭐ Probe kini **on-demand** saja:
        // ```
        // adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.PROBE
        // adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.MDD_PROBE
        // ```
        // Jalur produksi (baca kartu) memakai engine MDD — bukan probe.

        // ⭐⭐ Field work Task T3 — probe NFC built-in.
        //
        // `enableReaderMode` **wajib** punya activity foreground, jadi
        // activity ini didaftarkan ke `NfcProbe` supaya probe on-demand
        // (broadcast ADB) bisa jalan saat app loket terbuka.
        id.mdd.ticketing.cardreadernfc.NfcProbe.attach(this)

        val config = DeviceConfig(applicationContext)

        setContent {
            MaterialTheme {
                Surface {
                    val settings by config.settings.collectAsState(initial = DeviceSettings())

                    if (!settings.isConfigured) {
                        val scope = rememberCoroutineScope()

                        // ⭐ CLAIM (P-A) — sama seperti Gate: operator cukup
                        //   Base URL + Kode Terminal + Kode Pairing.
                        val claimClient = remember {
                            DeviceClaimClient(context = applicationContext)
                        }
                        val deviceSn = remember {
                            android.provider.Settings.Secure.getString(
                                applicationContext.contentResolver,
                                android.provider.Settings.Secure.ANDROID_ID,
                            )?.takeIf { it.isNotBlank() && it != "9774d56d682e549c" }
                                ?.uppercase()
                                ?.let { "ANDROID-$it" }
                                .orEmpty()
                        }

                        DeviceSetupScreen(
                            initial = settings,
                            deviceSn = deviceSn,
                            claimClient = claimClient,
                            onSave = { new -> config.save(new) },
                        )
                    } else if (settings.operatorName.isBlank()) {
                        // ⭐⭐⭐ FAIL-CLOSED — nama operator wajib diisi dulu.
                        //
                        // Tanpa ini, `username` kosong ⇒ middleware
                        // `vendor.device` menolak dengan HTTP 401 ⇒ kasir
                        // bingung kenapa top-up ditolak. Lebih baik bertanya
                        // SEKALI di awal, dengan pesan jelas.
                        val operatorScope = rememberCoroutineScope()
                        OperatorNameScreen(
                            onSubmit = { name ->
                                operatorScope.launch {
                                    config.save(settings.copy(operatorName = name.trim()))
                                }
                            },
                        )
                    } else {
                        val factory = remember(settings) {
                            LoketViewModelFactory(settings, applicationContext)
                        }
                        val vm: LoketViewModel = viewModel(factory = factory)
                        val state by vm.state.collectAsState()
                        val keyState by vm.keyState.collectAsState()

                        // ⭐⭐⭐ Verifikasi kunci perangkat saat app dibuka.
                        LaunchedEffect(Unit) { vm.refreshKeyReadiness() }

                        // ⭐⭐⭐ Nomor kartu HARUS observable (StateFlow).
                        // Kalau `vm.cardNumber` cuma `var` biasa, Compose
                        // tidak observing-nya ⇒ `OutlinedTextField` tidak
                        // menampilkan teks yang diketik (terbukti di tablet:
                        // field hanya berisi karakter terakhir).
                        val cardNumber by vm.cardNumber.collectAsState()

                        // ⭐⭐⭐ Nominal come dari StateFlow terpisah — supaya
                        // grid nominal tetap tampil setelah kartu tervalidasi
                        // (state → CardReady).
                        val amounts by vm.amounts.collectAsState()

                        // ⭐⭐⭐ Status reader DECARD (dari poller).
                        val readerReady by vm.readerReady.collectAsState()

                        // ⭐⭐⭐ True saat registrasi kartu berjalan.
                        val registering by vm.registeringCard.collectAsState()

                        LoketScreen(
                            state = state,
                            cardNumber = cardNumber,
                            amounts = amounts,
                            keyState = keyState,
                            readerReady = readerReady,
                            onCardChanged = { vm.onCardTyped(it) },
                            onModeChanged = { },
                            onRegisterCard = { vm.registerCard() },
                            registering = registering,
                            onTopup = { amount -> vm.startTopup(amount, reffNo = "") },
                            onConfirm = { vm.confirmTopup() },
                            onDeduct = { amount -> vm.deduct(amount, reffNo = "") },
                            onRefund = { amount -> vm.refund(amount, reffNo = "") },
                            onReset = { vm.reset() },
                        )
                    }
                }
            }
        }
    }

    /**
     * ⭐⭐ Field work Task T3 — daftarkan activity saat benar-benar di depan.
     *
     * ⚠️ `attach` harus di `onResume`, bukan hanya `onCreate`: kalau activity
     * sudah `onDestroy`, referensinya sudah tidak valid dan `enableReaderMode`
     * akan ditolak (atau jadi NPE).
     */
    override fun onResume() {
        super.onResume()
        id.mdd.ticketing.cardreadernfc.NfcProbe.attach(this)
    }

    override fun onPause() {
        id.mdd.ticketing.cardreadernfc.NfcProbe.detach()
        super.onPause()
    }

}

/**
 * ⭐ Factory ViewModel loket.
 */
private class LoketViewModelFactory(
    private val settings: DeviceSettings,
    private val context: Context? = null,
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val client = ApiClientFactory.okHttp(
            tokenProvider = { settings.deviceToken },
            debug = BuildConfig.DEBUG,
            context = context,
        )
        val retrofit = ApiClientFactory.retrofit(settings.baseUrl, client)
        val api = retrofit.create(PrepaidApi::class.java)

        // ⭐⭐⭐ KOORDINATOR KARTU — rakit dari komposisi produksi
        // (MDD engine → reader DECARD → session → CardService).
        //
        // ⚠️ Kalau perakitan gagal (mis. reader belum terpasang), top-up
        //   **tidak** diam-diam jatuh ke server-only: `coordinator = null`
        //   → `confirmTopup` menulis ke kartu dulu; kalau coordinator
        //   null, penulisan dilewati... ⚠️ itu berarti bug. Karena itu
        //   di sini kita **menolak keras**: tanpa coordinator, top-up
        //   tidak boleh diklaim berhasil.
        // ⭐⭐⭐ SATU engine native dipakai bersama oleh coordinator kartu
        // dan verifier parity — supaya tidak ada dua handle reader native
        // yang berebut perangkat yang sama.
        val engine = runCatching {
            val ctx = requireNotNull(context) { "context aplikasi tidak tersedia" }
            // ⭐ Engine native SHARED per proses (satu stack native, satu handle reader).
            MddNativeEngine.shared(ctx)
        }.onFailure {
            Log.e("LoketFactory", "Gagal membuat engine native: ${it.message}")
        }.getOrNull()

        // ⭐⭐⭐ KEY CEREMONY + VERIFIKASI PARITY.
        //
        // ⭐ Endpoint key ceremony yang dipakai: `dolan/v1/key-ceremony`
        // (flat) — BUKAN `api/v1/key-ceremony` (prepaid) yang payload-nya
        // bersarang `keyCeremonyData` dan tidak cocok dengan DTO
        // `KeyCeremonyData`. Middleware `device.auth` resolves kredensial
        // per token/SN (bukan per role), jadi loket boleh memakainya ✅.
        val keyReadiness = engine?.let { eng ->
            val gateApi = retrofit.create(GateApi::class.java)
            val ceremony = DeviceKeyCeremony(KeyCeremonyClient(gateApi))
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
            // `nativePayloadProvider` TIDAK dipanggil saat activity dibuat,
            // hanya saat `CardService.topUp()` benar-benar jalan. Jadi tidak
            // ada stack native yang dibuka saat app start.
            //
            // Isinya: file payload venue di storage privat app
            // (`vendor_dr_forged.hex` -> `vendor_dr.hex`), dengan forge
            // on-demand kalau `MDD_WK` venue tidak cocok dengan kartu.
            //
            // Kalau payload tidak tersedia => CardService otomatis fallback
            // ke jalur DECARD (perilaku aman, app tidak crash).
            val cardService = CardServiceFactory.createWithMdd(
                ctx,
                engine = engine!!,
                nativePayloadProvider = VenuePayloadProvider.lazyProvider(ctx, engine),
            )
            LoketCardCoordinator(
                cardService = cardService,
                // ⭐⭐⭐ FAIL-CLOSED: tanpa parity device↔server yang
                // terbukti, loket tidak boleh mendaftarkan UID kartu.
                //
                // ⭐⭐⭐ TIDAK ADA `activator` lagi — kartu **tidak pernah
                // ditulis** (arsitektur kartu token UID, K-C).
                deviceReady = { keyReadiness?.isVerified == true },
            )
        }.onFailure {
            Log.e(
                "LoketFactory",
                "Gagal merakit coordinator kartu: ${it.javaClass.simpleName}: ${it.message}",
            )
        }.getOrNull()

        val viewModel = LoketViewModel(
            // ⭐ `gateApi` dipakai repository untuk ambil `kode_gate` milik
            // terminal ini dari server (`dolan/v1/gate/sync`) — BUKAN hardcode.
            // Tanpa ini, top-up hanya bisa auto-resolve kalau terminal punya
            // tepat 1 gate mapping; >1 ⇒ server menolak code 1025.
            repository = LoketRepository(api, gateApi = retrofit.create(GateApi::class.java)),
            mid = settings.mid,
            tid = settings.tid,
            // ⭐⭐⭐ WAJIB — jejak audit (design doc 22 Des 2026, D5).
            //   TIDAK ada default lagi: nama operator diambil dari layar
            //   "Nama Operator" (disimpan di DeviceSettings.operatorName).
            //   Kosong ⇒ ViewModel menolak top-up/deduct (fail-closed).
            username = settings.operatorName,
            coordinator = coordinator,
            keyReadiness = keyReadiness,
            deviceSettingsProvider = { settings },
        ) as LoketViewModel

        // ⭐⭐⭐ POLLING READER — menghidupkan jalur "tap kartu".
        //
        // ⭐ Fail-closed: tanpa parity kunci perangkat yang terverifikasi,
        //   kartu TIDAK boleh disentuh. Lihat Desain-Loop-Pembaca-Kartu-Reader.md.
        if (engine != null) {
            viewModel.startCardPolling(
                reader = MddCardReader(engine),
                isReady = { keyReadiness?.isVerified == true },
            )
        }

        return viewModel as T
    }
}
