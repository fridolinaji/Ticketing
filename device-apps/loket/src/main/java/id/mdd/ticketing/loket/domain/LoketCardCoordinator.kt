package id.mdd.ticketing.loket.domain

import id.mdd.ticketing.bridge.card.CardService
import android.util.Log
import id.mdd.ticketing.shared.card.CardActivator
import id.mdd.ticketing.shared.card.PersonaProfile
import id.mdd.ticketing.shared.api.TicketingCode
import id.mdd.ticketing.shared.card.CardException

/**
 * ⭐⭐⭐ ORKESTRATOR TOP-UP KARTU — LOKET.
 *
 * ⭐⭐⭐ URUTAN WAJIB (terverifikasi dari decompile vendor `2.0.54-D8-TKL`,
 * `Design-Trial-Kartu-End-to-End.md` §2.8 — BUKAN asumsi):
 *
 * ```
 * 1. Validasi kartu di server  → POST /topup-inquiry  → approval_code
 * 2. ⭐ TULIS VALUE BLOCK KARTU → mddTicketingBalanceTopupJNI()
 * 3. ⭐ KONFIRMASI KE SERVER    → POST /topup-confirm
 * ```
 *
 * ⭐ **KARTU DULU, SERVER SUSUL.** Kalau langkah 2 gagal ⇒ jangan panggil
 * langkah 3 (saldo server akan nambah padahal kartu tidak). Kalau langkah 3
 * gagal/offline ⇒ **saldo kartu tetap bertambah** ⇒ wajib ada jalur kirim
 * ulang (`device_sync_batches`) — persis pola vendor
 * (`SyncDataPrepaidTopupNotConfirm`).
 *
 * ⭐⭐ **Kartu = sumber kebenaran saldo.** Ledger server adalah cermin &
 * rekonsiliasi, bukan kebenaran. Maka begitu kartu berhasil ditulis,
 * pelanggan **sudah** punya saldo baru.
 *
 * ⚠️ Class ini **murni aside-effect pada CardService** (reader), tidak
 * menyentuh HTTP — pemanggil yang menangani sisi server.
 */
