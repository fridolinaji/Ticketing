package id.mdd.ticketing.gate.hardware

import java.util.IdentityHashMap

/**
 * ⭐⭐⭐ [AutoBarrierTransport] — transport gerbang yang **memilih sendiri**
 * kandidat yang bisa dipakai.
 *
 * ─────────────────────────────────────────────────────────────────────────
 * ⚠️ Kenapa kelas ini ada:
 *
 * Palang harus **bertahan dalam segala jenis kondisi** tanpa perlu teknisi
 * menjalankan script probe manual di tablet. Dunia nyata gerbang:
 * · kabel palangsometimes dicabut / dicolak ⇒ port mati
 * · controller relay **reboot** (listrik padam) ⇒ port diam
 * · tablet **sleep** ⇒ port tertutup
 * · USB-serial adapter **dicolak** ⇒ perangkat berbeda
 * · ada beberapa UART (`/dev/ttyS0..2`) ⇒ harus memilih yang benar
 *
 * Sifat kelas ini:
 * · **auto-discovery** — daftar kandidat dibuat saat runtime lewat [candidates]
 *   (supplier), bukan dari konfigurasi manual ⇒ **tidak perlu script**.
 * · **auto-select** — kandidat pertama yang **merespons** probe dipakai; sisanya
 *   dilewati. Kandidat aktif lalu di-cache (probe tidak diulang tiap tap).
 * · **auto-reconnect** — kandidat yang gagal (exception / respons null)
 *   langsung dibuang; percobaan berikutnya **memilih ulang** ⇒ pulih sendiri
 *   begitu perangkat kembali.
 * · **fail-closed** — tak ada kandidat yang merespons ⇒ `send()` = `null` ⇒
 *   palang tidak dibuka ⇒ coordinator melakukan rollback ke server.
 *
 * ⚠️ Probe default = perintah **tutup** relay (`*OUT{n}OFF#`): idempoten &
 * fail-safe (menutup relay yang kebuka lebih aman daripada membiarkannya
 * terbuka). Efek sampingnya: saat pemindaian, palang yang sedang terbuka
 * akan tertutup — itu perilaku yang disengaja (fail-closed).
 *
 * Kelas ini **murni** (tanpa I/O) ⇒ diuji penuh di JVM. Pembacaan byte
 * sungguhan ada di implementasi transport masing-masing kandidat (Fase 3).
 */
