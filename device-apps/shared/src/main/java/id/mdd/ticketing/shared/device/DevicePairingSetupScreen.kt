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
    claimClient: DeviceClaimClient,
    onSave: suspend (DeviceSettings) -> Unit,
) {
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var terminalCode by remember { mutableStateOf("") }
    var pairingCode by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val normalizedBaseUrl = baseUrl.trim()
    val baseUrlValid = (normalizedBaseUrl.startsWith("http://") || normalizedBaseUrl.startsWith("https://")) &&
        normalizedBaseUrl.endsWith('/')
    val normalizedTerminal = terminalCode.trim()
    // ⭐ 6 digit (LAMA) atau 8 karakter (BARU) — device lapangan tidak boleh mati.
    val pairingCodeValid = pairingCode.matches(Regex("^(\\d{6}|[A-Za-z0-9]{8})$"))
    val formValid = baseUrlValid && normalizedTerminal.isNotBlank() && pairingCodeValid && deviceSn.isNotBlank()
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Provisioning Device", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(
            "Masukkan Base URL server, Kode Terminal, dan Kode Pairing dari admin. " +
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
            value = terminalCode,
            onValueChange = { value ->
                // ⭐ Kode terminal = huruf + angka (mis. GTE-01, LOKET1).
                terminalCode = value.uppercase().filter { it.isLetterOrDigit() || it == '-' }.take(20)
                error = null
            },
            label = { Text("Kode Terminal *") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            isError = terminalCode.isNotBlank() && terminalCode.trim().isEmpty(),
            supportingText = { Text("Kode terminal dari admin, contoh GTE-01") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
        )

        OutlinedTextField(
            value = pairingCode,
            onValueChange = { value ->
                // ☐ Alfanumerik, tanpa simbol & tanpa spasi (aman diketik/salin).
                pairingCode = value.uppercase().filter { it.isLetterOrDigit() }.take(8)
                error = null
            },
            label = { Text("Kode Pairing *") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            isError = pairingCode.isNotEmpty() && !pairingCodeValid,
            supportingText = { Text("8 karakter, berlaku 24 jam, hanya dapat dipakai sekali") },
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
                error = null
                busy = true
                scope.launch {
                    // ⭐ CLAIM (P-A): device tak perlu tahu kode_gate.
                    when (val outcome = claimClient.claim(
                        baseUrl = normalizedBaseUrl,
                        terminalCode = normalizedTerminal,
                        code = pairingCode,
                        sn = deviceSn,
                    )) {
                        is ClaimOutcome.Failure -> {
                            error = outcome.message
                            busy = false
                        }
                        is ClaimOutcome.Success -> {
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
