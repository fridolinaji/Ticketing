package id.mdd.ticketing.gate.hardware

/**
 * ⭐ FASE 2 — **Lapisan murni** percakapan serial gerbang.
 *
 * Menggantikan "logika percakapan" yang tadinya menyatu di dalam transport:
 * · **perintah mana** yang dikirim,
 * · **bagaimana respons** dipecah dari buffer baca,
 * · **bagaimana** respons dinilai sukses.
 *
 * Semua **murni** (tanpa I/O) ⇒ bisa diuji penuh di JVM, tanpa tablet dan
 * tanpa gerbang fisik. Pembacaan byte sungguhan (port serial / USB) adalah
 * **Fase 3** (implementasi I/O) — kelas ini tidak tahu apa pun soal port.
 *
 * ⚠️ [GateBarrierProtocol] **tidak diubah** (dikunci guardrail checksum
 * `SharedCodeIntegrityTest`). Kelas ini **memakai** protocol itu, tidak
 * menyalin format perintah.
 */
object SerialBarrierChannel {

    /** Aksi yang bisa diminta ke controller gerbang. */
    enum class Action {
        /** Buka relay channel — `*OUT{n}ON#`. */
        OPEN,

        /** Tutup relay channel — `*OUT{n}OFF#`. */
        CLOSE,

        /** Trigger — `*TRIG{n}#`. ⭐ makna listriknya belum terdokumentasi ⇒ dipakai hati-hati. */
        TRIGGER,
    }

    /**
     * Hasil pemecahan respons dari buffer.
     *
     * @param response respons yang sudah dinormalisasi, atau `null` kalau
     *   buffer belum memuat terminator baris (perlu menunggu byte lagi)
     * @param remainder sisa buffer setelah respons diambil
     */
    data class ResponseChunk(
        val response: String?,
        val remainder: String,
    )

    /**
     * ⭐ Bangun perintah untuk [action] pada [channel].
     *
     * Memakai [GateBarrierProtocol] apa adanya ⇒ format, rentang channel, dan
     * pesan error **identik** dengan protokol (tidak ada duplikasi aturan).
     *
     * @throws IllegalArgumentException kalau channel di luar 1..4
     */
    fun commandFor(action: Action, channel: Int = 1): String = when (action) {
        Action.OPEN -> GateBarrierProtocol.openCommand(channel)
        Action.CLOSE -> GateBarrierProtocol.closeCommand(channel)
        Action.TRIGGER -> GateBarrierProtocol.triggerCommand(channel)
    }

    /**
     * ⭐ Ambil satu respons dari [buffer].
     *
     * Aturan:
     * · terminator baris = `\r` atau `\n` (perangkat bisa kirim `\r\n`);
     * · kalau buffer **belum** ada terminator ⇒ `response = null` dan buffer
     *   dikembalikan utuh (menunggu byte berikutnya);
     * · sisanya dikembalikan di [ResponseChunk.remainder] supaya tidak
     *   hilang (mis. dua respons arrive dalam satu baca).
     */
    fun takeResponse(buffer: String): ResponseChunk {
        val idx = buffer.indexOfFirst { it == '\r' || it == '\n' }
        if (idx < 0) return ResponseChunk(response = null, remainder = buffer)

        val response = normalize(buffer.substring(0, idx))
        var rest = buffer.substring(idx + 1)
        // buang terminator kedua yang langsung menyusul (mis. "\r\n")
        if (rest.startsWith("\r") || rest.startsWith("\n")) rest = rest.substring(1)
        return ResponseChunk(response = response, remainder = rest)
    }

    /**
     * ⭐ Normalisasi respons: pangkas spasi/line-ending, ubah ke huruf besar.
     *
     *null ⇒ `null` (tidak ada respons).
     */
    fun normalize(raw: String?): String? = raw?.trim()?.uppercase()

    /**
     * ⭐ Apakah respons berarti operasi BERHASIL?
     *
     * Delegasi ke [GateBarrierProtocol.isSuccess] ⇒ daftar respons yang
     * dianggap sah hanya satu sumber kebenaran (`OUTPUT ON OK`,
     * `OUTPUT OFF OK`, `TRIGGER OK`).
     */
    fun isSuccess(response: String?): Boolean = GateBarrierProtocol.isSuccess(normalize(response))
}
