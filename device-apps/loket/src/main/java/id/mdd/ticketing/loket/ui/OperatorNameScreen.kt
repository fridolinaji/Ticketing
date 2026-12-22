package id.mdd.ticketing.loket.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * ⭐⭐⭐ Layar "Nama Operator" (design doc 22 Des 2026, D5).
 *
 * ⭐ `username` adalah **jejak audit** — backend mencatat siapa yang
 * melakukan top-up / deduct. Sebelumnya di-hardcode `"cashier"` ⇒ semua
 * transaksi tercatat sebagai "cashier", tak bisa ditelusuri ke orang.
 *
 * ⭐ Fail-closed: nama WAJIB diisi sebelum kasir bisa masuk. Kosong ⇒
 * ViewModel menolak top-up/deduct ⇒ middleware `vendor.device` bakal
 * membalas HTTP 401 tanpa penjelasan. Lebih baik bertanya SEKALI di awal.
 */
@Composable
fun OperatorNameScreen(
    onSubmit: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    val trimmed = name.trim()
    val valid = trimmed.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("LOKET — KASIR", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(
            "Masukkan nama operator yang sedang duty.",
            fontSize = 14.sp,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Nama ini ikut tercatat di setiap transaksi top-up dan potong saldo, " +
                "supaya bisa ditelusuri ke orangnya.",
            fontSize = 13.sp,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Nama Operator *") },
            placeholder = { Text("mis. Kasir Rina") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            isError = name.isNotEmpty() && !valid,
            supportingText = {
                Text("Wajib diisi — dipakai untuk jejak audit transaksi.")
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = { if (valid) onSubmit(trimmed) },
            enabled = valid,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Masuk", fontSize = 16.sp)
        }
    }
}