class LoketCardCoordinator(
    private val cardService: CardService,
    /**
     * ⭐ Aktivator kartu (binding kartu ke produk).
     *
     * Nullable supaya modul lain (mis. gate, atau tool CLI) bisa memakai
     * koordinator ini tanpa aktivator.
     */
    private val activator: CardActivator? = null,
    /**
     * ⭐⭐⭐ **FAIL-CLOSED** — apakah kunci perangkat sudah terverifikasi?
     *
     * ⭐ **Default = `{ false }` (menolak)** — kalau ada pemanggil baru
     * yang lupa meng-wire penjaga ini, loket akan **menolak** menulis kartu
     * (aman), bukan menimpa value block dengan kunci yang belum terbukti.
     *
     * Implementasi produksi: `DeviceKeyReadiness.isVerified` — true hanya
     * kalau parity device↔server terbukti (lihat `DeviceKeyReadiness`).
     *
     * ⚠️ **Pengecualian yang disengaja:** jalur **refund**
     * (`refundToCard` / `restoreAfterFailedDeduct`) **TIDAK** diblokir —
     * uang pelanggan tidak boleh tertahan karena penjaga ini gagal.
     */
    private val deviceReady: () -> Boolean = { false },
) {

    /** Hasil top-up kartu di loket. */
    data class TopUpOutcome(
        /** Saldo kartu setelah top-up. */
        val balance: Int,
        /** Counter anti-replay setelah top-up. */
        val counter: Int,
        /** UID kartu (hex). */
        val uidHex: String,
    )

    /**
     * ⭐⭐ Tulis saldo ke kartu fisik (value block).
     *
     * ⚠️ **Harus dipanggil SEBELUM** `POST /topup-confirm`.
     *
     * @param amount nominal yang dikreditkan (integer, TIDAK float).
     * @param timeoutMs timeout pencarian kartu.
     * @param expectedUidHex UID yang diharapkan (dari validasi server) —
     *   kalau kartu yang ditap berbeda, **ditolak sebelum menulis**
     *   (mencegah top-up salah kartu saat antrean).
     * @throws CardException kalau kartu tidak cocok / MAC invalid / tidak ditemukan.
     */
    fun writeTopUpToCard(
        amount: Int,
        timeoutMs: Int = 5000,
        expectedUidHex: String? = null,
    ): TopUpOutcome {
        require(amount > 0) { "Nominal top-up harus lebih dari 0, dapat $amount" }

        // ⭐⭐⭐ FAIL-CLOSED — kunci perangkat harus terverifikasi dulu.
        if (!deviceReady()) {
            throw CardException(
                TicketingCode.DEVICE_KEY_NOT_READY,
                "Kunci perangkat belum terverifikasi — top-up kartu ditolak.",
            )
        }

        val read = cardService.topUp(
            amount = amount,
            timeoutMs = timeoutMs,
            expectedUidHex = expectedUidHex,
        )

        return TopUpOutcome(
            balance = read.balance,
            counter = read.counter,
            uidHex = read.uidHex,
        )
    }

    /**
     * ⭐ Baca saldo kartu (untuk validasi sebelum inquiry).
     *
     * @param expectedUidHex UID yang diharapkan, kalau ada.
     */
    fun readCard(
        timeoutMs: Int = 5000,
        expectedUidHex: String? = null,
    ): CardService.CardRead = cardService.read(
        expectedUidHex = expectedUidHex,
        timeoutMs = timeoutMs,
    )

    /**
     * ⭐⭐⭐ Kembalikan saldo ke kartu (rollback / refund).
     *
     * ⚠️ Dipakai kalau potong di gate berhasil tapi palang GAGAL —
     * aturan B di `Design-Trial-Kartu-End-to-End.md` §1: refund harus
     * **langsung ke kartu**, bukan ke server, karena kartu = sumber
     * kebenaran saldo.
     */
    fun refundToCard(
        amount: Int,
        timeoutMs: Int = 5000,
        expectedUidHex: String? = null,
    ): TopUpOutcome {
        require(amount > 0) { "Nominal refund harus lebih dari 0, dapat $amount" }

        val read = cardService.topUp(
            amount = amount,
            timeoutMs = timeoutMs,
            expectedUidHex = expectedUidHex,
        )

        return TopUpOutcome(
            balance = read.balance,
            counter = read.counter,
            uidHex = read.uidHex,
        )
    }


    /**
     * ⭐⭐⭐ Registrasi kartu — BAGIAN KARTU dari alur registrasi.
     *
     * ⭐ Registrasi punya 2 bagian, dan **kartu harus lebih dulu**:
     *  1. **Sisi kartu (kelas ini):** baca UID → aktifkan/binding kartu
     *     ke produk (`mddTicketingActivate`).
     *  2. **Sisi server (repository):** `POST /loket/api/card/register`
     *     dengan `card_uid` + `card_number` → buat row `cards`.
     *
     * ⭐ Kalau bagian 1 gagal ⇒ **bagian 2 TIDAK boleh dipanggil**,
     * supaya tidak ada kartu terdaftar di server tanpa kartu aktif.
     *
     * @return identitas kartu hasil registrasi, atau `null` kalau gagal.
     */
    fun registerCard(
        timeoutMs: Int = 5000,
        cardNumber: String? = null,
    ): RegistrationOutcome? {
        // ⭐⭐⭐ FAIL-CLOSED — aktivasi kartu memakai hierarki kunci vendor,
        // jadi tanpa parity device↔server yang terbukti, kartu tidak boleh
        // diaktifkan (activate = binding kartu ke produk, sulit dibatalkan).
        if (!deviceReady()) {
            throw CardException(
                TicketingCode.DEVICE_KEY_NOT_READY,
                "Kunci perangkat belum terverifikasi — registrasi kartu ditolak.",
            )
        }

        // ⭐⭐⭐ URUTAN VENDOR (terbukti dari source vendor
        // `MifareTicketing.activateLibrary()`):
        // ```
        // findCard(5000, ...)          ← DETECT kartu (TANPA baca value block)
        // mddTicketingActivate(...)   ← AKTIVASI / binding kartu ke produk
        // mddTicketingValidateKeyJNI  ← validasi key hasil aktivasi
        // ```
        //
        // ⛔ VERSI SEBELUMNYA salah urutan: `cardService.read()` (verifikasi
        // MAC value block) dijalankan DULU. Kartu yang belum diaktivasi belum
        // punya value block valid ⇒ CRC/MAC gagal ⇒ "notif gagal" dan
        // aktivasi tidak pernah dijalankan (bukti operator 4 Des 2026).
        //
        // ⭐⭐⭐ ATOMIK: `detect` → `activate` → `read` dalam satu scope.
        //    Tanpa ini, poller (±400 ms) bisa menyela di tengah dan
        //    melepas kartu yang sedang diaktivasi (`dc_reset`) ⇒
        //    "notif gagal" + reader macet.
        return cardService.withExclusiveAccess {
            // 1) DETEKSI kartu — UID saja, tanpa auth & tanpa verifikasi MAC.
            val detectedUid = cardService.detectCard(timeoutMs = timeoutMs)

            // 2) Aktifkan / binding kartu ke produk.
            val activated = activator?.activate() ?: false
            if (!activated) {
                return@withExclusiveAccess null
            }

            // 3) Baru baca saldo (setelah aktivasi, value block sudah valid).
            //    Saldo authoritative tetap server; hasil baca hanya informatif.
            val balance = runCatching { cardService.read(timeoutMs = timeoutMs).balance }
                .getOrElse { 0 }

            // ⭐⭐⭐ PROFIL PERSONA — read-back dari kartu fisik.
            //
            // Server butuh `reg_db`/`card_type`/`card_expirity` supaya
            // proteksi expiry-nya aktif. Nilai diambil dari KARTU (bukan dari
            // memori app) ⇒ yang terkirim selalu mencerminkan kartu sebenarnya.
            //
            // ⚠️ Kegagalan baca TIDAK memblokir registrasi (kartu sudah aktif
            //    & valid) — kolom persona akan kosong, sama seperti sebelumnya.
            val persona = runCatching { activator?.readPersonaProfile() }.getOrNull()
            if (persona == null) {
                Log.w(TAG, "registrasi: profil persona tidak terbaca — kolom persona kosong")
            }

            RegistrationOutcome(
                cardUidHex = detectedUid,
                cardNumber = cardNumber.orEmpty(),
                balance = balance,
                persona = persona,
            )
        }
    }

    /** Hasil registrasi kartu (bagian kartu). */
    data class RegistrationOutcome(
        /** UID kartu (hex) — dikirim ke server saat mendaftarkan. */
        val cardUidHex: String,
        /** Nomor kartu (jika ada). */
        val cardNumber: String,
        /** Saldo kartu saat registrasi. */
        val balance: Int,
        /**
         * ⭐ Profil persona kartu hasil read-back (read-only dari kartu).
         * `null` kalau tidak terbaca ⇒ kolom persona di server tetap kosong.
         */
        val persona: PersonaProfile? = null,
    )

    /**
     * ⭐ Kembalikan saldo ke kartu setelah deduct gagal.
     *
     * Sama dengan [refundToCard] secarafisik, tapi dipisah supaya
     * pemanggil & log لأ.trace jelas mana yang refund Failure.
     */
    fun restoreAfterFailedDeduct(
        amount: Int,
        timeoutMs: Int = 5000,
        expectedUidHex: String? = null,
    ): TopUpOutcome = refundToCard(amount, timeoutMs, expectedUidHex)

    companion object {
        /** Tag log untuk koordinator kartu LOKET. */
        const val TAG = "LoketCardCoordinator"
    }
}
