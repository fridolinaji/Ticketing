package id.mdd.ticketing.shared.card

/**
 * ⭐⭐⭐ READER YANG **BISA DI-PROBE** — kemampuan/transparansi.
 *
 * 28 Des 2026 (Aji): "kenapa reader-nya di-hardcode? bikin fleksibel, dinamis
 * sesuai device yang dipakai".
 *
 * ⭐ Arsitektur **kartu token UID (K-C)**: kartu **tidak pernah ditulis**;
 * satu-satunya operasi kartu = **baca UID**. Maka satu-satunya hal yang perlu
 * di-*transport* adalah pembacaan UID ⇒ cukup satu **rantai transport** yang
 * mencoba kandidat reader berurutan.
 */
interface ProbeableCardReader : CardReader {

    /** ⭐ Identifier transport — dipakai di log & diagnostik (mis. `DECARD_USB`). */
    val id: String

    /**
     * ⭐ Apakah transport ini **tersedia** di perangkat ini?
     *
     * Contoh: `DECARD_USB` tersedia kalau reader USB ter-enumerate **dan**
     * izin USB sudah diberikan; `NFC_BUILTIN` tersedia kalau ROM mendukung
     * `enableReaderMode` untuk MIFARE Classic.
     */
    fun isAvailable(): Boolean

    /** ⭐ Deskripsi singkat untuk diagnostik (tanpa data sensitif). */
    fun describe(): String
}

/**
 * ⭐⭐⭐ PEMBACA KARTU DINAMIS — mencoba kandidat reader berurutan.
 *
 * ⭐ Kenapa bukan hardcode:
 * APK Gate/Loket lama hanya bisa baca lewat reader DECARD USB `257B:A001`.
 * Perangkat Gate klien diklaim punya **reader built-in** ⇒ asumsi itu
 * membuat "Kartu tidak ditemukan" selamanya.
 *
 * ⭐ Kontrak:
 *  - Kandidat **tidak tersedia** ⇒ dilewati (tidak dicoba).
 *  - Kandidat **tersedia tapi kartu tidak terbaca** ⇒ mencoba kandidat berikutnya.
 *  - **Tidak ada kandidat tersedia** ⇒ error **jujur** yang menyebut apa saja
 *    yang sudah dicek — **bukan** "Kartu tidak ditemukan" (itu menyesatkan:
 *    teknisi mengira kartunya salah, padahal perangkatnya yang bermasalah).
 *  - Operasi **tulis** ditolak eksplisit — arsitektur UID-token tidak menulis
 *    kartu sama sekali.
 */
class CompositeCardReader(
    private val candidates: List<ProbeableCardReader>,
) : ProbeableCardReader {

    override val id: String = "COMPOSITE"

    /** ⭐ Transport yang terakhir berhasil membaca UID (untuk diagnostik). */
    @Volatile
    var activeTransportId: String? = null
        private set

    /** Reader yang terakhir mengembalikan handle — dipakai untuk operasi lanjutan. */
    @Volatile
    private var lastReader: ProbeableCardReader? = null

    override fun isAvailable(): Boolean = candidates.any { it.isAvailable() }

    override fun describe(): String = buildString {
        append("transport: ")
        if (candidates.isEmpty()) {
            append("(tidak ada kandidat)")
            return@buildString
        }
        append(
            candidates.joinToString(" | ") { c ->
                val status = if (c.isAvailable()) "aktif" else "tidak aktif"
                "${c.id}=$status"
            },
        )
        activeTransportId?.let { append(" | dipakai: $it") }
    }

    override fun findCard(timeoutMs: Int): CardHandle? {
        val available = candidates.filter { it.isAvailable() }

        if (available.isEmpty()) {
            // ⭐ Error jujur: sebut kandidat yang sudah dicek.
            throw CardException.readerNotReady(unavailableMessage())
        }

        // ⭐ Budget dibagi antar kandidat supaya total tidak melebihi deadline.
        val perCandidate = (timeoutMs / available.size).coerceAtLeast(500)

        for (reader in available) {
            val handle = try {
                reader.findCard(perCandidate)
            } catch (e: CardException) {
                // ⭐ Satu transport gagal ⇒ coba yang lain (reader mungkin berbeda).
                null
            } ?: continue
            lastReader = reader
            activeTransportId = reader.id
            return handle
        }

        // Semua kandidat tersedia tapi tidak ada kartu ⇒ null (session ubah jadi notFound).
        return null
    }

    /** ⭐ Pesan jujur saat tidak ada transport yang bisa dipakai. */
    fun unavailableMessage(): String = buildString {
        append("Reader tidak tersedia di perangkat ini — yang sudah dicek: ")
        append(
            if (candidates.isEmpty()) {
                "(tidak ada reader terdaftar)"
            } else {
                candidates.joinToString(", ") { c ->
                    val status = if (c.isAvailable()) "tersedia tapi kartu tidak terbaca" else "tidak tersedia"
                    "${c.id}: $status"
                }
            },
        )
        append(". Hubungi teknisi — bukan masalah kartu.")
    }

    // ── operasi lanjutan: delegasi ke reader yang terakhir dipakai ──────

    private fun requireReader(): ProbeableCardReader =
        lastReader ?: throw CardException.readerNotReady("Belum ada kartu yang terbaca.")

    override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean =
        requireReader().authenticate(handle, sector, key)

    override fun readBlock(handle: CardHandle, block: Int): ByteArray =
        requireReader().readBlock(handle, block)

    /**
     * ⭐ Tulis kartu **tidak didukung** — arsitektur UID-token (K-C).
     *
     * Menulis value block berarti kembali ke model "saldo di kartu", yang
     * sudah diputuskan untuk ditinggalkan.
     */
    override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean =
        throw UnsupportedOperationException(
            "Arsitektur kartu token UID: aplikasi tidak menulis kartu.",
        )

    override fun isPresent(handle: CardHandle): Boolean =
        lastReader?.isPresent(handle) ?: false

    override fun release(handle: CardHandle) {
        lastReader?.release(handle)
    }

    override fun <T> withExclusiveAccess(block: () -> T): T {
        val reader = lastReader ?: candidates.firstOrNull { it.isAvailable() }
        return reader?.withExclusiveAccess(block) ?: block()
    }
}
