package id.mdd.ticketing.shared.device

import android.nfc.Tag

/**
 * ⭐ P0-1 — Bus tangkapan tag NFC.
 *
 * ⭐ Kenapa perlu: intent `NfcAdapter.ACTION_TAG_DISCOVERED` **[harus] dikirim ke
 *   BroadcastReceiver** (bukan Activity). Dulu kelasnya Activity tapi
 *   didaftarkan sebagai `<receiver>` ⇒ **tap kartu tidak pernah sampai ke
 *   app** (lint `Instantiatable` menangkapnya saat build release).
 *
 * ⭐ Pembacaan blok kartu (auth sektor, value block, MAC) tetap milik
 *   adapter reader — modul ini hanya menangkap tag & memberi tahu
 *   layer atas ✓.
 *
 * ⭐⭐ **Tag utuh disimpan, bukan hanya UID.** `MifareClassic.get(tag)`
 *   membutuhkan objek `Tag` asli (di dalamnya ada handle ke NFC
 *   controller). Versi lama hanya menyimpan UID sehingga adapter NFC
 *   built-in tidak pernah bisa membuka koneksi ke kartu.
 */
object CardTagBus {

    /** Tag terakhir yang tertangkap (null = belum ada). */
    @Volatile
    var lastTagHex: String? = null
        private set

    /** Waktu tangkapan terakhir (epoch millis). */
    @Volatile
    var lastSeenAt: Long = 0L
        private set

    /**
     * ⭐ Tag Android terakhir yang tertangkap.
     *
     * `null` kalau belum ada tap. Disimpan supaya adapter reader (NFC
     * built-in) bisa memakai `MifareClassic.get(tag)` — butuh objek `Tag`
     * asli, bukan hanya UID.
     */
    @Volatile
    var lastTag: Tag? = null
        private set

    /**
     * Catat tag yang tertangkap.
     *
     * @param uid byte UID MIFARE (7 byte tipikal).
     */
    fun publish(uid: ByteArray) {
        lastTagHex = toHex(uid)
        lastSeenAt = System.currentTimeMillis()
    }

    /**
     * ⭐ Catat tag lengkap (UID + objek `Tag`).
     *
     * Dipakai receiver yang menangkap intent `TAG_DISCOVERED` supaya adapter
     * NFC built-in bisa membuka koneksi ke kartu.
     */
    fun publish(tag: Tag) {
        lastTag = tag
        tag.id?.let { publish(it) }
    }

    /** Bersihkan (mis. setelah tag diproses). */
    fun clear() {
        lastTagHex = null
        lastSeenAt = 0L
        lastTag = null
    }

    /**
     * ⭐ Ubah byte UID menjadi hex kapital.
     *
     * Sengaja tidak memakai `String.format` supaya bisa diuji di unit test
     * JVM tanpa Android.
     */
    fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)

        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4])
            sb.append(HEX[v and 0x0F])
        }

        return sb.toString()
    }

    private val HEX = "0123456789ABCDEF".toCharArray()
}
