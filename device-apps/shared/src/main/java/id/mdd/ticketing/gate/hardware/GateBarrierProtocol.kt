package id.mdd.ticketing.gate.hardware

/**
 * ⭐ Protokol gerbang hardware (controller serial).
 *
 * ─────────────────────────────────────────────────────────────────────────
 * Kontrak dari audit device existing (lihat `docs/device/Kontrak-Device.md`):
 *   · **9600 baud**, 4 channel (OUT1..OUT4)
 *   · buka  : `*OUT{n}ON#`    -> respons `OUTPUT ON OK`
 *   · tutup  : `*OUT{n}OFF#`  -> respons `OUTPUT OFF OK`
 *   · trigger: `*TRIG{n}#`    -> respons `TRIGGER OK`
 *
 * ⭐⭐ PENTING:
 *  · Format perintah **TANPA SPASI**: `*OUT1ON#`, bukan `*OUT1 ON#`.
 *  · Respons **TIDAK memuat nomor channel**: `OUTPUT ON OK`, bukan
 *    `OUTPUT1 ON OK`. Jadi nomor channel tidak bisa dibaca dari respons.
 * ─────────────────────────────────────────────────────────────────────────
 *
 * ⭐ Parser ini murni (tanpa I/O) ⇒ bisa diuji tanpa perangkat.
 */
object GateBarrierProtocol {

    /** Jumlah channel output yang dikendalikan. */
    const val CHANNEL_COUNT = 4

    /** Baud rate controller gerbang. */
    const val BAUD_RATE = 9600

    /** ⭐ Perintah membuka channel — `*OUT{n}ON#` (TANPA spasi). */
    fun openCommand(channel: Int): String {
        requireChannel(channel)
        return "*OUT${channel}ON#"
    }

    /** ⭐ Perintah menutup channel — `*OUT{n}OFF#` (TANPA spasi). */
    fun closeCommand(channel: Int): String {
        requireChannel(channel)
        return "*OUT${channel}OFF#"
    }

    /** ⭐ Perintah trigger (mis. reset/penghitung). */
    fun triggerCommand(channel: Int): String {
        requireChannel(channel)
        return "*TRIG$channel#"
    }

    /**
     * ⭐ Apakah respons perangkat berarti operasi BERHASIL?
     *
     * Known-good: `OUTPUT ON OK` / `OUTPUT OFF OK` / `TRIGGER OK`.
     * Response lain (atau kosong) = gagal.
     */
    fun isSuccess(response: String?): Boolean {
        val r = response?.trim()?.uppercase() ?: return false
        return r == "OUTPUT ON OK" || r == "OUTPUT OFF OK" || r == "TRIGGER OK"
    }

    /**
     * ⭐ Ambil nomor channel dari respons (untuk audit/log).
     *
     * ⭐ Respons perangkat **standar tidak memuat nomor channel**
     * (`OUTPUT ON OK`), jadi fungsi ini mengembalikan `null` untuk itu.
     * Hanya varian yang menyebut channel eksplisit yang bisa diparse.
     */
    fun channelFromResponse(response: String?): Int? {
        val r = response?.trim()?.uppercase() ?: return null
        if (!r.startsWith("OUTPUT")) return null
        val n = r.removePrefix("OUTPUT").trim().firstOrNull { it.isDigit() } ?: return null
        val channel = n.toString().toIntOrNull() ?: return null
        return if (channel in 1..CHANNEL_COUNT) channel else null
    }

    private fun requireChannel(channel: Int) {
        require(channel in 1..CHANNEL_COUNT) {
            "Channel harus 1..$CHANNEL_COUNT, bukan $channel"
        }
    }
}
