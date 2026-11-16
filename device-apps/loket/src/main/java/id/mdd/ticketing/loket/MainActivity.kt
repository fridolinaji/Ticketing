package id.mdd.ticketing.loket

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import id.mdd.ticketing.shared.card.ValueBlockCrc

/**
 * ⭐ Loket
 *
 * ⭐ APK Loket — top-up 2 fase, redeem, refund
 *
 * Status: scaffold F6.0 — modul shared (engine kartu) sudah berisi
 * implementasi CRC-32/MAC yang terverifikasi byte-per-byte vs native vendor.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface {
                    Text("Loket — engine kartu siap (MAC terverifikasi native)")
                }
            }
        }
    }
}
