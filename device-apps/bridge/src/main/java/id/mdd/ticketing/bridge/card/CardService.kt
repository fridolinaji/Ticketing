package id.mdd.ticketing.bridge.card

import id.mdd.ticketing.shared.card.CardException
import id.mdd.ticketing.shared.card.CardKeys
import id.mdd.ticketing.shared.card.CardReader
import id.mdd.ticketing.shared.card.MifareCardSession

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

    /** Hasil pembacaan kartu (ringkas, tanpa data sensitif lain). */
    data class CardRead(
        val uidHex: String,
        val balance: Int,
        val counter: Int,
    )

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

    /** Top-up saldo (menulis value block + counter baru). */
    fun topUp(amount: Int, timeoutMs: Int = 5000): CardRead {
        val balance = session.topUp(amount, timeoutMs)
        return CardRead(balance.handle.uidHex(), balance.balance, balance.counter)
    }

    /** Potong saldo (mis. pembayaran tiket). */
    fun deduct(amount: Int, timeoutMs: Int = 5000): CardRead {
        val balance = session.deduct(amount, timeoutMs)
        return CardRead(balance.handle.uidHex(), balance.balance, balance.counter)
    }
}
