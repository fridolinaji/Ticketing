package id.mdd.ticketing.loket.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.mdd.ticketing.loket.domain.LoketFlow
import id.mdd.ticketing.loket.domain.LoketState
import id.mdd.ticketing.shared.gate.KeyReadinessState
import id.mdd.ticketing.shared.gate.KeyReadinessStatus
import java.text.NumberFormat
import java.util.Locale

/** Mode operasi kasir. */
enum class LoketMode { TOPUP, DEDUCT, REFUND }

/**
 * ⭐ Layar loket (kasir).
 *
 * ⭐ Aturan yang dijaga UI:
 *  · Tombol "Konfirmasi" HANYA aktif setelah inquiry sukses (ada approval code)
 *  · Setelah inquiry, saldo yang ditampilkan masih saldo LAMA (belum berubah)
 *  · Setelah confirm, saldo BARU yang ditampilkan
 */
@Composable
fun LoketScreen(
    state: LoketState,
    cardNumber: String,
    amounts: List<Int>,
    onCardChanged: (String) -> Unit,
    onModeChanged: (LoketMode) -> Unit,
    /** ⭐ Daftarkan kartu ke server (aktivasi fisik dulu, fail-closed). */
    onRegisterCard: () -> Unit = {},
    /** ⭐ True saat registrasi kartu sedang berjalan. */
    registering: Boolean = false,
    onTopup: (Int) -> Unit,
    onConfirm: () -> Unit,
    onDeduct: (Int) -> Unit,
    onRefund: (Int) -> Unit,
    onReset: () -> Unit,
    /**
     * ⭐⭐⭐ Status kesiapan kunci perangkat.
     *
     * Kalau belum terverifikasi ⇒ loket **menahan** top-up & registrasi
     * kartu (fail-closed) dan operator perlu tahu alasannya.
     */
    keyState: KeyReadinessState? = null,
    /**
     * ⭐⭐⭐ Status reader DECARD — `true` = reader terdeteksi & siap.
     *
     * `null` = belum diketahui (mis. app belum sempat memindai).
     */
    readerReady: Boolean? = null,
) {
    var mode by remember { mutableStateOf(LoketMode.TOPUP) }
    var amountText by remember { mutableStateOf("") }

    val rupiah = remember { NumberFormat.getCurrencyInstance(Locale("id", "ID")) }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("LOKET — KASIR", fontSize = 24.sp, fontWeight = FontWeight.Bold)

        // ⭐⭐⭐ Pita status kunci perangkat.
        KeyStatusBanner(keyState)

        // ⭐⭐⭐ Pita status reader — kasir harus tahu reader hidup atau tidak.
        if (readerReady != null) {
            Text(
                if (readerReady) "Reader: siap — tap kartu" else "Reader: belum terdeteksi",
                color = if (readerReady) Color(0xFF2E7D32) else Color(0xFFB71C1C),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // ── kartu ───────────────────────────────────────────────────
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text("Kartu", fontSize = 13.sp, color = MaterialTheme.colorScheme.outline)
                OutlinedTextField(
                    value = cardNumber,
                    onValueChange = onCardChanged,
                    label = { Text("Nomor Kartu (tap reader atau ketik)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val card = state as? LoketState.CardReady
                if (card != null) {
                    val reason = LoketFlow.cardBlockReason(state)
                    Text(
                        if (reason.isBlank()) "Saldo: ${rupiah.format(card.balance)}"
                        else "TIDAK BISA DIPAKAI: $reason",
                        color = if (reason.isBlank()) Color(0xFF2E7D32) else Color(0xFFB71C1C),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp),
                    )

                    // ⭐⭐⭐ KARTU BELUM TERDAFTAR → tombol registrasi.
                    //
                    // ⚠️ Registrasi = aktivasi kartu fisik DULU (fail-closed),
                    //    baru daftar ke server. Opsi A disetujui Aji 4 Des 2026.
                    if (!card.isExists) {
                        Button(
                            onClick = onRegisterCard,
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                            enabled = !registering,
                        ) {
                            Text(
                                if (registering) "Mendaftarkan..."
                                else "Daftarkan kartu ini",
                            )
                        }
                        Text(
                            "Kartu belum terdaftar di server. Tekan tombol untuk " +
                                "mengaktifkan kartu lalu mendaftarkannya.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }

        // ── mode ────────────────────────────────────────────────────
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LoketMode.entries.forEach { m ->
                FilterChip(
                    selected = mode == m,
                    onClick = { onModeChanged(m); mode = m },
                    label = {
                        Text(
                            when (m) {
                                LoketMode.TOPUP -> "Top Up"
                                LoketMode.DEDUCT -> "Potong"
                                LoketMode.REFUND -> "Refund"
                            }
                        )
                    },
                )
            }
        }

        // ── konten per mode ─────────────────────────────────────────
        when (state) {
            is LoketState.LoadingAmounts -> Row(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                horizontalArrangement = Arrangement.Center,
            ) { CircularProgressIndicator() }

            is LoketState.AmountsLoaded -> Unit

            // ⭐⭐⭐ FASE 1 — saldo BELUM berubah
            is LoketState.TopupAwaitingConfirm -> Card(
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "KONFIRMASI TOP UP",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1565C0),
                    )
                    Text(
                        "Saldo BELUM berubah. Tekan Konfirmasi untuk memproses.",
                        fontSize = 14.sp,
                        color = Color(0xFF1565C0),
                    )
                    Text(
                        "Kartu: ${state.cardNumber}\nNominal: ${rupiah.format(state.amount)}\n" +
                            "Saldo saat ini: ${rupiah.format(state.prevBalance)}",
                        fontSize = 16.sp,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    Text(
                        "Kode persetujuan: ${state.approvalCode}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Row(
                        modifier = Modifier.padding(top = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onConfirm,
                            enabled = LoketFlow.canConfirmTopup(state),
                            modifier = Modifier.weight(1f),
                        ) { Text("Konfirmasi", fontSize = 17.sp) }
                        OutlinedButton(onClick = onReset, modifier = Modifier.weight(1f)) {
                            Text("Batal", fontSize = 17.sp)
                        }
                    }
                }
            }

            // ⭐ FASE 2 — saldo SUDAH berubah
            is LoketState.TopupConfirmed -> ResultPanel(
                title = "TOP UP BERHASIL",
                subtitle = "Saldo sudah bertambah.",
                color = Color(0xFF2E7D32),
                detail = "Kartu: ${state.cardNumber}\n" +
                    "Nominal: ${rupiah.format(state.amount)}\n" +
                    "Saldo baru: ${rupiah.format(state.lastBalance)}\n" +
                    "Ref: ${state.reffNo}",
                onReset = onReset,
            )

            is LoketState.Deducted -> ResultPanel(
                title = "PEMOTONGAN BERHASIL",
                subtitle = "Saldo sudah berkurang.",
                color = Color(0xFF00695C),
                detail = "Kartu: ${state.cardNumber}\n" +
                    "Nominal: ${rupiah.format(state.amount)}\n" +
                    "Saldo baru: ${rupiah.format(state.lastBalance)}\n" +
                    "Ref: ${state.reffNo}",
                onReset = onReset,
            )

            is LoketState.Refunded -> ResultPanel(
                title = "REFUND BERHASIL",
                subtitle = "Saldo sudah dikembalikan. Validasi ulang kartu untuk melihat saldo baru.",
                color = Color(0xFF4527A0),
                detail = "Kartu: ${state.cardNumber}\n" +
                    "Dikembalikan: ${rupiah.format(state.amount)}\n" +
                    "Ref: ${state.reffNo}",
                onReset = onReset,
            )

            is LoketState.Error -> ResultPanel(
                title = "GAGAL",
                subtitle = LoketFlow.operatorMessage(state.code),
                color = Color(0xFFB71C1C),
                detail = "Kode ${state.code}\n${state.message}",
                onReset = onReset,
            )

            // ⭐⭐⭐ BUKAN "Memuat..." — `Idle` berarti tidak ada aksi berjalan.
            //   Teks "Memuat..." yang nyangkut di sini yang bikin kasir mengira
            //   scan pertama gagal (bukti operator 3 Des 2026).
            is LoketState.Idle -> Text(
                "Tap kartu di reader atau ketik nomor kartu.",
                fontSize = 16.sp,
            )
            is LoketState.CardReady -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Pilih nominal di atas.", fontSize = 16.sp)
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Nominal manual (opsional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // ⭐⭐⭐ GRID NOMINAL — selalu tampil saat nominal tersedia.
        //
        // ⚠️ Kenapa DI LUAR `when(state)`:
        // Grid nominal dulu hanya hidup di state `AmountsLoaded`. Begitu
        // kartu tervalidasi, state → `CardReady` ⇒ grid lenyap ⇒ kasir
        // terjebak (terbukti di tablet asli: setelah kartu dikenali, tombol
        // Rp50.000 dst. hilang dari layar).
        //
        // ⚠️ Syarat tampil: kartu sudah siap (CardReady) atau belum ada
        //   kartu sama sekali (AmountsLoaded) — supaya kasir bisa memilih
        //   nominal lebih dulu juga.
        val cardIsReady = state is LoketState.CardReady
        val canPickAmount = state is LoketState.AmountsLoaded || cardIsReady
        if (canPickAmount && amounts.isNotEmpty()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(amounts) { amount ->
                    Button(
                        onClick = {
                            amountText = amount.toString()
                            when (mode) {
                                LoketMode.TOPUP -> onTopup(amount)
                                LoketMode.DEDUCT -> onDeduct(amount)
                                LoketMode.REFUND -> onRefund(amount)
                            }
                        },
                        enabled = !cardIsReady || LoketFlow.isCardUsable(state),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    ) {
                        Text(rupiah.format(amount), fontSize = 15.sp)
                    }
                }
            }
        }

        if (amountText.isNotBlank() && state is LoketState.CardReady) {
            Button(
                onClick = {
                    val amount = amountText.toIntOrNull() ?: return@Button
                    when (mode) {
                        LoketMode.TOPUP -> onTopup(amount)
                        LoketMode.DEDUCT -> onDeduct(amount)
                        LoketMode.REFUND -> onRefund(amount)
                    }
                },
                enabled = LoketFlow.isCardUsable(state),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Proses ${rupiah.format(amountText.toIntOrNull() ?: 0)}", fontSize = 17.sp) }
        }
    }
}

/**
 * ⭐⭐⭐ Pita status kunci perangkat (loket).
 *
 * - [KeyReadinessStatus.VERIFIED] → pita hijau tipis "Kunci OK".
 * - Selain itu → pita merah + alasannya; top-up & registrasi ditahan.
 */
@Composable
private fun KeyStatusBanner(keyState: KeyReadinessState?) {
    if (keyState == null) return

    val verified = keyState.status == KeyReadinessStatus.VERIFIED

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (verified) Color(0xFF1B5E20) else Color(0xFFB71C1C),
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Text(
                if (verified) "Kunci perangkat: OK" else "Kunci perangkat: BELUM SIAP",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            if (!verified) {
                Text(keyState.message, color = Color.White, fontSize = 13.sp)
                Text(
                    "Top-up & registrasi kartu ditahan sampai kunci terverifikasi.",
                    color = Color(0xFFFFCDD2),
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun ResultPanel(
    title: String,
    subtitle: String,
    color: Color,
    detail: String,
    onReset: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, color = color, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, fontSize = 15.sp)
            Text(detail, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp))
            Button(onClick = onReset, modifier = Modifier.padding(top = 14.dp).fillMaxWidth()) {
                Text("Transaksi Berikutnya", fontSize = 17.sp)
            }
        }
    }
}
