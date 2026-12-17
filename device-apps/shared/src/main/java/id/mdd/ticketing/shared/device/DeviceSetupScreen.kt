package id.mdd.ticketing.shared.device

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * ⭐ Layar provisioning device (dipakai APK gate & APK loket).
 *
 * Diisi operator/technisi saat pasang gerbang. ⭐ `sharedKeyHex` = shared key
 * 24 byte (hex 48 char) dari server — dipakai untuk key ceremony, TIDAK
 * pernah dikirim ke server.
 */
@Composable
fun LegacyDeviceSetupScreen(
    initial: DeviceSettings,
    onSave: (DeviceSettings) -> Unit,
) {
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var mid by remember { mutableStateOf(initial.mid) }
    var tid by remember { mutableStateOf(initial.tid) }
    var deviceToken by remember { mutableStateOf(initial.deviceToken) }
    var sn by remember { mutableStateOf(initial.sn) }
    var sharedKeyHex by remember { mutableStateOf(initial.sharedKeyHex) }
    var deviceId by remember { mutableStateOf(initial.deviceId) }

    val baseUrlValid = baseUrl.isNotBlank() && baseUrl.trim().endsWith("/")
    val sharedKeyValid = sharedKeyHex.isBlank() || sharedKeyHex.length == 48

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Provisioning Gerbang", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(
            "Isi data gerbang. Base URL WAJIB diakhiri / (contoh: http://10.0.0.5:8080/)",
            fontSize = 13.sp,
        )

        OutlinedTextField(
            value = baseUrl, onValueChange = { baseUrl = it },
            label = { Text("Base URL server *") },
            isError = baseUrl.isNotBlank() && !baseUrlValid,
            supportingText = { if (baseUrl.isNotBlank() && !baseUrlValid) Text("Harus diakhiri /") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = mid, onValueChange = { mid = it },
            label = { Text("Merchant ID") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = tid, onValueChange = { tid = it },
            label = { Text("Kode Terminal *") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = deviceToken, onValueChange = { deviceToken = it },
            label = { Text("Device Token") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = sn, onValueChange = { sn = it },
            label = { Text("Nomor Seri (SN)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = sharedKeyHex, onValueChange = { sharedKeyHex = it.trim() },
            label = { Text("Shared Key (hex 48 karakter)") },
            isError = !sharedKeyValid,
            supportingText = {
                Text(if (sharedKeyValid) "24 byte untuk key ceremony — tidak pernah dikirim ke server"
                else "Harus 48 karakter hex (24 byte)")
            },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = deviceId, onValueChange = { deviceId = it },
            label = { Text("Device ID (untuk antrean offline)") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = {
                onSave(
                    DeviceSettings(
                        baseUrl = baseUrl.trim(),
                        mid = mid.trim(),
                        tid = tid.trim(),
                        deviceToken = deviceToken.trim(),
                        sn = sn.trim(),
                        sharedKeyHex = sharedKeyHex.trim(),
                        deviceId = deviceId.trim(),
                    )
                )
            },
            enabled = baseUrlValid && tid.isNotBlank() && sharedKeyValid,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Simpan & Mulai", fontSize = 17.sp)
        }
    }
}
