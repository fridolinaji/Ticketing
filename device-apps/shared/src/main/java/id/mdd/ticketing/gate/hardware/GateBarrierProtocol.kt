package id.mdd.ticketing.gate.hardware

/**
 * ⭐⭐⭐ Protokol gerbang hardware (controller serial "Barrier Gate Interface V2.00").
 *
 * ─────────────────────────────────────────────────────────────────────────
 * ⭐⭐⭐ **FORMAT RESPONS — DIVERIFIKASI DI DEVICE ASLI (30 Des 2026, 23:01 WIB)**
 *
 * Gate asli Decard P18Q (`p18q_dual_extend`, Android 9, SoC MediaTek MT6765
 * `kunt11`) diuji langsung via ADB over TCP:
 *
 * ```
 * $ printf '*OUT1ON#'   >&3 ; ... ; cat <&3     ->  *out1onok#
 * $ printf '*OUT1OFF#'  >&3 ; ... ; cat <&3     ->  *out1offok#
 * $ printf '*TRIG1#'   >&3 ; ... ; cat <&3     ->  *trig1ok#
 * $ printf '*OUT2OFF#'  >&3 ; ... ; cat <&3     ->  *out2offok#
 * $ printf '*OUT3OFF#'  >&3 ; ... ; cat <&3     ->  *out3offok#
 * ```
 *
 * ⇒ **Respons board** = huruf kecil, TANPA spasi, dibungkus `*` … `#`,
 *   dan **MEMUAT NOMOR CHANNEL**:
 *
 * | Perintah dikirim | Respons board        |
 * |:--|:--|
 * | `*OUT1ON#`       | `*out1onok#`         |
 * | `*OUT1OFF#`      | `*out1offok#`        |
 * | `*TRIG1#`        | `*trig1ok#`          |
 * | `*OUT2OFF#`      | `*out2offok#`        |
 *
 * ⚠️ **BUG LAMA (root cause palang tak pernah terbuka, 30 Des 2026):**
 * parser mengira responsnya `OUTPUT ON OK` / `OUTPUT OFF OK` / `TRIGGER OK`
 * ⇒ **TIDAK PERNAH COCOK** ⇒ `probe()` selalu gagal ⇒ tak ada kandidat
 * transport terpilih ⇒ `send()` = `null` ⇒ palang tak pernah dibuka &
 * saldo di-rollback.
 *
 * Kontrak perintah & baud **TIDAK berubah** (cocok persis dengan vendor):
 * · port  : `/dev/ttyS2` (`GATE_INTERFACE_PORT`)
 * · baud  : **9600** (terverifikasi — 115200 & 19200 tidak dijawab board)
 * · perintah: `*OUT{n}ON#`, `*OUT{n}OFF#`, `*TRIG{n}#` (TANPA spasi)
 *
 * ⭐⭐⭐ Fail-closed tetap dijaga: respons **harus** berupa token PERSIS
 * yang cocok dengan perintah (bukan "sukses apa pun"). Kalau board menjawab
 * channel lain (`*out2onok#` padahal kita minta channel 1) ⇒ **GAGAL**.
 */
object GateBarrierProtocol {

    /** Jumlah channel output yang dikendalikan (board menjawab 1..4). */
    const val CHANNEL_COUNT = 4

    /** Baud rate controller gerbang — terverifikasi di device asli. */
    const val BAUD_RATE = 9600

    /** ⭐⭐⭐ Port device node palang — terverifikasi di device asli. */
    const val DEFAULT_PORT = "/dev/ttyS2"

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
     * ⭐⭐⭐ **Token respons sukses** yang diharapkan untuk sebuah perintah.
     *
     * | Perintah       | Token diharapkan |
     * |:--|:--|
     * | `*OUT1ON#`     | `OUT1ONOK`       |
     * | `*OUT1OFF#`    | `OUT1OFFOK`      |
     * | `*TRIG1#`      | `TRIG1OK`        |
     *
     * @return token (huruf besar, tanpa `*`/`#`), atau `null` kalau perintah
     *   tidak dikenali.
     */
    fun successToken(command: String): String? {
        val c = command.trim().uppercase()
        if (!c.startsWith("*") || !c.endsWith("#")) return null
        val body = c.substring(1, c.length - 1)
        return when {
            body.startsWith("OUT") && body.endsWith("ON") ->
                "OUT" + body.removePrefix("OUT").removeSuffix("ON") + "ONOK"
            body.startsWith("OUT") && body.endsWith("OFF") ->
                "OUT" + body.removePrefix("OUT").removeSuffix("OFF") + "OFFOK"
            body.startsWith("TRIG") ->
                "TRIG" + body.removePrefix("TRIG") + "OK"
            else -> null
        }
    }

