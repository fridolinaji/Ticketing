package id.mdd.ticketing.loket

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import id.mdd.ticketing.shared.api.PrepaidApi
import id.mdd.ticketing.bridge.android.BridgeLauncher
import id.mdd.ticketing.cardreadervendor.UsbReaderProvider
import id.mdd.ticketing.shared.device.DeviceConfig
import id.mdd.ticketing.shared.device.DeviceSettings
import id.mdd.ticketing.shared.device.DeviceSetupScreen
import id.mdd.ticketing.shared.network.ApiClientFactory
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

        // ⭐⭐ F8.2b E2E — probe reader DECARD via `.so` vendor.
        //
        // ⚠️ **DEV ONLY** — guarded `BuildConfig.DEBUG`.
        //    Build `release` TIDAK menjalankan probe ini, sehingga
        //    APK produksi tidak memuat log kredensial/kartu.
        //    (Reguler: `adb shell am broadcast -a ...PROBE` untuk trigger manual.)
        if (BuildConfig.DEBUG) {
            Thread {
                Thread.sleep(3000)
                id.mdd.ticketing.cardreadervendor.CardProbe.run(applicationContext)
            }.start()
        }

        // ⭐⭐⭐ Field work Task T3 — probe NFC built-in.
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
                        DeviceSetupScreen(
                            initial = settings,
                            onSave = { new -> scope.launch { config.save(new) } },
                        )
                    } else {
                        val factory = remember(settings) { LoketViewModelFactory(settings) }
                        val vm: LoketViewModel = viewModel(factory = factory)

                        val state by vm.state.collectAsState()

                        LoketScreen(
                            state = state,
                            cardNumber = vm.cardNumber,
                            onCardChanged = { vm.onCardRead(it) },
                            onModeChanged = { },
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
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val client = ApiClientFactory.okHttp(
            tokenProvider = { settings.deviceToken },
            debug = BuildConfig.DEBUG,
        )
        val retrofit = ApiClientFactory.retrofit(settings.baseUrl, client)
        val api = retrofit.create(PrepaidApi::class.java)

        return LoketViewModel(
            repository = LoketRepository(api),
            mid = settings.mid,
            tid = settings.tid,
        ) as T
    }
}
