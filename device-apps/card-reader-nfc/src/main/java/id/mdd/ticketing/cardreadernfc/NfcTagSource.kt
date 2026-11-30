package id.mdd.ticketing.cardreadernfc

import android.content.Context
import android.nfc.Tag
import android.util.Log
import id.mdd.ticketing.shared.device.CardTagBus
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * ⭐⭐ Sumber tag via **dispatch** — jalur alternatif bila reader mode tidak
 * didukung perangkat.
 *
 * ⭐ KENAPA DI PERLUKAN
 * -------------------
 * Di tablet SUNMI T2mini, `NfcAdapter.isReaderOptionSupported()` mengembalikan
 * **false** ⇒ `enableReaderMode` tidak tersedia. Tapi tag **tetap bisa** masuk
 * ke app lewat intent `TAG_DISCOVERED` — persis seperti yang dipakai vendor:
 * `com.medicom.isodeplibrary.isodepDriver` menerima objek `Tag` dari luar
 * (bukan dari reader mode), lalu memakai `MifareClassic.get(tag)`.
 *
 * Jadi ada dua jalur, dan `NfcTagSource` memakai yang kedua:
 *  1. **reader mode** (`NfcReaderFactory`) — dipakai bila didukung.
 *  2. **dispatch** (`NfcTagSource`) — dipakai bila reader mode ditolak.
 *
 * ⚠️ Prasyarat dispatch: `nfc_tech_filter.xml` harus mendaftarkan tech
 *   MIFARE Classic. Versi lama punya `<tech-required />` tanpa `name` ⇒
 *   intent tidak pernah sampai (sudah diperbaiki).
 */
class NfcTagSource(
    private val context: Context,
) {

    private val queue = ArrayBlockingQueue<Tag>(4)

    /**
     * ⭐ Receiver internal — menangkap intent `TAG_DISCOVERED` lalu shoving
     * tag ke antrean.
     *
     * ⚠️ Receiver ini **harus** didaftarkan di manifest (atau di
     *   `registerReceiver` runtime). Tags di Android 7 tidak bisa datang ke
     *   receiver yang didaftarkan dinamis tanpa flag, jadi kita andalkan
     *   receiver manifest milik app (`CardReaderReceiver`) yang mem-publish
     *   ke [CardTagBus], lalu kelas ini mengambil dari sana.
     */
    private val tagProvider: () -> Tag? = {
        // ⭐ Ambil Tag yang sudah ditangkap receiver manifest.
        CardTagBus.lastTag
    }

    /**
     * Tunggu tag.
     *
     * @param timeoutMs batas tunggu.
     * @return tag atau `null` bila timeout.
     */
    fun await(timeoutMs: Int): Tag? {
        // 1) Tag yang sudah ada di bus (tap sebelumnya).
        tagProvider()?.let { return it }

        // 2) Tunggu tag baru lewat bus (receiver manifest mem-publish).
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(POLL_MS)
            tagProvider()?.let { return it }
        }
        return null
    }

    companion object {
        private const val TAG = "NfcTagSource"

        /** Jeda polling bus (ms). */
        private const val POLL_MS = 120L

        /** Log status sumber tag (dipakai probe). */
        fun describe(context: Context): String {
            val adapter = android.nfc.NfcAdapter.getDefaultAdapter(context)
            val readerSupported = runCatching { adapter?.isReaderOptionSupported }.getOrDefault(false)
            return "adapter=${adapter != null} enabled=${adapter?.isEnabled} " +
                "readerModeSupported=$readerSupported " +
                "lastTag=${CardTagBus.lastTagHex ?: "-"}"
        }
    }
}
