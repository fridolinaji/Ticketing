package id.mdd.ticketing.licenseissuer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.security.SecureRandom
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/**
 * Tema sederhana - aplikasi ini alat internal, bukan produk klien.
 */
@Composable
fun LicenseIssuerTheme(content: @Composable () -> Unit) {
    MaterialTheme(content = content)
}

/**
 * Layar utama: 2 tahap.
 *
 *  1. PASANG KUNCI  - pilih berkas .pem + passphrase. Private key disimpan
 *     terenkripsi (AES-256-GCM) di storage privat app.
 *  2. TERBITKAN     - pilih durasi, tap tombol, kode langsung tampil.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicenseIssuerScreen() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val keyStore = remember { IssuerKeyStore(context.filesDir) }

    var terpasang by remember { mutableStateOf(keyStore.isInstalled()) }
    var keyId by remember { mutableStateOf(keyStore.installedKeyId()) }
    var namaBerkas by rememberSaveable { mutableStateOf("") }
    var isiPem by rememberSaveable { mutableStateOf("") }

    // ⭐ Passphrase TIDAK pakai rememberSaveable - kalau saved state, dia
    //   ikut ter-serialize ke bundle Activity (terbaca di disk).
    var passphrase by remember { mutableStateOf("") }

    var merchantId by rememberSaveable { mutableStateOf("1") }
    var jumlah by rememberSaveable { mutableStateOf("1") }
    var unit by rememberSaveable { mutableStateOf(DurationUnit.MONTH) }
    var periode by rememberSaveable { mutableStateOf("") }
    var deviceId by rememberSaveable { mutableStateOf("") }

    var kode by rememberSaveable { mutableStateOf("") }
    var pesanGagal by rememberSaveable { mutableStateOf("") }
    var pesanSukses by rememberSaveable { mutableStateOf("") }
    var unitMenuAktif by remember { mutableStateOf(false) }

    val hariIni = remember { LocalDate.now(DurationSpec.WIB) }
    val tampilTanggal = remember(hariIni) {
        hariIni.format(DateTimeFormatter.ofPattern("d MMMM yyyy"))
    }

    val pilihBerkas = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val isi = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (isi.isNullOrBlank()) {
                pesanGagal = "Berkas kosong atau tidak bisa dibaca."
            } else {
                isiPem = isi
                namaBerkas = uri.lastPathSegment?.substringAfterLast('/') ?: "berkas kunci"
                pesanGagal = ""
            }
        } catch (e: Exception) {
            pesanGagal = "Berkas tidak bisa dibaca."
        }
    }

    val simpanBerkas = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null || kode.isBlank()) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(kode) }
            pesanSukses = "Kode tersimpan di berkas."
        } catch (e: Exception) {
            pesanGagal = "Kode tidak bisa disimpan."
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Penerbit Lisensi",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "Alat ini membuat kode aktivasi lisensi. Dipakai hanya oleh penerbit.",
            style = MaterialTheme.typography.bodySmall,
        )

        if (!terpasang) {
            // ═══════ TAHAP 1: PASANG KUNCI ═══════
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Kunci penerbit belum terpasang", fontWeight = FontWeight.Bold)
                    Text(
                        "Pilih berkas private key (.pem) lalu masukkan passphrase. " +
                            "Kunci akan disimpan terenkripsi di perangkat ini.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = { pilihBerkas.launch(arrayOf("*/*")) }) {
                        Text(if (namaBerkas.isBlank()) "Pilih berkas kunci (.pem)" else "Berkas: $namaBerkas")
                    }
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text("Passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            pesanGagal = ""
                            pesanSukses = ""
                            try {
                                keyStore.install(isiPem, passphrase.toCharArray(), KEY_ID_TERPASANG)
                                terpasang = true
                                keyId = keyStore.installedKeyId()
                                isiPem = ""
                                pesanSukses = "Kunci terpasang."
                            } catch (e: InvalidKeyFileException) {
                                pesanGagal = e.message ?: "Berkas kunci tidak valid."
                            } catch (e: InvalidPassphraseException) {
                                pesanGagal = e.message ?: "Passphrase tidak valid."
                            } catch (e: Exception) {
                                pesanGagal = "Kunci tidak bisa dipasang."
                            }
                        },
                        enabled = isiPem.isNotBlank() && passphrase.length >= IssuerKeyStore.MIN_PASSPHRASE,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Pasang Kunci")
                    }
                    if (passphrase.isNotEmpty() && passphrase.length < IssuerKeyStore.MIN_PASSPHRASE) {
                        Text(
                            "Passphrase minimal ${IssuerKeyStore.MIN_PASSPHRASE} karakter.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        } else {
            // ═══════ TAHAP 2: TERBITKAN ═══════
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Kunci: ${keyId ?: "-"} (terpasang)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        TextButton(onClick = {
                            keyStore.remove()
                            terpasang = false
                            keyId = null
                            kode = ""
                            passphrase = ""
                            pesanSukses = ""
                            pesanGagal = ""
                        }) { Text("Hapus Kunci") }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = merchantId,
                        onValueChange = { merchantId = it.filter { c -> c.isDigit() }.take(6) },
                        label = { Text("Merchant") },
                        supportingText = { Text("Tenant saat ini: 1 = Taman Wahana Ecopark") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = jumlah,
                            onValueChange = { jumlah = it.filter { c -> c.isDigit() }.take(5) },
                            label = { Text("Jumlah") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        ExposedDropdownMenuBox(
                            expanded = unitMenuAktif,
                            onExpandedChange = { unitMenuAktif = it },
                            modifier = Modifier.weight(1f),
                        ) {
                            OutlinedTextField(
                                value = unit.label,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Satuan") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = unitMenuAktif) },
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth(),
                            )
                            ExposedDropdownMenu(
                                expanded = unitMenuAktif,
                                onDismissRequest = { unitMenuAktif = false },
                            ) {
                                DurationUnit.entries.forEach { pilihan ->
                                    DropdownMenuItem(
                                        text = { Text(pilihan.label) },
                                        onClick = {
                                            unit = pilihan
                                            unitMenuAktif = false
                                        },
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = periode,
                        onValueChange = { periode = it.take(20) },
                        label = { Text("Periode") },
                        supportingText = { Text("Maksimal 20 karakter. Contoh: 2026-12") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = deviceId,
                        onValueChange = { deviceId = it.take(64) },
                        label = { Text("Device (opsional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Text("Mulai: $tampilTanggal (WIB)", style = MaterialTheme.typography.bodySmall)

                    val spec = remember(jumlah, unit) { specDurasi(jumlah, unit) }
                    if (spec != null) {
                        Text(
                            "Berlaku: ${spec.startsAt(hariIni)}  sampai  ${spec.notAfter(hariIni)}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    } else {
                        Text(
                            "Masukkan jumlah antara 1 dan ${DurationSpec.MAX}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    Text(
                        "Kode dengan periode yang sama akan MENGGANTI lisensi periode tersebut di server klien.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )

                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text("Passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Button(
                        onClick = {
                            pesanGagal = ""
                            pesanSukses = ""
                            val specNow = spec
                            if (specNow == null) {
                                pesanGagal = "Masukkan jumlah antara 1 dan ${DurationSpec.MAX}."
                                return@Button
                            }
                            val merchant = merchantId.toIntOrNull()
                            if (merchant == null || merchant <= 0) {
                                pesanGagal = "Merchant harus berupa angka lebih dari 0."
                                return@Button
                            }
                            val periodeNow = periode.ifBlank { specNow.period(hariIni) }
                            if (periodeNow.length > 20) {
                                pesanGagal = "Periode maksimal 20 karakter."
                                return@Button
                            }
                            try {
                                val pem = keyStore.loadPem(passphrase.toCharArray())
                                val payload = LicensePayload(
                                    merchantId = merchant,
                                    period = periodeNow,
                                    startsAt = specNow.startsAt(hariIni),
                                    notAfter = specNow.notAfter(hariIni),
                                    issuedAt = nowIso(),
                                    codeId = kodeIdAcak(),
                                    keyId = keyStore.installedKeyId() ?: KEY_ID_TERPASANG,
                                )
                                kode = LicenseTokenBuilder(pem).build(payload)
                                pesanSukses = "Kode berhasil diterbitkan."
                            } catch (e: InvalidPassphraseException) {
                                pesanGagal = "Passphrase salah atau berkas kunci rusak."
                            } catch (e: Exception) {
                                pesanGagal = "Kode tidak bisa diterbitkan."
                            }
                        },
                        enabled = spec != null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Terbitkan Kode")
                    }
                }
            }

            if (kode.isNotBlank()) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Kode terbit", fontWeight = FontWeight.Bold)
                        Text(
                            kode,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { clipboard.setText(AnnotatedString(kode)) }) {
                                Text("Salin")
                            }
                            OutlinedButton(onClick = { simpanBerkas.launch("kode-lisensi.txt") }) {
                                Text("Simpan ke File")
                            }
                        }
                    }
                }
            }
        }

        if (pesanGagal.isNotBlank()) {
            Text(pesanGagal, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        if (pesanSukses.isNotBlank()) {
            Text(pesanSukses, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
        }

        Spacer(modifier = Modifier.height(16.dp))
        Text("Alat publisher - jangan dibagikan ke klien.", style = MaterialTheme.typography.bodySmall)
    }
}

// ══════════ helper ══════════

private const val KEY_ID_TERPASANG = "k202601"

private fun specDurasi(jumlah: String, unit: DurationUnit): DurationSpec? {
    val n = jumlah.toIntOrNull() ?: return null
    if (n < DurationSpec.MIN || n > DurationSpec.MAX) return null
    return try {
        DurationSpec(n, unit)
    } catch (e: IllegalArgumentException) {
        null
    }
}

private fun nowIso(): String =
    OffsetDateTime.now(DurationSpec.WIB).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX"))

/** code_id 12 karakter huruf kecil + angka, seperti `Str::random(12)` di PHP. */
private fun kodeIdAcak(): String {
    val huruf = "abcdefghijklmnopqrstuvwxyz0123456789"
    val acak = SecureRandom()
    return (1..12).map { huruf[acak.nextInt(huruf.length)] }.joinToString("")
}
