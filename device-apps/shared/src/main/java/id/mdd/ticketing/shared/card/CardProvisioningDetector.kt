package id.mdd.ticketing.shared.card

/**
 * ⭐⭐⭐ STATE PROVISIONING KARTU — hasil deteksi otomatis dari kartu fisik.
 *
 * ⭐⭐⭐ KENAPA ADA INI
 * --------------------
 * Dunia kartu kita sebenarnya cuma punya **satu jenis kartu** (kartu venue)
 * + **satu proses stok** (provisioning). Kartu "stock" = kartu venue yang
 * belum diprovisioning.
 *
 * Contoh nyata (15 Des 2026, dump 64 blok + probe live di tablet):
 * | Kartu         | B04 (16 byte)                | Fingerprint B04 |
 * |:--------------|:-----------------------------|:----------------|
 * | `54082C39`     | ASCII `"GUEST1764110978\0"`   | `595687`        |
 * | `CBD9049F`     | 16 byte nol                   | `374708`        |
 * | `AB02DF9E`     | 16 byte nol                   | `374708`        |
 * | `0B55F49F`     | 16 byte nol                   | `374708`        |
 *
 * Setelah diprovisioning, kartu stock **tidak bisa dibedakan** dari kartu
 * venue ⇒ alur persona/registrasi/top-up/laporan **identik**. Karena itu
 * sistem TIDAK boleh meminta operator memilih "tipe kartu".
 *
 * ⭐⭐⭐ ATURAN DETEKSI (sumber kebenaran = bukti fisik)
 * ------------------------------------------------------
 * Penanda tunggal: **kunci kerja yang dilaporkan native**
 * (`mddTicketingActivate` — read-only: baca blok 4 + blok 2).
 *
 * | sidik jari kunci kerja | arti                                   |
 * |:-----------------------|:---------------------------------------|
 * | `374708` (16 byte nol) | kartu **belum** ter-provisioning (STOCK) |
 * | `7FD365` (venue)       | sudah ter-provisioning                 |
 * | `CD5ADB` (master)      | sudah ter-provisioning                 |
 *
 * ⚠️ **JANGAN pakai `mddTicketingValidateKeyJNI` (`keyValidated`) sebagai
 * pembeda stock/venue.** Bukti live di tablet (15 Des 2026):
 *  - kartu **venue** `54082C39` → `ValidateKey -> false`, **TETAPI** re-persona
 *    native **berhasil** (`err=0x9000`) dan top-up **berhasil 2×**
 *  - master `CB77F59F` → `ValidateKey -> false`, native top-up **berhasil**
 *  - kartu **stock** `CBD9049F` → `ValidateKey -> false`
 * ⇒ `ValidateKey == false` **tidak** berarti kartu stock.
 *
 * ⚠️ **JANGAN bandingkan sidik jari kartu dengan sidik jari key venue** untuk
 * menyimpulkan "STOCK". Master card (`CD5ADB`) sudah ter-provisioning tetapi
 * sidik jarinya ≠ venue (`7FD365`) ⇒ aturan itu salah klasifikasi master.
 *
 * `card_type` di database **TIDAK** boleh jadi pembeda stock/venue.
 * Bukti: `54082C39` berawal venue tetapi `cards.card_type = 3`;
 * kartu stock `CBD9049F` punya `card_type` native `0001`.
 */
enum class CardProvisioningState {
    /**
     * ⭐ Kartu sudah ter-provisioning **dan** persona-nya masih valid.
     * Tidak ada yang perlu ditulis. Lanjut registrasi (bila belum terdaftar)
     * atau langsung top-up.
     */
    SIAP,

    /**
     * ⭐ Kartu sudah ter-provisioning, tetapi persona kosong / kedaluwarsa /
     * tidak terbaca ⇒ perlu **re-persona** (native `mddTicketingSetPerso`).
     *
     * Bukti re-persona native berhasil dari tablet (14 Des 2026, `54082C39`):
     * `mddTicketingSetPerso` → `err=0x9000`, read-back `reg_db=1797235178000000`,
     * tipe `0003`, expiry `2027-12-14`; dump 64 blok: hanya B06+B08 berubah.
     */
    PERSONA_ULANG,

    /**
     * ⭐ Kartu **belum** ter-provisioning (kartu stock).
     *
     * Bukti live (tablet, kartu `CBD9049F`, 15 Des 2026):
     *  - `mddTicketingActivate -> true err=0x9000` (native **bisa** autentikasi)
     *  - sidik jari kunci kerja = `374708` (16 nol ⇒ slot kunci kosong)
     *  - `mddTicketingSetCardType(2)` → `ok=false out=20481` (0x5001)
     *  - `mddTicketingSetPerso` → `ok=false out=20481` (0x5001)
     *  - tulis langsung (`dc_write_hex`) → `FFFF` (ditolak)
     * ⇒ Stock **wajib** provisioning dulu (tulis working key), lalu persona.
     *
     * Harus lewat **mode STOK** (batch provisioning) — BUKAN di kasir.
     * Provisioning bersifat permanen ⇒ tidak boleh terjadi di depan pelanggan.
     */
    STOCK,

    /**
     * ⭐ Gagal dideteksi (kartu tidak terbaca / error native).
     *
     * Fail-closed: tidak ada write apa pun, tidak ada request ke server.
     */
    GAGAL,
}

/**
 * ⭐⭐⭐ DETECTOR STATE PROVISIONING — fungsi murni, tanpa native, tanpa I/O.
 *
 * ⭐️ Dipisah dari native supaya bisa diuji penuh di JVM (tanpa tablet).
 * Native hanya menyediakan **bukti**; keputusan ada di sini.
 */
