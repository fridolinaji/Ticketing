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
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * ⭐⭐⭐ Normalisasi input kode pairing — **huruf besar/kecil TIDAK diubah**.
 *
 * ⭐ REGRESI BUG LAPANGAN (24 Des 2026): versi lama memaksa `uppercase()`.
 * Server membandingkan kode dengan bcrypt yang *case-sensitive* ⇒ kode yang
 * DITAMPILKAN admin (bisa campur huruf) ditolak device dengan pesan
 * "sudah pernah dipakai" padahal kodenya baru.
 *
 * Server kini menerbitkan kode **huruf besar saja** (tanpa O/0, I/1) dan
 * pencocokan di server toleran huruf besar/kecil ⇒ aman di kedua sisi.
 *
 * Yang tetap dibuang: spasi & tanda baca (kode sering disalin dari chat).
 */
fun normalizePairingCodeInput(raw: String): String =
    raw.filter { it.isLetterOrDigit() }.take(8)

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
    /**
     * ⭐ Slot seksi **Gerbang** (Fase 5).
     *
     * Hanya APK **Gate** yang mengisinya; APK Loket tidak ⇒ layar setup
     * loket tetap bersih.
     *
     * Isi slot: field port serial / channel / durasi tahan, status palang,
     * dan tombol "Tes Palang".
     */
    barrierSection: (@Composable (
        serialPort: String,
        channel: Int,
        openHoldMs: Long,
        onChange: (serialPort: String, channel: Int, openHoldMs: Long) -> Unit,
    ) -> Unit)? = null,
) {
    // ⭐⭐⭐ Alamat server sudah terisi otomatis.
    // Operator (bukan orang IT) tak perlu mengetik URL ⇒ sumber salah ketik #1 hilang.
    var baseUrl by remember { mutableStateOf(initial.baseUrl.ifBlank { DEFAULT_SERVER_BASE_URL }) }
    var terminalCode by remember { mutableStateOf("") }
    var pairingCode by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // ⭐ FASE 5 — draft konfigurasi palang (disimpan bersama settings lain).
    var gateSerialPort by remember { mutableStateOf(initial.gateSerialPort) }
    var gateChannel by remember { mutableStateOf(initial.gateChannel) }
    var gateOpenHoldMs by remember { mutableStateOf(initial.gateOpenHoldMs) }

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
        Text("Setup Perangkat", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(
            "Isi 2 data ini saja, sisanya otomatis:\n" +
                "1. Kode Terminal  — dari admin\n" +
                "2. Kode Pairing  — dari admin (berlaku 24 jam, 1x pakai)",
            fontSize = 14.sp,
        )

        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it; error = null },
            label = { Text("Alamat Server") },
            isError = baseUrl.isNotBlank() && !baseUrlValid,
            supportingText = {
                if (baseUrl.isNotBlank() && !baseUrlValid) {
                    Text("Alamat server tidak valid. Minta admin, atau kembalikan ke alamat bawaan.")
                } else {
                    Text("Sudah terisi otomatis. Jangan diubah kecuali admin minta.")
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
            supportingText = { Text("Contoh: GTE-01. Minta ke admin atau lihat di layar Setup Device.") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
        )

        OutlinedTextField(
            value = pairingCode,
            onValueChange = { value ->
                // ☐ Alfanumerik, tanpa simbol & tanpa spasi (aman diketik/salin).
                // ⭐ Huruf besar/kecil TIDAK diubah (lihat normalizePairingCodeInput).
                pairingCode = normalizePairingCodeInput(value)
                error = null
            },
            label = { Text("Kode Pairing *") },
            // ⭐ WAJIB Text (bukan Password): keyboard Password di Android sering
            // tanpa tombol huruf => operator tak bisa mengetik kode 8 karakter.
            // ⭐ `capitalization = None` ⇒ keyboard tidak memaksa huruf besar,
            //   jadi huruf yang diketik operator tersimpan persis.
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Text,
                capitalization = KeyboardCapitalization.None,
            ),
            isError = pairingCode.isNotEmpty() && !pairingCodeValid,
            supportingText = {
                Text(
                    if (pairingCode.isNotEmpty() && !pairingCodeValid) {
                        "Kode pairing harus 6 angka atau 8 huruf/angka."
                    } else {
                        "8 huruf/angka, berlaku 24 jam, hanya bisa dipakai 1x. Minta ke admin."
                    }
                )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
        )

        // ⭐ FASE 5 — seksi gerbang (hanya APK Gate).
        barrierSection?.let { section ->
            section(gateSerialPort, gateChannel, gateOpenHoldMs) { port, ch, hold ->
                gateSerialPort = port
                gateChannel = ch
                gateOpenHoldMs = hold
            }
        }

        if (deviceSn.isBlank()) {
            Text("Identitas device tidak tersedia; pairing dibatalkan.", fontSize = 13.sp)
        }

        error?.let {
            Text(it, fontSize = 14.sp, color = MaterialTheme.colorScheme.error)
        }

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
                                onSave(
                                    outcome.credentials.toDeviceSettings(
                                        normalizedBaseUrl,
                                        // ⭐ FASE 5 — bawa draft konfigurasi palang.
                                        initial.copy(
                                            gateSerialPort = gateSerialPort.trim(),
                                            gateChannel = gateChannel,
                                            gateOpenHoldMs = gateOpenHoldMs,
                                        ),
                                    )
                                )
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
                Text("Hubungkan ke Server", fontSize = 17.sp)
            }
        }
    }
}
