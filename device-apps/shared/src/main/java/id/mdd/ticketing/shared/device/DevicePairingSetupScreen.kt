package id.mdd.ticketing.shared.device

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Setup Gate versi Opsi A: tiga input operator, semua credential teknis
 * diterima otomatis dari server setelah pairing berhasil.
 *
 * Layar setup manual lama tetap tersedia sebagai `LegacyDeviceSetupScreen`
 * untuk APK Loket yang tidak menggunakan endpoint pairing gerbang.
 */
@Composable
fun DeviceSetupScreen(
    initial: DeviceSettings,
    deviceSn: String,
    pairingClient: DevicePairingClient,
    onSave: suspend (DeviceSettings) -> Unit,
) {
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var kodeGateText by remember { mutableStateOf("") }
    var pairingCode by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val normalizedBaseUrl = baseUrl.trim()
    val baseUrlValid = (normalizedBaseUrl.startsWith("http://") || normalizedBaseUrl.startsWith("https://")) &&
        normalizedBaseUrl.endsWith('/')
    val kodeGate = kodeGateText.toIntOrNull()
    val pairingCodeValid = pairingCode.matches(Regex("^\\d{6}$"))
    val formValid = baseUrlValid && kodeGate != null && kodeGate > 0 && pairingCodeValid && deviceSn.isNotBlank()
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Provisioning Gerbang", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(
            "Masukkan Base URL server, Kode Gate, dan Kode Pairing dari admin. " +
                "Token, terminal, dan shared key akan diisi otomatis.",
            fontSize = 13.sp,
        )

        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it; error = null },
            label = { Text("Base URL server *") },
            placeholder = { Text("https://server/ atau http://IP:PORT/") },
            isError = baseUrl.isNotBlank() && !baseUrlValid,
            supportingText = {
                if (baseUrl.isNotBlank() && !baseUrlValid) {
                    Text("Gunakan http:// atau https:// dan akhiri dengan /")
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
        )

        OutlinedTextField(
            value = kodeGateText,
            onValueChange = { value ->
                kodeGateText = value.filter(Char::isDigit).take(6)
                error = null
            },
            label = { Text("Kode Gate *") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = kodeGateText.isNotBlank() && (kodeGate == null || kodeGate < 1),
            supportingText = { Text("Kode wahana yang dipetakan ke gerbang ini") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
        )

        OutlinedTextField(
            value = pairingCode,
            onValueChange = { value ->
                pairingCode = value.filter(Char::isDigit).take(6)
                error = null
            },
            label = { Text("Kode Pairing *") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            isError = pairingCode.isNotEmpty() && !pairingCodeValid,
            supportingText = { Text("6 digit, berlaku 15 menit, hanya dapat dipakai sekali") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
        )

        if (deviceSn.isBlank()) {
            Text("Identitas device tidak tersedia; pairing dibatalkan.", fontSize = 13.sp)
        }

        error?.let { Text(it, fontSize = 14.sp) }

        Button(
            onClick = {
                val gate = kodeGate ?: return@Button
                error = null
                busy = true
                scope.launch {
                    when (val outcome = pairingClient.pair(
                        baseUrl = normalizedBaseUrl,
                        kodeGate = gate,
                        code = pairingCode,
                        sn = deviceSn,
                    )) {
                        is PairingOutcome.Failure -> {
                            error = outcome.message
                            busy = false
                        }
                        is PairingOutcome.Success -> {
                            try {
                                onSave(outcome.credentials.toDeviceSettings(normalizedBaseUrl, initial))
                            } catch (e: Exception) {
                                error = "Pairing berhasil di server, tetapi konfigurasi lokal gagal disimpan. " +
                                    "Minta kode pairing baru ke admin."
                                busy = false
                            }
                        }
                    }
                }
            },
            enabled = formValid && !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (busy) {
                CircularProgressIndicator()
            } else {
                Text("Pairing & Mulai", fontSize = 17.sp)
            }
        }
    }
}
