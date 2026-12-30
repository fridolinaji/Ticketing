package id.mdd.ticketing.gate.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.mdd.ticketing.cardreadervendor.AndroidDeviceCapabilitiesProbe
import java.io.File

/**
 * ⭐⭐⭐ DIAGNOSTIK PEMBACA KARTU — untuk perangkat Gate.
 *
 * 28 Des 2026 — alasan:
 * APK Gate hanya bisa baca kartu lewat reader DECARD USB `257B:A001`
 * (proven di tablet Loket). Perangkat Gate yang sesungguhnya diklaim punya
 * **reader built-in** ⇒ belum tentu cocok ⇒ Gate bisa selalu "Kartu tidak
 * ditemukan" di sana.
 *
 * ⇒ Karena kita **tidak memegang** perangkat Gate asli, perangkatnya harus
 * bisa **melapor kemampuannya sendiri**. Laporan ini bisa disalin ke clipboard
 * atau disimpan sebagai berkas ⇒ dikirim ke teknisi ⇒ jadi bukti yang bisa
 * dipakai untuk menentukan transport mana yang harus diaktifkan.
 *
 * ⭐ Laporan **tidak memuat** UID kartu, saldo, token, atau credential.
 */
@Composable
fun GateReaderDiagnosticsSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var laporan by remember { mutableStateOf<String?>(null) }
    var pesan by remember { mutableStateOf<String?>(null) }

    Column(modifier = modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text("Diagnostik Reader Kartu", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            "Untuk teknisi. Menampilkan jalur baca kartu yang tersedia di perangkat ini.",
            fontSize = 13.sp,
        )

        Button(
            onClick = {
                // ⭐⭐⭐ `probeReader = true` ⇒ diagnostik **benar-benar mencoba
                //   membuka reader** (`dc_open`), bukan cuma menebak.
                //   Tanpa ini laporan pernah berbohong: reader SPI on-board
                //   (`/dev/dc_spi32765.0`) tidak pernah terlihat dan teknisi
                //   disuruh mencari di tempat yang salah.
                val caps = AndroidDeviceCapabilitiesProbe.probe(context, probeReader = true)
                laporan = caps.summary()
                pesan = if (caps.canReadCard) {
                    "Reader aktif: ${caps.activeTransport?.label}"
                } else {
                    caps.noTransportMessage()
                }
            },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) {
            Text("Jalankan Diagnostik Reader", fontSize = 15.sp)
        }

        pesan?.let {
            Text(
                it,
                fontSize = 13.sp,
                color = if (laporan?.contains("NONE") == true) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
        }

        laporan?.let { teks ->
            Text(teks, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))

            Row(modifier = Modifier.padding(top = 6.dp)) {
                Button(
                    onClick = { salinKeClipboard(context, teks) },
                    modifier = Modifier.padding(end = 8.dp),
                ) { Text("Salin") }

                Button(
                    onClick = { pesan = simpanKeBerkas(context, teks) },
                ) { Text("Simpan Berkas") }
            }
        }
    }
}

/** Salin laporan ke clipboard — teknisi tinggal paste ke chat/WA. */
private fun salinKeClipboard(context: Context, teks: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    manager.setPrimaryClip(ClipData.newPlainText("diagnostik-reader", teks))
}

/**
 * ⭐ Simpan laporan ke berkas di folder **app external files** ⇒ bisa diambil
 * lewat file manager / kabel USB / email tanpa izin root.
 */
private fun simpanKeBerkas(context: Context, teks: String): String {
    return try {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        val stamp = System.currentTimeMillis()
        val file = File(dir, "diagnostik-reader-$stamp.txt")
        file.writeText(teks)
        "Tersimpan: ${file.absolutePath}"
    } catch (e: Exception) {
        "Gagal menyimpan: ${e.javaClass.simpleName}: ${e.message}"
    }
}


/**
 * ⭐ Dialog diagnostik reader — bisa dibuka dari **layar operator** (device
 * sudah ter-pairing) maupun dari layar Setup (device belum ter-pairing).
 */
@Composable
fun GateReaderDiagnosticsDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Diagnostik Reader Kartu") },
        text = {
            // ⭐ Area dialog harus bisa di-scroll ⇒ laporan panjang tidak terpotong.
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                GateReaderDiagnosticsSection()
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Tutup") }
        },
    )
}
