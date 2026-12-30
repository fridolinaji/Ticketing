package id.mdd.ticketing.gate.ui

import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.mdd.ticketing.gate.domain.GateFlow
import id.mdd.ticketing.gate.domain.GateState
import id.mdd.ticketing.shared.gate.KeyReadinessState
import id.mdd.ticketing.shared.gate.KeyReadinessStatus

/**
 * ⭐ Layar gerbang.
 *
 * ⭐ Kontras tinggi & fontsize besar — dipakai operator di bawah sinar matahari
 * dengan ukuran sentuh; layar harus terbaca dari jarak dekat.
 */
@Composable
fun GateScreen(
    state: GateState,
    onQrDetected: (String) -> Unit,
    onExitDetected: () -> Unit,
    onReset: () -> Unit,
    /** ⭐⭐⭐ Trigger tap kartu di gerbang (baca UID → potong saldo server → palang). */
    onCardTapped: () -> Unit = {},
    /**
     * ⭐⭐⭐ Status kesiapan kunci perangkat.
     *
     * Kalau belum terverifikasi ⇒ gerbang **menolak tap** (fail-closed)
     * dan operator perlu tahu alasannya.
     */
    keyState: KeyReadinessState? = null,
    /**
     * ⭐⭐⭐ FASE 7 — gate yang dilayani device ini (`kode_gate`).
     *
     * Ditampilkan supaya operator tahu gerbang ini memungut saldo bucket
     * MANA. 0 = belum diketahui / ambigu.
     */
    kodeGate: Int = 0,
    /**
     * ⭐⭐⭐ DIAGNOSTIK READER (28 Des 2026).
     *
     * Tombol kecil di footer ⇒ teknisi bisa membuka laporan kemampuan
     * perangkat **tanpa** pairing ulang dan tanpa membuka menu tersembunyi.
     */
    onDiagnostics: () -> Unit = {},
    /**
     * ⭐⭐⭐ STATUS PALANG untuk operator (28 Des 2026).
     *
     * Palang yang belum terkonfigurasi harus **terlihat** — kalau tidak,
     * operator mengira sistemnya rusak. `null` = tidak diketahui.
     */
    barrierStatusText: String? = null,
    /**
     * ⭐⭐⭐ Tes palang dari LAYAR OPERATOR (28 Des 2026).
     *
     * ⚠️ Dulu tombol "Tes Palang" hanya ada di layar Setup — padahal layar
     * Setup **tidak bisa dibuka** setelah perangkat ter-pairing ⇒ teknisi
     * tidak punya cara memverifikasi palang di lapangan. Sekarang tersedia
     * di layar operator, DENGAN konfirmasi (area gerbang kosong).
     *
     * Mengembalikan pesan hasil untuk ditampilkan.
     */
    onTestBarrier: (suspend () -> String)? = null,
    /**
     * ⭐⭐⭐ **BUKA PALANG MANUAL** (P3.4 — 28 Des 2026).
     *
     * Palang terbuka **tanpa** potong saldo — dipakai operator saat
     * pelanggan minta bantuan / kartu bermasalah. Wajib konfirmasi eksplisit
     * (area gerbang kosong) ⇒ tidak ters tak sengaja.
     *
     * Mengembalikan pesan hasil untuk ditampilkan.
     */
    onManualOpenBarrier: (suspend () -> String)? = null,
    /**
     * ⭐⭐⭐ KIRIM LAPORAN DIAGNOSIS PERANGKAT ke server (30 Des 2026).
     *
     * ⭐ Gate asli Decard P18Q tidak bisa dipakai ADB lewat USB (port
     * tertutup) ⇒ teknisi tidak bisa melihat apa yang terjadi di port
     * serial. App diagnosa dirinya sendiri lalu mengirim laporannya ke
     * server lewat kanal WiFi yang sudah dipakai device.
     */
    onSendDiagnostics: (suspend () -> String)? = null,
    /**
     * ⭐⭐⭐ Buka UI app **Gate Interface vendor** (30 Des 2026).
     *
     * App vendor = SYSTEM app ⇒ dia yang bisa membuka `/dev/ttyS2`
     * (port palang). App kita = user app ⇒ kemungkinan besar tidak bisa.
     * ⇒ Teknisi buka UI vendor lewat tombol ini, lalu menekan tombol palang
     * di sana. Mengembalikan true kalau UI-nya berhasil dibuka.
     */
    onOpenVendorGateApp: (() -> Boolean)? = null,
    /**
     * ⭐⭐⭐ CEK STATUS ADB TCP DI DEVICE (30 Des 2026).
     *
     * ⭐ Gate asli P18Q tidak bisa dipakai ADB lewat USB (port tertutup)
     * ⇒ status `persist.adb.tcp.port` hanya bisa dibaca dari dalam device.
     */
    onCekAdbTcp: (suspend () -> String)? = null,
    /**
     * ⭐⭐⭐ NYALAKAN ADB TCP (5555) dari dalam app (butuh `su`/root).
     */
    onNyalakanAdbTcp: (suspend () -> String)? = null,
    /**
     * ⭐⭐⭐ Buka layar Developer options (jalur tanpa root).
     */
    onOpenDeveloperOptions: (() -> Boolean)? = null,
) {
    // ⭐⭐⭐ State dialog tes palang.
    var konfirmasiTes by remember { mutableStateOf(false) }
    var tesJalan by remember { mutableStateOf(false) }
    var hasilTes by remember { mutableStateOf<String?>(null) }
    val scopeTes = rememberCoroutineScope()

    // ⭐⭐⭐ State dialog buka manual (P3.4).
    // ⭐⭐⭐ Diagnosa perangkat & app vendor (30 Des 2026).
    var diagnosaJalan by remember { mutableStateOf(false) }
    var adbTcpJalan by remember { mutableStateOf(false) }
    var hasilDiagnosa by remember { mutableStateOf<String?>(null) }
    val scopeDiagnosa = rememberCoroutineScope()

    var konfirmasiManual by remember { mutableStateOf(false) }
    var manualJalan by remember { mutableStateOf(false) }
    var hasilManual by remember { mutableStateOf<String?>(null) }
    val scopeManual = rememberCoroutineScope()

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF10151C))) {
        // ⭐⭐⭐ Pita status kunci perangkat (di atas segalanya).
        KeyStatusBanner(keyState)

        // ⭐⭐⭐ FASE 7 — pita gate (kode_gate) yang dilayani device ini.
        if (kodeGate > 0) {
            Text(
                "GATE $kodeGate",
                color = Color(0xFF90CAF9),
                fontSize = 14.sp,
                modifier = Modifier.padding(start = 16.dp, top = 6.dp),
            )
        }

        when (state) {
            is GateState.Idle -> {
                QrScannerView(
                    modifier = Modifier.fillMaxSize(),
                    onQrDetected = onQrDetected,
                )
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Header("GERBANG — SCAN TIKET")
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "Arahkan QR ke kamera",
                            color = Color.White,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "Atau tap kartu di reader",
                            color = Color(0xFFB0BEC5),
                            fontSize = 16.sp,
                        )
                        // ⭐⭐⭐ Tombol tap-kartu — untuk reader DECARD USB
                        // (bukan NFC built-in, jadi tombol ini diperlukan).
                        Button(
                            onClick = onCardTapped,
                            modifier = Modifier.padding(top = 18.dp),
                        ) {
                            Text("TAP KARTU", fontSize = 20.sp)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "TKL Ecopark · ${stateLabel(state)}",
                                color = Color(0xFF78909C),
                                fontSize = 14.sp,
                            )
                            // ⭐⭐⭐ Status palang — operator harus tahu kalau
                            // palang belum terkonfigurasi (fail-closed).
                            barrierStatusText?.let { status ->
                                Text(
                                    status,
                                    color = if (status.startsWith("Palang: siap")) {
                                        Color(0xFF78909C)
                                    } else {
                                        Color(0xFFFFB74D)
                                    },
                                    fontSize = 12.sp,
                                )
                            }
                        }
                        TextButton(onClick = onDiagnostics) {
                            Text(
                                "Diagnostik Reader",
                                color = Color(0xFF90CAF9),
                                fontSize = 13.sp,
                            )
                        }
                        // ⭐⭐⭐ Tes palang (butuh konfirmasi).
                        if (onTestBarrier != null) {
                            TextButton(
                                onClick = { konfirmasiTes = true },
                                enabled = !tesJalan,
                            ) {
                                Text(
                                    if (tesJalan) "Menguji..." else "Tes Palang",
                                    color = Color(0xFF90CAF9),
                                    fontSize = 13.sp,
                                )
                            }
                        }
                        // ⭐⭐⭐ KIRIM DIAGNOSA PERANGKAT KE SERVER (30 Des 2026).
                        // Satu-satunya cara melihat port serial tanpa ADB/USB.
                        if (onSendDiagnostics != null) {
                            TextButton(
                                onClick = {
                                    diagnosaJalan = true
                                    scopeDiagnosa.launch {
                                        val pesan = onSendDiagnostics.invoke()
                                        hasilDiagnosa = pesan
                                        diagnosaJalan = false
                                    }
                                },
                                enabled = !diagnosaJalan,
                            ) {
                                Text(
                                    if (diagnosaJalan) "Mengdiagnosis..." else "Diagnosa Ke Server",
                                    color = Color(0xFF90CAF9),
                                    fontSize = 13.sp,
                                )
                            }
                        }
                        // ⭐⭐⭐ BUKA APP GATE INTERFACE VENDOR (30 Des 2026).
                        // App vendor = system app ⇒ dia yang punya akses port palang.
                        if (onOpenVendorGateApp != null) {
                            TextButton(
                                onClick = {
                                    val opened = runCatching { onOpenVendorGateApp.invoke() }
                                        .getOrDefault(false)
                                    hasilDiagnosa = if (opened) {
                                        "Gate Interface vendor dibuka.\n\n" +
                                            "Tekan tombol buka palang di aplikasi itu — " +
                                            "app vendor (system app) yang memegang port palang."
                                    } else {
                                        "Gagal membuka Gate Interface vendor.\n\n" +
                                            "Kemungkinan app vendor tidak terpasang di device ini."
                                    }
                                },
                            ) {
                                Text(
                                    "Gate Interface Vendor",
                                    color = Color(0xFFFFB74D),
                                    fontSize = 13.sp,
                                )
                            }
                        }
                        // ⭐⭐⭐ ADB TCP (30 Des 2026) — satu-satunya jalan masuk
                        // ke Gate asli tanpa kabel USB.
                        if (onCekAdbTcp != null) {
                            TextButton(
                                onClick = {
                                    adbTcpJalan = true
                                    scopeDiagnosa.launch {
                                        hasilDiagnosa = onCekAdbTcp.invoke()
                                        adbTcpJalan = false
                                    }
                                },
                                enabled = !adbTcpJalan,
                            ) {
                                Text(
                                    if (adbTcpJalan) "Meriksa..." else "Cek ADB TCP",
                                    color = Color(0xFF90CAF9),
                                    fontSize = 13.sp,
                                )
                            }
                        }
                        if (onNyalakanAdbTcp != null) {
                            TextButton(
                                onClick = {
                                    adbTcpJalan = true
                                    scopeDiagnosa.launch {
                                        hasilDiagnosa = onNyalakanAdbTcp.invoke()
                                        adbTcpJalan = false
                                    }
                                },
                                enabled = !adbTcpJalan,
                            ) {
                                Text(
                                    if (adbTcpJalan) "Menyala..." else "Nyalakan ADB TCP",
                                    color = Color(0xFF90CAF9),
                                    fontSize = 13.sp,
                                )
                            }
                        }
                        if (onOpenDeveloperOptions != null) {
                            TextButton(onClick = { onOpenDeveloperOptions.invoke() }) {
                                Text(
                                    "Developer Options",
                                    color = Color(0xFF90CAF9),
                                    fontSize = 13.sp,
                                )
                            }
                        }
                        // ⭐⭐⭐ BUKA MANUAL (P3.4) — palang tanpa potong saldo.
                        // Operator diberi tahu: ini jalur pintas ⇒ ada jejak audit.
                        if (onManualOpenBarrier != null) {
                            TextButton(
                                onClick = { konfirmasiManual = true },
                                enabled = !manualJalan,
                            ) {
                                Text(
                                    if (manualJalan) "Membuka..." else "Buka Manual",
                                    color = Color(0xFFFFB74D),
                                    fontSize = 13.sp,
                                )
                            }
                        }
                    }
                }
            }

            is GateState.Busy -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(64.dp))
                    Text(
                        when (state.operation) {
                            id.mdd.ticketing.gate.domain.Operation.INQUIRY -> "Memeriksa tiket..."
                            id.mdd.ticketing.gate.domain.Operation.REDEEM -> "Menukar tiket..."
                            id.mdd.ticketing.gate.domain.Operation.EXIT -> "Mencatat keluar..."
                            id.mdd.ticketing.gate.domain.Operation.CARD_TAP ->
                                "Membaca kartu, memotong saldo di server..."
                        },
                        color = Color.White,
                        fontSize = 22.sp,
                        modifier = Modifier.padding(top = 20.dp),
                    )
                }
            }

            is GateState.TicketFound -> StatusPanel(
                title = "TIKET VALID",
                subtitle = "Sedang menukar...",
                color = Color(0xFF2E7D32),
                detail = "${state.ticketNo}\nTerminal ${state.terminal}",
            )

            is GateState.Redeemed -> StatusPanel(
                title = "TIKET DITERIMA",
                subtitle = "SILAKAN MASUK — GERBANG DIBUKA",
                color = Color(0xFF1B5E20),
                detail = "${state.ticketNo}\nTerminal ${state.terminal}",
                primaryAction = "Tandai Keluar (Uji Sensor)" to onExitDetected,
            )

            is GateState.GateOpen -> StatusPanel(
                title = "GERBANG TERBUKA",
                subtitle = "Menunggu pelanggan keluar",
                color = Color(0xFF1B5E20),
                detail = state.ticketNo,
            )

            // ⭐⭐⭐ TAP KARTU — saldo sudah terpotong di SERVER, palang dibuka.
            is GateState.CardGateOpen -> StatusPanel(
                title = "KARTU DITERIMA",
                subtitle = "SILAKAN MASUK — GERBANG DIBUKA",
                color = Color(0xFF1B5E20),
                detail = "Sisa saldo: Rp ${state.balanceAfter}",
                primaryAction = "Tiket Berikutnya" to onReset,
            )

            is GateState.Completed -> StatusPanel(
                title = "SELESAI",
                subtitle = "Terima kasih, selamat bermain",
                color = Color(0xFF00695C),
                detail = state.ticketNo,
                primaryAction = "Tiket Berikutnya" to onReset,
            )

            is GateState.Error -> StatusPanel(
                title = "GAGAL",
                subtitle = GateFlow.operatorMessage(state.code),
                color = Color(0xFFB71C1C),
                detail = "Kode ${state.code}\n${state.message}",
                primaryAction = "Coba Lagi" to onReset,
            )
        }
    }

    // ⭐⭐⭐ Dialog tes palang (operator + teknisi).
    if (konfirmasiTes) {
        AlertDialog(
            onDismissRequest = { konfirmasiTes = false },
            title = { Text("Tes Palang") },
            text = {
                Text(
                    "Palang akan terbuka 3 detik lalu ditutup. " +
                        "Pastikan area gerbang kosong.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        konfirmasiTes = false
                        tesJalan = true
                        scopeTes.launch {
                            val pesan = onTestBarrier?.invoke() ?: "Tes tidak tersedia"
                            hasilTes = pesan
                            tesJalan = false
                        }
                    },
                ) { Text("Buka") }
            },
            dismissButton = {
                TextButton(onClick = { konfirmasiTes = false }) { Text("Batal") }
            },
        )
    }

    // ⭐⭐⭐ Hasil tes palang.
    hasilTes?.let { pesan ->
        AlertDialog(
            onDismissRequest = { hasilTes = null },
            title = { Text("Tes Palang") },
            text = { Text(pesan) },
            confirmButton = {
                TextButton(onClick = { hasilTes = null }) { Text("Tutup") }
            },
        )
    }

    // ⭐⭐⭐ Hasil diagnosa perangkat (30 Des 2026).
    hasilDiagnosa?.let { pesan ->
        AlertDialog(
            onDismissRequest = { hasilDiagnosa = null },
            title = { Text("Diagnosa Perangkat") },
            text = { Text(pesan) },
            confirmButton = {
                TextButton(onClick = { hasilDiagnosa = null }) { Text("Tutup") }
            },
        )
    }

    // ⭐⭐⭐ Dialog buka manual (P3.4) — palang tanpa potong saldo.
    if (konfirmasiManual) {
        AlertDialog(
            onDismissRequest = { konfirmasiManual = false },
            title = { Text("Buka Palang Manual") },
            text = {
                Text(
                    "Palang akan dibuka TANPA memotong saldo.\n\n" +
                        "Gunakan hanya bila pelanggan minta bantuan atau " +
                        "kartu bermasalah.\n\n" +
                        "Pastikan area gerbang kosong. Tindakan ini tercatat di server.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        konfirmasiManual = false
                        manualJalan = true
                        scopeManual.launch {
                            val pesan = onManualOpenBarrier?.invoke() ?: "Buka manual tidak tersedia"
                            hasilManual = pesan
                            manualJalan = false
                        }
                    },
                ) { Text("Buka") }
            },
            dismissButton = {
                TextButton(onClick = { konfirmasiManual = false }) { Text("Batal") }
            },
        )
    }

    // ⭐⭐⭐ Hasil buka manual (P3.4).
    hasilManual?.let { pesan ->
        AlertDialog(
            onDismissRequest = { hasilManual = null },
            title = { Text("Buka Manual") },
            text = { Text(pesan) },
            confirmButton = {
                TextButton(onClick = { hasilManual = null }) { Text("Tutup") }
            },
        )
    }
}

