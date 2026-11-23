package id.mdd.ticketing.shared.device

/**
 * ⭐ P0-1 — Bus tangkapan tag NFC.
 *
 * ⭐ Kenapa perlu: intent `NfcAdapter.ACTION_TAG_DISCOVERED` **[harus] dikirim ke
 *   BroadcastReceiver** (bukan Activity). Dulu kelasnya Activity tapi
 *   didaftarkan sebagai `<receiver>` ⇒ **tap kartu tidak pernah sampai ke
 *   app** (lint `Instantiatable` menangkapnya saat build release).
 *
 * ⭐ Pembacaan blok kartu (auth sektor, value block, MAC) tetap milik
 *   adapter reader vendor — modul ini hanya menangkap tag & memberi tahu
 *   layer atas ✓.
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
     * Catat tag yang tertangkap.
     *
     * @param uid byte UID MIFARE (7 byte tipikal).
     */
    fun publish(uid: ByteArray) {
        lastTagHex = toHex(uid)
        lastSeenAt = System.currentTimeMillis()
    }

    /** Bersihkan (mis. setelah tag diproses). */
    fun clear() {
        lastTagHex = null
        lastSeenAt = 0L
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