class AutoBarrierTransport(
    /**
     * ⭐ Supplier daftar kandidat transport (dihitung **saat runtime**).
     *
     * Sengaja `() -> List<...>` (bukan `List<...>`) ⇒ daftar kandidat
     * **tidak** diburu saat app start; baru diambil ketika benar-benar
     * dipakai. Efeknya: perangkat yang dicolak-colak bisa muncul tanpa
     * perlu restart app.
     */
    private val candidates: () -> List<BarrierTransport>,

    /** Channel relay yang dipakai untuk probe. */
    private val probeChannel: Int = 1,

    /**
     * ⭐ Cara memeriksa apakah sebuah kandidat **benar-benar** bisa dipakai.
     *
     * Default: kirim perintah tutup relay & cek respons `OUTPUT OFF OK`.
     */
    private val probe: (BarrierTransport) -> Boolean = { defaultProbe(it, probeChannel) },
) : BarrierTransport {

    /** Cuplikan status koneksi palang (untuk UI setup & log). */
    data class Status(
        /** Indeks kandidat aktif di daftar (null = belum ada yang aktif). */
        val activeIndex: Int?,
        /** Berapa kandidat yang diperiksa. */
        val candidateCount: Int,
        /** Pesan error terakhir (null = tidak ada masalah). */
        val lastError: String?,
        /** Epoch ms saat operasi terakhir sukses. */
        val lastSuccessAt: Long?,
    )

    @Volatile
    private var active: BarrierTransport? = null

    @Volatile
    private var activeIndex: Int? = null

    /** Berapa kandidat terakhir yang diperiksa. */
    @Volatile
    private var candidateCount: Int = 0

    /**
     * ⭐ Kandidat yang gagal ⇒ **didingkar cooldown** supaya tidak terus
     * dicoba (perangkat yang sama akan dicoba lagi setelah cooldown).
     *
     * Dipakai `IdentityHashMap` ⇒ bandingkan **identitas** objek, bukan
     * `equals` (dua transport berbeda bisa saja `equals`-nya sama).
     */
    private val failures = IdentityHashMap<BarrierTransport, Long>()

    /**
     * ⭐⭐⭐ Jumlah timeout **berturut-turut** per kandidat (30 Des 2026).
     *
     * Bug lama: begitu respons `null`, kandidat langsung di-`markFailed` +
     * `dropActive()` ⇒ percobaan berikutnya memilih ulang kandidat (port
     * baru) ⇒ papan relay tak pernah "dengar" perintah di port yang sama,
     * dan jawaban yang datang telat jadi terlantar.
     *
     * Fix: timeout **pertama** tetap memakai kandidat yang sama (port masih
     * hidup, reader thread masih menyalin balasan telat ke buffer) ⇒
     * percobaan berikutnya langsung menemukan jawabannya. Baru setelah
     * [MAX_CONSECUTIVE_TIMEOUTS] timeout berturut-turut kandidat dicoret dan
     * transport lain dicoba.
     */
    private val timeoutRuns = IdentityHashMap<BarrierTransport, Int>()

    /** Pesan error terakhir — dibaca UI & ditulis ke log. */
    @Volatile
    var lastError: String? = null
        private set

    /** Epoch ms operasi terakhir yang sukses. */
    @Volatile
    var lastSuccessAt: Long? = null
        private set

    /**
     * ⭐ Kirim perintah lewat kandidat yang sedang aktif.
     *
     * Alur:
     *  1. belum ada kandidat aktif ⇒ **pilih** (probe semua kandidat).
     *  2. kirim perintah ke kandidat aktif.
     *  3. kandidat gagal (exception / respons null) ⇒ **buang** kandidat itu
     *     dan coba kandidat lain pada percobaan berikutnya.
     *
     * @return respons mentah, atau `null` kalau gagal (fail-closed).
     */
    override fun send(command: String): String? {
        val winner = active ?: select()
        if (winner == null) return null

        val respons = try {
            winner.send(command)
        } catch (t: Throwable) {
            lastError = "Transport palang gagal: ${t.javaClass.simpleName}: ${t.message}"
            markFailed(winner)
            dropActive()
            return null
        }

        if (respons == null) {
            // ⭐⭐⭐ Timeout (30 Des 2026): JANGAN langsung coret kandidat.
            //
            // Port masih hidup + reader thread masih berjalan ⇒ balasan yang
            // datang telat tetap masuk buffer ⇒ percobaan berikutnya
            // langsung menemukannya (board lambat tetap bisa buka palang).
            //
            // Baru setelah beberapa timeout berturut-turut kandidat dicoret
            // dan transport lain dicoba.
            val jumlah = (timeoutRuns[winner] ?: 0) + 1
            timeoutRuns[winner] = jumlah
            if (jumlah >= MAX_CONSECUTIVE_TIMEOUTS) {
                lastError = "Gerbang tidak menjawab perintah \"$command\" " +
                    "(${jumlah}x berturut-turut) — kandidat dicoret"
                markFailed(winner)
                dropActive()
            } else {
                lastError = "Gerbang tidak menjawab perintah \"$command\" " +
                    "($jumlah) — menunggu balasan, kandidat dipertahankan"
            }
            return null
        }

        // ⭐ Respons diterima ⇒ reset counter timeout kandidat ini.
        timeoutRuns.remove(winner)

        lastSuccessAt = System.currentTimeMillis()
        return respons
    }

    /**
     * ⭐ Status koneksi palang saat ini.
     */
    fun status(): Status {
        return Status(
            activeIndex = activeIndex,
            candidateCount = candidateCount,
            lastError = lastError,
            lastSuccessAt = lastSuccessAt,
        )
    }

    /** Buang kandidat aktif ⇒ berikutnya akan dipilih ulang. */
    private fun dropActive() {
        active = null
        activeIndex = null
    }

    /**
     * ⭐ Pilih kandidat pertama yang merespons probe.
     *
     * @return kandidat aktif, atau `null` kalau tidak ada yang merespons
     *   (fail-closed).
     */
    private fun select(): BarrierTransport? {
        val daftar = try {
            candidates()
        } catch (t: Throwable) {
            lastError = "Gagal membaca daftar kandidat transport: ${t.javaClass.simpleName}"
            emptyList()
        }

        candidateCount = daftar.size

        for (index in daftar.indices) {
            val kandidat = daftar[index]
            // Kandidat yang bar saja gagal ⇒ didingkar cooldown supaya tidak
            // dicoba berulang (perangkat yang sama akan dicoba lagi setelah
            // cooldown berakhir).
            if (isCoolingDown(kandidat)) continue

            val bisa = try {
                probe(kandidat)
            } catch (t: Throwable) {
                false
            }
            if (bisa) {
                active = kandidat
                activeIndex = index
                lastError = null
                return kandidat
            }
            markFailed(kandidat)
        }

        lastError = "Tidak ada kandidat transport palang yang merespons (${daftar.size} kandidat diperiksa)"
        return null
    }

    /** Tandai kandidat sebagai gagal (masuk cooldown). */
    private fun markFailed(kandidat: BarrierTransport) {
        failures[kandidat] = System.currentTimeMillis()
    }

    /** Apakah kandidat masih dalam cooldown? */
    private fun isCoolingDown(kandidat: BarrierTransport): Boolean {
        val sejak = failures[kandidat] ?: return false
        return System.currentTimeMillis() - sejak < RETRY_COOLDOWN_MS
    }

    companion object {
        /**
         * ⭐ Berapa lama kandidat yang gagal didingkar sebelum dicoba lagi.
         *
         * 30 detik: cukup untuk mencakup "controller reboot" & "tablet
         * wake up", tanpa membuat operator menunggu terlalu lama.
         */
        const val RETRY_COOLDOWN_MS = 30_000L

        /**
         * ⭐⭐⭐ Berapa timeout berturut-turut sebelum kandidat palang dicoret
         * (30 Des 2026).
         *
         * 2: timeout pertama **pertahankan** kandidat (port masih hidup,
         * reader thread masih menyalin balasan telat ke buffer) ⇒ percobaan
         * berikutnya di transport yang sama bisa menemukan jawabannya.
         * Timeout kedua = kandidat benar-benar tidak responsif ⇒ coret &
         * coba kandidat lain.
         */
        const val MAX_CONSECUTIVE_TIMEOUTS = 2

        /**
         * ⭐ Probe default: kirim perintah **tutup** relay & cek responsnya.
         *
         * Dipakai perintah tutup (bukan buka) karena:
         * · idempoten & fail-safe — menutup relay lebih aman daripada
         *   membiarkannya terbuka,
         * · efeknya ke pelanggan paling kecil (palang yang kebuka akan tertutup,
         *   tapi tidak ada pelanggan yang bisa masuk tanpa otorisasi).
         */
        fun defaultProbe(transport: BarrierTransport, channel: Int = 1): Boolean {
            val perintah = GateBarrierProtocol.closeCommand(channel)
            val respons = transport.send(perintah)
            // ⭐⭐⭐ 30 Des 2026 — pakai `matchesCommand` (bukan `isSuccess`).
            //
            // Bug lama: `isSuccess` mengira responsnya `OUTPUT OFF OK`, padahal
            // board ASLI membalas `*out1offok#` ⇒ probe SELALU gagal ⇒ tak
            // ada kandidat terpilih ⇒ palang tak pernah terbuka.
            return GateBarrierProtocol.matchesCommand(respons, perintah)
        }
    }
}
