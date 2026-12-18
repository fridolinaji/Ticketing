package id.mdd.ticketing.gate.domain

/**
 * ⭐⭐⭐ PEMBACA UID KARTU — satu-satunya operasi kartu di jalur Gate.
 *
 * ⭐ Arsitektur kartu token UID (K-C): kartu **tidak pernah ditulis**.
 * Device Gate hanya butuh **UID** sebagai kunci lookup di server.
 *
 * ⭐ Implementasi produksi: `CardService.detectCard(timeoutMs)` dari
 * `:bridge` — operasi `findCard` (anti-collision), **tanpa** autentikasi
 * sektor, **tanpa** aktivasi, **tanpa** write.
 *
 * ⭐ Sengaja interface kecil: kalau ada yang butuh menulis kartu, itu
 * **pelanggaran arsitektur** dan harus gagal compile di review.
 */
interface UidReader {
    /**
     * ⭐ Baca UID kartu yang sedang ditap (hex, uppercase).
     *
     * @throws Exception kalau kartu tidak terbaca / tidak ada.
     */
    fun detectUid(timeoutMs: Int): String
}
