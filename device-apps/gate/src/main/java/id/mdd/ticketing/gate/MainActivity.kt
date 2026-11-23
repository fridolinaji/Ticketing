package id.mdd.ticketing.gate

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
import id.mdd.ticketing.gate.data.GateRepository
import id.mdd.ticketing.gate.ui.GateScreen
import id.mdd.ticketing.gate.ui.GateViewModel
import id.mdd.ticketing.bridge.android.BridgeLauncher
import id.mdd.ticketing.shared.device.DeviceConfig
import id.mdd.ticketing.shared.device.DeviceSetupScreen
import id.mdd.ticketing.shared.device.DeviceSettings
import id.mdd.ticketing.shared.gate.GateApi
import id.mdd.ticketing.shared.network.ApiClientFactory
import kotlinx.coroutines.launch

/**
 * ⭐ Gate
 *
 * ⭐ APK Gate — validasi tiket QR & kartu di gerbang wahana.
 *
 * Flow: scan QR → inquiry → redeem → buka barrier → sensor → exit.
 * State machine ada di `GateFlow` (murni, teruji tanpa perangkat).
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ⭐ P0-1 — nyalakan bridge lokal (HTTP 127.0.0.1:8xxx) supaya PWA
        //   bisa buka gerbang & cetak struk di perangkat ini.
        BridgeLauncher.start(applicationContext, BridgeLauncher.MODE_GATE)

        val config = DeviceConfig(applicationContext)

        setContent {
            MaterialTheme {
                Surface {
                    val settings by config.settings.collectAsState(initial = DeviceSettings())

                    if (!settings.isConfigured) {
                        // ⭐ Layar setup — device baru belum punya konfigurasi.
                        val scope = rememberCoroutineScope()
                        DeviceSetupScreen(
                            initial = settings,
                            onSave = { new -> scope.launch { config.save(new) } },
                        )
                    } else {
                        val factory = remember(settings) {
                            GateViewModelFactory(config, settings)
                        }
                        val vm: GateViewModel = viewModel(factory = factory)

                        val state by vm.state.collectAsState()

                        GateScreen(
                            state = state,
                            onQrDetected = { vm.onTicketScanned(it) },
                            onExitDetected = { vm.onExitDetected() },
                            onReset = { vm.reset() },
                        )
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
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val client = ApiClientFactory.okHttp(
            tokenProvider = { settings.deviceToken },
            debug = BuildConfig.DEBUG,
        )
        val retrofit = ApiClientFactory.retrofit(settings.baseUrl, client)
        val api = retrofit.create(GateApi::class.java)

        return GateViewModel(
            repository = GateRepository(api),
            terminal = settings.tid,
        ) as T
    }
}
