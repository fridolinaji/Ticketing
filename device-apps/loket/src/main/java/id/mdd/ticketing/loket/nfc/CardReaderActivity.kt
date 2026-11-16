package id.mdd.ticketing.loket.nfc

import android.app.Activity
import android.content.Intent
import android.nfc.Tag
import android.os.Bundle

/**
 * ⭐ Receiver intent `TAG_DISCOVERED` — menangkap tap kartu MIFARE.
 *
 * Di F6.0 Activity ini hanya menjadi titik masuk; pembacaan blok kartu
 * (auth sektor + baca value block) dikerjakan di F6.1 memakai layer I/O
 * MIFARE milik kita sendiri.
 */
class CardReaderActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val tag: Tag? = intent?.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        if (tag != null) {
            // ☐ F6.1: auth sektor -> baca value block -> validasi MAC
            //         (ValueBlockCrc.verify) -> lanjut ke alur gate/loket.
        }

        finish()
    }

    private object NfcAdapter {
        const val EXTRA_TAG = "android.nfc.extra.TAG"
    }
}
