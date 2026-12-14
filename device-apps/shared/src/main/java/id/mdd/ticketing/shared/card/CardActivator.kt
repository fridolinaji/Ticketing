package id.mdd.ticketing.shared.card

/**
 * ⭐⭐⭐ Aktivasi kartu — "binding kartu ke produk".
 *
 * ⭐ Registrasi kartu di vendor punya dua bagian:
 *  1. **Sisi kartu** — baca UID, kunci kartu ke produk.
 *     API vendor: `mddTicketingActivate()` (binding kartu ke produk).
 *  2. **Sisi server** — daftarkan kartu ke ledger (`POST /loket/api/card/register`).
 *
 * ⭐ Interface ini hanya **bagian 1**; bagian 2 diurus repository
 * (HTTP), supaya layer ini tetap murni dan bisa diuji tanpa jaringan.
 *
 * ⭐⭐ URUTAN WAJIB: kartu dulu, server susul — sama seperti top-up.
 * Kalau aktivasi kartu gagal ⇒ jangan daftarkan ke server.
 */
interface CardActivator {

    /**
     * Aktifkan/binding kartu ke produk.
     *
     * @return true kalau kartu berhasil diaktifkan.
     */
    fun activate(): Boolean

    /**
     * ⭐⭐⭐ Profil persona kartu hasil read-back dari kartu fisik.
     *
     * ⭐ Kenapa: server butuh `reg_db`/`card_type`/`card_expirity` supaya
     * proteksi expiry-nya aktif (`TopupService::assertUsable`).
     *
     * ⭐ Default `null` = tidak semua aktivator bisa membacanya (mis. yang
     * hanya menulis value block internal). Pemanggil wajib memperlakukan
     * `null` sebagai "profil tidak diketahui", **bukan** mengarang nilai.
     */
    fun readPersonaProfile(): PersonaProfile? = null
}
