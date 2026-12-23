package id.mdd.ticketing.gate.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import id.mdd.ticketing.gate.domain.GateBarrierInstaller
import kotlinx.coroutines.launch

/**
 * ⭐⭐⭐ FASE 5 — seksi **Gerbang (palang)** di layar Setup.
 *
 * Isi:
 * · Port serial papan relay (default `/dev/ttyS2` — sama dengan kontrak
 *   device vendor).
 * · Channel relay (1..4).
 * · Durasi palang terbuka (ms).
 * · **Status palang** — terpasang atau tidak + alasannya.
 * · Tombol **Tes Palang** — buka 3 detik lalu tutup, untuk memastikan kabel &
 *   channel benar **tanpa** transaksi sungguhan.
 *
 * ⚠️ Tombol ini ada di layar **Setup** (bukan layar operator) dan selalu
 * minta konfirmasi ⇒ tidak bisa dipakai membuka gerbang tanpa pembayaran
 * dari layar utama.
 */
@Composable
fun GateBarrierSetupSection(
    serialPort: String,
    channel: Int,
    openHoldMs: Long,
    onChange: (serialPort: String, channel: Int, openHoldMs: Long) -> Unit,
) {
    var port by remember(serialPort) { mutableStateOf(serialPort) }
    var ch by remember(channel) { mutableStateOf(channel.toString()) }
    var hold by remember(openHoldMs) { mutableStateOf(openHoldMs.toString()) }
    var konfirmasi by remember { mutableStateOf(false) }
    var hasil by remember { mutableStateOf<String?>(null) }
    var tesSedangBerjalan by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val chInt = ch.toIntOrNull() ?: 1
    val holdLong = hold.toLongOrNull() ?: 5_000L
    val chValid = chInt in 1..4
    val holdValid = holdLong in 500L..60_000L

    Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text("Gerbang (palang)", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            "Diisi teknisi. Palang HANYA terbuka kalau server mengizinkan.",
            fontSize = 13.sp,
        )

        OutlinedTextField(
            value = port,
            onValueChange = { value ->
                port = value.trim()
                onChange(port, chInt, holdLong)
            },
            label = { Text("Port serial palang") },
            supportingText = { Text("Contoh: /dev/ttyS2") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = ch,
            onValueChange = { value ->
                ch = value.filter { it.isDigit() }.take(1)
                onChange(port, ch.toIntOrNull() ?: 1, holdLong)
            },
            label = { Text("Channel relay") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = !chValid,
            supportingText = { Text("1 sampai 4") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = hold,
            onValueChange = { value ->
                hold = value.filter { it.isDigit() }.take(7)
                onChange(port, chInt, hold.toLongOrNull() ?: 5_000L)
            },
            label = { Text("Durasi palang terbuka (ms)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = !holdValid,
            supportingText = { Text("500 sampai 60000 ms") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        // ⭐ Status palang.
        val status = GateBarrierInstaller.status()
        Text(
            if (status.transportInstalled) {
                "Palang siap — channel ${status.channel}, terbuka ${status.openHoldMs} ms"
            } else {
                "Palang BELUM aktif — ${status.lastError ?: "transport belum terpasang"}"
            },
            fontSize = 13.sp,
            color = if (status.transportInstalled) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.error
            },
        )

        Button(
            onClick = { konfirmasi = true },
            enabled = !tesSedangBerjalan,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) {
            Text(if (tesSedangBerjalan) "Menguji palang..." else "Tes Palang", fontSize = 15.sp)
        }

        if (konfirmasi) {
            AlertDialog(
                onDismissRequest = { konfirmasi = false },
                title = { Text("Tes Palang") },
                text = {
                    Text(
                        "Palang akan terbuka ${GateBarrierInstaller.TEST_OPEN_MS / 1000} detik lalu ditutup. " +
                            "Pastikan area gerbang kosong."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            konfirmasi = false
                            tesSedangBerjalan = true
                            scope.launch {
                                val r = GateBarrierInstaller.test()
                                hasil = if (r.ok) "Tes berhasil — ${r.message}" else "Tes GAGAL — ${r.message}"
                                tesSedangBerjalan = false
                            }
                        }
                    ) { Text("Buka") }
                },
                dismissButton = {
                    TextButton(onClick = { konfirmasi = false }) { Text("Batal") }
                },
            )
        }

        hasil?.let {
            Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
        }
    }
}
