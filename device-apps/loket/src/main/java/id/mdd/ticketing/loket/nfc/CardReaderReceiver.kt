package id.mdd.ticketing.loket.nfc

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.nfc.Tag
import id.mdd.ticketing.shared.device.CardTagBus

/**
 * ⭐ P0-1 — Receiver intent `TAG_DISCOVERED` — menangkap tap kartu MIFARE.
 *
 * ⭐ **Harus BroadcastReceiver.** Dulu kelas ini Activity dan terdaftar sebagai
 * `<receiver>` di manifest ⇒ tap kartu tidak pernah sampai ke app (lint
 * `Instantiatable` di build release). Android hanya bisa instantiate
 * Activity/Service/Receiver — bukan Activity yang didaftarkan sebagai receiver ✓.
 *
 * Pembacaan blok kartu (auth sektor + value block + MAC) dikerjakan oleh
 * `shared/card/MifareCardSession` melalui adapter reader vendor ✓ — receiver ini
 * hanya menangkap tag dan meneruskannya ke layer atas ✓.
 */
class CardReaderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TAG_DISCOVERED) return

        @Suppress("DEPRECATION")
        val tag: Tag? = intent.getParcelableExtra(EXTRA_TAG) ?: return

        val uid = tag!!.id

        if (uid != null) {
            // ⭐ Simpan Tag UTUH, bukan hanya UID — `MifareClassic.get(tag)`
            //   butuh objek Tag asli (ada handle ke NFC controller di dalamnya).
            //   Tanpa ini, adapter NFC built-in tidak bisa connect ke kartu.
            CardTagBus.publish(tag)
        }
    }

    companion object {
        private const val ACTION_TAG_DISCOVERED = "android.nfc.action.TAG_DISCOVERED"
        private const val EXTRA_TAG = "android.nfc.extra.TAG"
    }
}
