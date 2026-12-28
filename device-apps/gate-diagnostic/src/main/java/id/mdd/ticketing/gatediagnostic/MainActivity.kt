package id.mdd.ticketing.gatediagnostic

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * APK DIAGNOSTIK GATE — alat lapangan untuk perangkat Gate yang TIDAK kita punya.
 *
 * Cara pakai teknisi klien:
 *  1. Install APK ini di perangkat Gate.
 *  2. Buka, tekan "Jalankan Diagnostik".
 *  3. Kalau muncul dialog izin USB -> izinkan (Allow).
 *  4. Tempelkan kartu venue di reader, lalu tekan "Jalankan" sekali lagi.
 *  5. Tekan "Salin" lalu kirim hasilnya ke WhatsApp/email.
 *
 * APK ini tidak butuh server, pairing, atau login.
 */
class MainActivity : android.app.Activity() {

    private lateinit var statusView: TextView
    private lateinit var reportView: TextView
    private lateinit var probe: DeviceProbe
    private var lastReport: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        probe = DeviceProbe(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        root.addView(
            TextView(this).apply {
                text = "DIAGNOSTIK GATE — Ticketing Wahana"
                setTypeface(Typeface.DEFAULT_BOLD)
                textSize = 18f
            },
        )
        root.addView(
            TextView(this).apply {
                text = "Alat bantu: melaporkan kemampuan reader perangkat ini.\n" +
                    "Tidak butuh server / pairing / login."
                textSize = 12f
            },
        )

        statusView = TextView(this).apply {
            text = "Siap."
            textSize = 13f
            setPadding(0, 12, 0, 12)
        }
        root.addView(statusView)

        val runButton = Button(this).apply {
            text = "Jalankan Diagnostik"
            setOnClickListener { runDiagnostic() }
        }
        root.addView(runButton)

        val copyButton = Button(this).apply {
            text = "Salin Laporan ke Clipboard"
            setOnClickListener { copyReport() }
        }
        root.addView(copyButton)

        val shareButton = Button(this).apply {
            text = "Kirim Laporan (WhatsApp/Email)"
            setOnClickListener { shareReport() }
        }
        root.addView(shareButton)

        reportView = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 10f
            setTextIsSelectable(true)
            setPadding(0, 16, 0, 0)
        }
        root.addView(reportView)

        val scroll = ScrollView(this).apply {
            addView(root)
        }
        setContentView(scroll)

        runDiagnostic()
    }

    private fun runDiagnostic() {
        statusView.text = "Menjalankan diagnostik... (bisa sampai ~1 menit)"
        probe.onProgress = { message -> statusView.text = message }
        probe.run { text ->
            lastReport = text
            statusView.text = "Selesai. Laporan bisa disalin / dikirim."
            reportView.text = text
        }
    }

    private fun copyReport() {
        if (lastReport.isBlank()) {
            Toast.makeText(this, "Laporan belum ada", Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("diagnostik-gate", lastReport))
        Toast.makeText(this, "Laporan disalin", Toast.LENGTH_SHORT).show()
    }

    private fun shareReport() {
        if (lastReport.isBlank()) {
            Toast.makeText(this, "Laporan belum ada", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Diagnostik Gate — Ticketing Wahana")
            putExtra(Intent.EXTRA_TEXT, lastReport)
        }
        startActivity(Intent.createChooser(intent, "Kirim laporan diagnostik"))
    }
}