/**
 * ⭐⭐⭐ Pita status kunci perangkat.
 *
 * - [KeyReadinessStatus.VERIFIED] → pita hijau tipis "Kunci OK".
 * - Selain itu → pita merah + alasannya, supaya operator tahu gerbang
 *   sedang menolak tap dan apa yang harus diperbaiki.
 */
@Composable
private fun KeyStatusBanner(keyState: KeyReadinessState?) {
    if (keyState == null) return

    val verified = keyState.status == KeyReadinessStatus.VERIFIED

    Surface(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        color = if (verified) Color(0xFF1B5E20) else Color(0xFFB71C1C),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(
                if (verified) "Kunci perangkat: OK" else "Kunci perangkat: BELUM SIAP",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
            if (!verified) {
                Text(
                    keyState.message,
                    color = Color.White,
                    fontSize = 14.sp,
                )
                Text(
                    "Gerbang menolak tap sampai kunci terverifikasi.",
                    color = Color(0xFFFFCDD2),
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text,
        color = Color(0xFF90CAF9),
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun StatusPanel(
    title: String,
    subtitle: String,
    color: Color,
    detail: String,
    primaryAction: Pair<String, () -> Unit>? = null,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(title, color = color, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                Text(
                    subtitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 20.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    detail,
                    color = MaterialTheme.colorScheme.outline,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 14.dp),
                )
                primaryAction?.let { (label, action) ->
                    Button(
                        onClick = action,
                        modifier = Modifier.padding(top = 22.dp).fillMaxWidth(),
                    ) {
                        Text(label, fontSize = 18.sp)
                    }
                }
            }
        }
    }
}

private fun stateLabel(state: GateState): String = when (state) {
    is GateState.Idle -> "Siap"
    is GateState.Busy -> "Proses"
    is GateState.TicketFound -> "Ditemukan"
    is GateState.Redeemed -> "Ditukar"
    is GateState.GateOpen -> "Terbuka"
    is GateState.CardGateOpen -> "Kartu Sah"
    is GateState.Completed -> "Selesai"
    is GateState.Error -> "Gagal"
}