object CardProvisioningDetector {

    /**
     * ⭐ Panjang kunci kerja vendor (16 byte / 32 hex).
     *
     * Kontrak native (`mddTicketingValidateKey` @0x2ecc, arm64):
     * `mov w1, #0x10` ⇒ 16 byte. Lihat `VendorWorkingKeyContractTest`.
     */
    const val WORKING_KEY_LEN = 16

    /**
     * ⭐⭐⭐ Sidik jari (SHA-256 6 hex) dari **16 byte NOL**.
     *
     * Ini penanda tunggal "kartu belum ter-provisioning": native melaporkan
     * slot kunci kerja kartu, dan pada kartu stock slot itu masih kosong.
     *
     * Bukti (live di tablet + dump 64 blok, 15 Des 2026):
     *  - `CBD9049F` (stock)  → `374708`
     *  - `AB02DF9E` (stock)  → `374708`
     *  - `0B55F49F` (stock)  → `374708`
     *  - `54082C39` (venue)  → `7FD365`
     *  - `CB77F59F` (master) → `CD5ADB`
     */
    const val FINGERPRINT_BLANK_WORKING_KEY = "374708"

    /**
     * ⭐ Deteksi state dari bukti fisik.
     *
     * @param workingKeyFingerprint sidik jari kunci kerja kartu (6 hex),
     *   `null` = tidak terbaca.
     * @param persona profil persona hasil read-back native, `null` = tidak
     *   terbaca / tidak ada.
     * @param nowEpochSec waktu sekarang (detik sejak epoch) untuk menilai
     *   kedaluwarsa persona.
     * @return state + alasan singkat (untuk log & pesan UI).
     */
    fun detect(
        workingKeyFingerprint: String?,
        persona: PersonaProfile?,
        nowEpochSec: Long,
    ): Detection {
        if (workingKeyFingerprint == null) {
            return Detection(CardProvisioningState.GAGAL, "kunci kartu tidak terbaca")
        }

        // ── Kasus 1: slot kunci kerja masih kosong ⇒ kartu stock ────────
        if (workingKeyFingerprint.equals(
                FINGERPRINT_BLANK_WORKING_KEY,
                ignoreCase = true,
            )
        ) {
            return Detection(
                CardProvisioningState.STOCK,
                "kunci kerja kartu kosong (sidik jari $workingKeyFingerprint) — " +
                    "belum diprovisioning",
            )
        }

        // ── Kasus 2: sudah ter-provisioning ⇒ PersonaProfile yang menentukan ─
        if (persona == null) {
            return Detection(
                CardProvisioningState.PERSONA_ULANG,
                "persona tidak terbaca — perlu re-persona",
            )
        }
        if (persona.regDb.isBlank()) {
            return Detection(
                CardProvisioningState.PERSONA_ULANG,
                "persona kosong — perlu re-persona",
            )
        }
        // ⭐ Persona kedaluwarsa ⇒ re-persona (bukan gagal).
        if (persona.cardExpiry in 1..nowEpochSec) {
            return Detection(
                CardProvisioningState.PERSONA_ULANG,
                "persona kedaluwarsa (exp ${persona.cardExpiry} <= now $nowEpochSec) — perlu re-persona",
            )
        }
        return Detection(
            CardProvisioningState.SIAP,
            "persona valid (exp ${persona.cardExpiry})",
        )
    }

    /**
     * ⭐ Deteksi dari sidik jari kunci kerja saja (tanpa persona).
     *
     * Dipakai saat persona belum bisa dibaca (mis. `mddTicketingCardInfoJNI`
     * gagal pada kartu stock — kartu stock memang belum punya persona).
     *
     * ⚠️ Aturannya **hanya** "kosong ⇒ STOCK"; sidik jari ≠ venue **TIDAK**
     * berarti stock (master card punya sidik jari sendiri).
     *
     * @param workingKeyFingerprint sidik jari kunci kerja kartu, `null` = tidak terbaca.
     */
    fun detectByFingerprint(workingKeyFingerprint: String?): Detection {
        if (workingKeyFingerprint == null) {
            return Detection(CardProvisioningState.GAGAL, "kunci kartu tidak terbaca")
        }
        return if (workingKeyFingerprint.equals(
                FINGERPRINT_BLANK_WORKING_KEY,
                ignoreCase = true,
            )
        ) {
            Detection(
                CardProvisioningState.STOCK,
                "kunci kerja kartu kosong (sidik jari $workingKeyFingerprint) — belum diprovisioning",
            )
        } else {
            Detection(
                CardProvisioningState.PERSONA_ULANG,
                "kartu ter-provisioning (sidik jari $workingKeyFingerprint) — persona perlu diperiksa",
            )
        }
    }

    /**
     * ⭐ Hasil deteksi: state + alasan (alasannya tampil ke user dalam
     * bahasa yang jelas, bukan kode internal).
     */
    data class Detection(
        val state: CardProvisioningState,
        val reason: String,
    ) {
        /** True ⇒ butuh interaksi tambahan (re-persona atau provisioning). */
        val needsWork: Boolean
            get() = state == CardProvisioningState.PERSONA_ULANG ||
                state == CardProvisioningState.STOCK

        /** True ⇒ boleh melanjutkan registrasi (kartu siap dipakai). */
        val readyForRegistration: Boolean
            get() = state == CardProvisioningState.SIAP
    }
}