    /**
     * ⭐⭐⭐ **Pecah respons mentah board menjadi token-token.**
     *
     * Respons board bisa berisi **lebih dari satu** jawaban sekaligus
     * (contoh terukur: `*out1onok#*out1offok#*trig1ok#` — tiga jawaban dalam
     * satu buffer) ⇒ **HARUS** dipecah, bukan dibandingkan utuh.
     */
    fun tokens(response: String?): List<String> {
        val raw = response.orEmpty()
        if (raw.isBlank()) return emptyList()
        val parts = raw.split('#', '\n', '\r')
        val hasil = ArrayList<String>()
        // ⭐ Semua bagian yang terminator-nya sudah lengkap.
        for (p in parts.dropLast(1)) {
            val t = p.trim().trimStart('*').trim().uppercase()
            if (t.isNotEmpty()) hasil.add(t)
        }
        // ⭐ Potongan terakhir:
        //  · diawali '*' ⇒ format board (`*out1onok#`) tapi TANPA '#' ⇒
        //    respons **terpotong** ⇒ DIABAIKAN (fail-closed).
        //  · tidak diawali '*' ⇒ format teks lama (tanpa terminator) ⇒ diterima.
        val tail = parts.lastOrNull()?.trim().orEmpty()
        if (tail.isNotEmpty() && !tail.startsWith("*")) hasil.add(tail.uppercase())
        return hasil
    }

    /**
     * ⭐⭐⭐ **Apakah respons membuktikan perintah `command` BERHASIL?**
     *
     * Ini matcher yang dipakai runtime. Sifatnya **fail-closed & spesifik**:
     * · harus ada token yang **PERSIS** sama dengan token yang diharapkan,
     * · termasuk **nomor channel** ⇒ jawaban untuk channel lain dihitung
     *   GAGAL (aman),
     * · respons `null`/kosong/tak dikenal ⇒ GAGAL.
     */
    fun matchesCommand(response: String?, command: String): Boolean {
        val expected = successToken(command) ?: return false
        val list = tokens(response)
        if (list.isEmpty()) return false

        // ⭐⭐⭐ Format board ASLI (terverifikasi di Gate P18Q):
        //   `*out1onok#` ⇒ token `OUT1ONOK` — **channel ikut diverifikasi**.
        if (list.any { it == expected }) return true

        // ⭐ Format lama (`OUTPUT ON OK`) — tetap diterima karena beberapa
        //   board/bridge lama memakainya. Format ini TIDAK memuat channel ⇒
        //   kalau responsnya justru menyebut channel LAIN (`OUTPUT2 ON OK`
        //   untuk perintah channel 1) ⇒ **GAGAL** (fail-closed).
        val legacy = legacyToken(command) ?: return false
        if (!list.any { it == legacy }) return false
        val named = channelFromResponse(response)
        return named == null || named == expectedChannel(command)
    }

    /** ⭐ Token format lama untuk sebuah perintah (`null` kalau tak dikenal). */
    private fun legacyToken(command: String): String? {
        val c = command.trim().uppercase()
        return when {
            c.startsWith("*OUT") && c.endsWith("ON#") -> "OUTPUT ON OK"
            c.startsWith("*OUT") && c.endsWith("OFF#") -> "OUTPUT OFF OK"
            c.startsWith("*TRIG") -> "TRIGGER OK"
            else -> null
        }
    }

    /** ⭐ Channel yang diminta sebuah perintah. */
    private fun expectedChannel(command: String): Int? =
        Regex("(\\d{1,2})").find(command.trim().uppercase())
            ?.groupValues?.get(1)?.toIntOrNull()

    /**
     * ⭐⭐⭐ Apakah respons berarti operasi BERHASIL? (cek umum, tanpa perintah)
     *
     * ⭐ Menerima **format board asli** (terverifikasi) **dan** format lama:
     * · `OUTPUT ON OK` / `OUTPUT OFF OK` / `TRIGGER OK`
     * · `OUT1ONOK` / `OUT1OFFOK` / `TRIG1OK`
     *
     * ⚠️ Untuk runtime **lebih baik pakai [matchesCommand]** (mverifikasi
     * channel). Fungsi ini untuk probe umum & kompatibilitas.
     */
    fun isSuccess(response: String?): Boolean {
        val list = tokens(response)
        if (list.isEmpty()) return false
        return list.any { token ->
            token == "OUTPUT ON OK" ||
                token == "OUTPUT OFF OK" ||
                token == "TRIGGER OK" ||
                Regex("^OUT\\d{1,2}ONOK$").matches(token) ||
                Regex("^OUT\\d{1,2}OFFOK$").matches(token) ||
                Regex("^TRIG\\d{1,2}OK$").matches(token)
        }
    }

    /**
     * ⭐⭐⭐ Ambil nomor channel dari respons (untuk audit/log).
     *
     * ⭐ Respons board **memuat** nomor channel (`*out2onok#` ⇒ channel 2).
     * Format lama (`OUTPUT ON OK`) tidak memuat channel ⇒ `null`.
     */
    fun channelFromResponse(response: String?): Int? {
        val list = tokens(response)
        for (token in list) {
            val m = Regex("^(?:OUT|TRIG)(\\d{1,2})(?:ONOK|OFFOK|OK)$").find(token) ?: continue
            val ch = m.groupValues[1].toIntOrNull() ?: continue
            if (ch in 1..CHANNEL_COUNT) return ch
        }
        // ⭐ Format lama: `OUTPUT ON OK` / `OUTPUT1 ON OK`
        for (token in list) {
            if (!token.startsWith("OUTPUT")) continue
            val n = token.removePrefix("OUTPUT").trim().firstOrNull { it.isDigit() } ?: continue
            val ch = n.toString().toIntOrNull() ?: continue
            if (ch in 1..CHANNEL_COUNT) return ch
        }
        return null
    }

    private fun requireChannel(channel: Int) {
        require(channel in 1..CHANNEL_COUNT) {
            "Channel harus 1..$CHANNEL_COUNT, bukan $channel"
        }
    }
}
