package id.mdd.ticketing.loket.domain

import android.util.Log
import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.shared.api.TicketingCode
import id.mdd.ticketing.shared.card.CardException

/**
 * ⭐⭐⭐ ORKESTRATOR KARTU — LOKET (ARSITEKTUR KARTU TOKEN UID).
 *
 * ⭐⭐⭐ KARTU **TIDAK PERNAH DITULIS**.
 *
 * ```
 * Registrasi : baca UID → daftar ke server (persona diisi server)
 * Top-up     : inquiry → confirm ke server (TIDAK ada tulis kartu)
 * ```
 *
 * ⭐ Kenapa berubah:
 *  - Saldo, top-up, deduct, histori, expiry, status kartu ⇒ **server**.
 *  - Kartu hanya **token identitas pasif** (UID).
 *  - Tidak ada `writeTopUpToCard`, tidak ada value-block increment,
 *    tidak ada refund ke kartu.
 *
 * ⭐ Konsekuensi penting:
 *  - Refund / rollback ⇒ **kembali ke server**, bukan ke kartu.
 *  - `card_expirity`, `card_type`, `reg_db` ⇒ diisi **server** saat
 *    registrasi (lihat `CardRegistrationService` backend).
 *  - Persona **tidak lagi** dibaca dari kartu.
 *
 * ⚠️ Class ini murni aside-effect pada [CardService] (reader) — tidak
 *   menyentuh HTTP; pemanggil yang menangani sisi server.
 */
class LoketCardCoordinator(
    private val cardService: CardService,
    /**
     * ⭐⭐⭐ **FAIL-CLOSED** — apakah kunci perangkat sudah terverifikasi?
     *
     * ⭐ **Default = `{ false }` (menolak)** — pemanggil baru yang lupa
     * meng-wire penjaga ini akan **menolak** (aman), bukan membuka akses.
     *
     * Implementasi produksi: `DeviceKeyReadiness.isVerified` — true hanya
     * kalau parity device↔server terbukti.
     */
    private val deviceReady: () -> Boolean = { false },
) {

    /**
     * ⭐⭐⭐ Registrasi kartu — BAGIAN KARTU dari alur registrasi.
     *
     * ⭐ Registrasi punya 2 bagian:
     *  1. **Sisi kartu (kelas ini):** baca UID saja. **TIDAK** aktivasi,
     *     **TIDAK** baca persona, **TIDAK** tulis apa pun.
     *  2. **Sisi server (repository):** `POST /loket/api/card/register`
     *     dengan `card_uid` + `card_number` → buat row `cards`.
     *
     * ⭐ Kalau bagian 1 gagal ⇒ **bagian 2 TIDAK boleh dipanggil**, supaya
     * tidak ada kartu terdaftar di server tanpa kartu yang terbaca.
     *
     * @return identitas kartu hasil registrasi, atau `null` kalau gagal.
     */
    fun registerCard(
        timeoutMs: Int = 5000,
        cardNumber: String? = null,
        /**
         * ⭐⭐⭐ UID kartu yang **sudah pernah dibaca dari reader**.
         *
         * ⭐ **BUG LOKET 21 Des 2026 — "Kartu tidak ditemukan" (65488).**
         * Sebelumnya registrasi **selalu** membaca ulang kartu dari reader
         * (`detectCard` → `findCard`). Padahal:
         *  1. UID kartu **sudah** dibaca saat kasir tap (lihat
         *     `CardReaderPoller` → `onCard(uid, uid)`), dan
         *  2. begitu tap selesai, operator **melepas** kartu (poller pun
         *     menunggu kartu dicabut) ⇒ saat tombol "Daftarkan kartu ini"
         *     ditekan, **kartu sudah tidak ada di reader** ⇒ `findCard()`
         *     null ⇒ `CardException.notFound()` (65488).
         *
         * Bukti lapangan 21 Des 2026: kartu terbaca, tapi tekan
         * "Daftarkan" → "GAGAL — Kartu tidak ditemukan — Kode 65488",
         * dan request `card/register` **tidak pernah** terkirim.
         *
         * ⭐ Fill-closed tetap terjaga: UID yang dipakai tetap UID yang
         * **benar-benar dibaca dari kartu fisik** — hanya dibaca **satu
         * kali** (saat tap), bukan dua kali.
         *
         * ⭐ Kalau UID belum pernah diketahui (mis. nomor kartu **diketik**
         * manual, bukan ditap) ⇒ tetap harus baca kartu sekarang, supaya
         * tidak pernah mendaftarkan UID yang tidak berasal dari kartu
         * fisik.
         */
        knownUidHex: String? = null,
    ): RegistrationOutcome? {
        // ⭐⭐⭐ FAIL-CLOSED — tanpa parity device↔server yang terbukti,
        // kartu tidak boleh dipakai untuk mendaftarkan UID baru.
        if (!deviceReady()) {
            throw CardException(
                TicketingCode.DEVICE_KEY_NOT_READY,
                "Kunci perangkat belum terverifikasi — registrasi kartu ditolak.",
            )
        }

        // ⭐⭐⭐ UID SUDAH dibaca saat tap ⇒ **jangan** baca kartu lagi.
        //
        // Baca ulang = 2 sumber kebenaran untuk 1 kartu, dantha kartu
        // sudah dilepas operator ⇒ gagal 65488. Cukup pakai UID tap.
        val known = knownUidHex?.trim().orEmpty()
        if (known.isNotEmpty()) {
            return RegistrationOutcome(
                cardUidHex = known,
                cardNumber = cardNumber.orEmpty(),
                balance = 0,
            )
        }

        // ⭐⭐⭐ ATOMIK: `detect` dalam satu scope — tanpa ini, poller
        // (±400 ms) bisa menyela di tengah dan melepas kartu yang sedang
        // dibaca (`dc_reset`) ⇒ "notif gagal" + reader macet.
        return cardService.withExclusiveAccess {
            // 1) DETEKSI kartu — UID saja. Tanpa auth sektor, tanpa
            //    aktivasi value block, tanpa write.
            val detectedUid = cardService.detectCard(timeoutMs = timeoutMs)

            // 2) Saldo kartu TIDAK lagi dibaca (tidak ada value block
            //    yang otoritatif). Saldo berasal dari server.

            // 3) Persona TIDAK lagi dibaca dari kartu — server yang
            //    mengisi `reg_db` / `card_type` / `card_expirity`.
            RegistrationOutcome(
                cardUidHex = detectedUid,
                cardNumber = cardNumber.orEmpty(),
                balance = 0,
            )
        }
    }

    /** Hasil registrasi kartu (bagian kartu). */
    data class RegistrationOutcome(
        /** UID kartu (hex) — dikirim ke server saat mendaftarkan. */
        val cardUidHex: String,
        /** Nomor kartu (jika ada). */
        val cardNumber: String,
        /**
         * ⭐ Saldo kartu — **selalu 0** pada arsitektur kartu token UID.
         * Saldo otoritatif ada di server.
         */
        val balance: Int,
    )

    companion object {
        /** Tag log untuk koordinator kartu LOKET. */
        const val TAG = "LoketCardCoordinator"
    }
}
