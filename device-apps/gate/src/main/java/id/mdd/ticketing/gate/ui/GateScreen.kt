package id.mdd.ticketing.gate.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
    /** ⭐⭐⭐ Trigger tap kartu di gerbang (baca → potong saldo → palang). */
    onCardTapped: () -> Unit = {},
) {
    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF10151C))) {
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
                    Text(
                        "TKL Ecopark · ${stateLabel(state)}",
                        color = Color(0xFF78909C),
                        fontSize = 14.sp,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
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
                                "Membaca kartu, memotong saldo..."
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

            // ⭐⭐⭐ TAP KARTU — saldo sudah terpotong di kartu, palang dibuka.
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
