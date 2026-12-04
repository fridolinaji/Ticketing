package id.mdd.ticketing.bridge.card

import id.mdd.ticketing.shared.card.CardActivator
import id.mdd.ticketing.shared.card.CardException
import id.mdd.ticketing.shared.card.CardKeys
import id.mdd.ticketing.shared.card.CardReader
import id.mdd.ticketing.shared.card.MifareCardSession
import id.mdd.ticketing.shared.card.MifareLayout
import id.mdd.ticketing.shared.card.ValueBlockActivator

/**
 * ⭐ F6.10 — Operasi kartu pada bridge.
 *
 * ⭐ **TIDAK menulis ulang logika kartu.** Semua aturan (value block, MAC/CRC,
 * counter anti-replay, read-after-write) tetap di
 * `shared/card/MifareCardSession` — file itu dipakai ulang **byte-per-byte**.
 *
 * Peran bridge hanya:
 *  1. Menentukan reader & kunci (dari key ceremony).
 *  2. Menyerahkan ke `MifareCardSession`.
 *  3. Memastikan UID kartu yang ditap **cocok** dengan yang diharapkan server
 *     (kartu orang lain yang tertukar tidak boleh diteruskan).
 */
class CardService(
    private val reader: CardReader,
    private val keys: CardKeys,
) {
    private val session = MifareCardSession(reader, keys)

    /**
     * ⭐⭐⭐ Aktivator kartu — JALUR INTERNAL (bukan vendor JNI).
     *
     * Menulis value block awal yang valid ke kartu yang masih kosong
     * (blok 12). Kartu yang MAC-nya sudah valid **tidak pernah** ditulis
     * ulang ⇒ kartu circulating yang sudah punya saldo tetap utuh.
     *
     * @see id.mdd.ticketing.shared.card.ValueBlockActivator
     */
    val activator: CardActivator = ValueBlockActivator(reader, keys)

    /** Hasil pembacaan kartu (ringkas, tanpa data sensitif lain). */
    data class CardRead(
        val uidHex: String,
        val balance: Int,
        val counter: Int,
    )

    /**
     * ⭐⭐⭐ Deteksi kartu tanpa membaca value block.
     *
     * Dipakai alur registrasi/aktivasi: kartu yang belum diaktivasi belum
     * punya MAC value block yang valid ⇒ `read()` akan gagal dengan CRC
     * error. Detect ini hanya mencari UID.
     *
     * @return UID kartu (hex)
     * @throws CardException kalau kartu tidak ditemukan
     */
    fun detectCard(timeoutMs: Int = 5000): String =
        session.detectCard(timeoutMs).uidHex()

    /**
     * ⭐⭐⭐ Jalankan rangkaian kartu sebagai SATU bagian atomik.
     *
     * ⛔ Tanpa ini, poller (±400 ms) bisa menyela di tengah rangkaian
     *    `detect` → `activate` → `read` dan melepas kartu yang sedang
     *    diaktivasi (`dc_reset`) ⇒ "notif gagal" + reader macet.
     */
    fun <T> withExclusiveAccess(block: () -> T): T = reader.withExclusiveAccess(block)

    /**
     * Baca saldo kartu.
     *
     * @param expectedUidHex UID yang diharapkan (dari server). Null = tanpa cek.
     * @throws CardException kalau kartu tidak cocok / MAC invalid / tidak ditemukan.
     */
    fun read(expectedUidHex: String? = null, timeoutMs: Int = 5000): CardRead {
        val balance = session.readBalance(timeoutMs)

        val actual = balance.handle.uidHex()

        if (expectedUidHex != null && !actual.equals(expectedUidHex.trim(), ignoreCase = true)) {
            throw CardException(
                CardException.WRONG_CARD_TYPE,
                "UID kartu tidak cocok (diharapkan $expectedUidHex, dibaca $actual)",
            )
        }

        return CardRead(
            uidHex = actual,
            balance = balance.balance,
            counter = balance.counter,
        )
    }

    /**
     * Top-up saldo (menulis value block + counter baru).
     *
     * @param amount Nominal (integer minor unit — TIDAK boleh float).
     * @param timeoutMs Timeout pencarian kartu.
     * @param block Blok target (default = value block utama). Dipakai untuk
     *   menulis ke gate block (13/14) saat top-up_balance.
     * @param expectedUidHex UID yang diharapkan. Kalau diberikan dan kartu yang
     *   ditap berbeda ⇒ **DITOLAK** sebelum menulis (mencegah top-up salah
     *   kartu saat antrean).
     * @throws CardException kalau kartu tidak cocok / MAC invalid / tidak ditemukan.
     */
    fun topUp(
        amount: Int,
        timeoutMs: Int = 5000,
        block: Int? = null,
        expectedUidHex: String? = null,
    ): CardRead {
        // ⭐⭐ BUG FIX (F8.2e) — cek UID **SEBELUM** menulis value block.
        //
        //   Versi lama menulis dulu (`session.topUp`) lalu baru memeriksa UID.
        //   Akibatnya: kalau kartu yang tertukar ter-tap, **saldo sudah
        //   tertulis di kartu yang salah** baru error dilempar — dan nilainya
        //   sudah hilang dari kartu yang benar. Dokumentasi method ini
        //   sudah promise "DITOLAK sebelum menulis", tapi kodenya tidak
        //  ielo. Sekarang tidak sesuai.
        //
        //   Perbaikan: baca kartu dulu (MAC tervalidasi), cocokkan UID,
        //   baru tulis. Dua kali baca, tapi biayanya kecil dibanding
        //   top-up salah kartu.
        if (expectedUidHex != null) {
            val before = session.readBalance(timeoutMs, block ?: MifareLayout.MAIN_VALUE_BLOCK)
            assertUidMatches(before.handle.uidHex(), expectedUidHex)
        }

        val balance = if (block != null) {
            session.topUp(amount, timeoutMs = timeoutMs, block = block)
        } else {
            session.topUp(amount, timeoutMs = timeoutMs)
        }

        // Pemeriksaan ulang — tetap dijaga (kartu bisa diganti di tengah).
        assertUidMatches(balance.handle.uidHex(), expectedUidHex)

        return CardRead(
            uidHex = balance.handle.uidHex(),
            balance = balance.balance,
            counter = balance.counter,
        )
    }

    /**
     * Potong saldo (mis. pembayaran tiket).
     *
     * @param amount Nominal (integer minor unit — TIDAK boleh float).
     * @param timeoutMs Timeout pencarian kartu.
     * @param block Blok target (default = value block utama).
     * @param expectedUidHex UID yang diharapkan (lihat [topUp]).
     * @throws CardException kalau kartu tidak cocok / MAC invalid / tidak ditemukan.
     */
    fun deduct(
        amount: Int,
        timeoutMs: Int = 5000,
        block: Int? = null,
        expectedUidHex: String? = null,
    ): CardRead {
        val balance = if (block != null) {
            session.deduct(amount, timeoutMs = timeoutMs, block = block)
        } else {
            session.deduct(amount, timeoutMs = timeoutMs)
        }

        assertUidMatches(balance.handle.uidHex(), expectedUidHex)

        return CardRead(
            uidHex = balance.handle.uidHex(),
            balance = balance.balance,
            counter = balance.counter,
        )
    }

    /**
     * ⭐ Cek UID kartu yang ditap cocok dengan yang diharapkan.
     *
     * ⚠️ Pemeriksaan ini terjadi **setelah** operasi kartu, tapi **sebelum**
     * hasil dikembalikan ke pemanggil. Untuk jalur top-up, pemanggil harus
     * melakukan cek UID **sebelum** menulis — lihat `CardService.read()` yang
     * dipakai untuk verifikasi UID lebih dulu oleh web app.
     */
    private fun assertUidMatches(actual: String, expected: String?) {
        if (expected == null) return

        if (!actual.equals(expected.trim(), ignoreCase = true)) {
            throw CardException(
                CardException.WRONG_CARD_TYPE,
                "UID kartu tidak cocok (diharapkan $expected, dibaca $actual)",
            )
        }
    }
}
