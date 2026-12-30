package id.mdd.ticketing.gate.hardware

/**
 * ⭐⭐⭐ TRANSPORT PALANG **TERIKAT CHANNEL** (30 Des 2026).
 *
 * ⭐ Latar belakang (bukti dari DEX vendor `co.id.mdd.gatep18q`):
 * channel palang P18Q adalah **preference operator** (`GATE_INTERFACE_OUT`,
 * di-bind ke Spinner `spGateOutputChannel`) — bukan angka tetap.
 * App yang hardcode channel 1 **tidak akan pernah** membuka palang di
 * perangkat yang disetel ke channel 2/3.
 *
 * ⇒ Wrapper ini **mengganti nomor channel** di dalam perintah dengan
 *   channel miliknya sendiri, sehingga:
 *   · probe (yang selalu dibuat dengan channel 1) ikut memakai channel
 *     kandidat yang sedang diuji, dan
 *   · perintah buka/tutup dari controller otomatis memakai channel yang
 *     **terbukti** hidup.
 *
 * ⭐ Fail-closed: kalau tidak ada kandidat yang merespons ⇒ palang tidak
 *   dibuka (tidak ada fallback diam-diam ke channel lain).
 */
class ChannelBoundTransport(
    /** ⭐ Transport sebenarnya (serial / tcp). */
    val inner: BarrierTransport,
    /** ⭐ Channel relay milik kandidat ini. */
    val channel: Int,
) : BarrierTransport, ProbeableBarrierTransport {

    /** ⭐ Port device node (diagnostik) — `null` kalau bukan transport serial. */
    val port: String? get() = (inner as? SerialBarrierTransport)?.port

    /** ⭐ Baud rate (diagnostik). */
    val baud: Int? get() = (inner as? SerialBarrierTransport)?.baudRate

    override fun send(command: String): String? = inner.send(rewrite(command, channel))

    override fun probe(command: String): String? {
        val rewritten = rewrite(command, channel)
        return if (inner is ProbeableBarrierTransport) inner.probe(rewritten) else inner.send(rewritten)
    }

    override fun toString(): String = "ChannelBoundTransport(port=$port, baud=$baud, ch=$channel)"

    companion object {
        /** ⭐ Pola perintah: `*OUT<n>ON#` / `*OUT<n>OFF#` / `*TRIG<n>#`. */
        private val CHANNEL_PATTERN = Regex("""(\*OUT|\*TRIG)\d+""")

        /**
         * ⭐ Ganti nomor channel di dalam perintah (tidak menyentuh lain).
         *
         * Contoh: `*OUT1ON#` + channel 2 ⇒ `*OUT2ON#`.
         */
        fun rewrite(command: String, channel: Int): String =
            CHANNEL_PATTERN.replace(command) { m -> m.groupValues[1] + channel }
    }
}
