package id.mdd.ticketing.licenseissuer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

/**
 * APK Penerbit Lisensi.
 *
 * ⭐ Tanpa permission apa pun: offline, tanpa akses jaringan.
 * private key TIDAK pernah ada di dalam APK - di-install dari berkas .pem
 * yang dipilih pengguna, lalu disimpan terenkripsi di storage privat app.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LicenseIssuerTheme {
                LicenseIssuerScreen()
            }
        }
    }
}
