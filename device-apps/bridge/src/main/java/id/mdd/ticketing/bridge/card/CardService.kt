package id.mdd.ticketing.bridge.card

import id.mdd.ticketing.cardreadervendor.MddNativeEngine.TopUpOutcome
import id.mdd.ticketing.cardreadervendor.NativeCardEngine
import id.mdd.ticketing.shared.card.CardActivator
import id.mdd.ticketing.shared.card.CardException
import id.mdd.ticketing.shared.card.CardKeys
import id.mdd.ticketing.shared.card.CardReader
import id.mdd.ticketing.shared.card.MifareCardSession
import id.mdd.ticketing.shared.card.MifareLayout
import id.mdd.ticketing.shared.card.NativeActivationPort
import id.mdd.ticketing.shared.card.NativeCardActivator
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
    /**
     * ⭐ Engine **native** — `null` ⇒ **jalur DECARD lama** (fallback aman).
     */
    private val nativeEngine: NativeCardEngine? = null,
    /**
     * ⭐ Supplier session id native — default = unix **detik** (sama seperti
     *   vendor: `new Date().getTime()/1000L`).
     */
    private val nativeSessionIdProvider: () -> Int = { unixSeconds() },
    /**
     * ⭐ Supplier payload venue (hex) untuk membuka sesi kartu vendor.
     *
     * `null`/kosong ⇒ jalur native tidak dipakai ⇒ fallback DECARD.
     */
    private val nativePayloadProvider: () -> String? = { null },
    /**
     * ⭐⭐⭐ Port aktivasi **native vendor** (Task 8, 10 Des 2026).
     *
     * ⭐ `null` ⇒ aktivasi jatuh ke jalur internal [ValueBlockActivator]
     * (fallback). Ada ⇒ jalur native yang dipakai — karena `dc_write_hex` ke
     * blok 12 **terbukti GAGAL `FFFF` di SEMUA kartu** (termasuk kartu venue
     * yang top-up native-nya berhasil).
     */
    private val nativeActivationPort: NativeActivationPort? = null,
) {
    private val session = MifareCardSession(reader, keys)

    /**
     * ⭐⭐⭐ Aktivator kartu.
     *
     * ⭐ **Jalur utama = NATIVE VENDOR** ([NativeCardActivator]) kalau port
     * native tersedia. Alasannya (Task 8, 10 Des 2026): penulisan value block
     * blok 12 lewat `dc_write_hex` **terbukti GAGAL `FFFF` di SEMUA kartu** —
     * termasuk kartu venue `CB77F59F` yang top-up native-nya **berhasil**.
     * Bukti keras:
     * ```
     * auth key A (FF×6) sektor 3        = LOLOS
     * access bits 000070 → write A|B      = DIIZINKAN (key A sah)
     * write no-op byte-identik            = GAGAL (FFFF)
     * kandidat key B #0/#1/#2              = GAGAL
     * dc_increment(12, 0) / decrement     = FFFF|Unknown
     * ```
     *
     * ⭐ **Fallback** = [ValueBlockActivator] (jalur internal) — hanya dipakai
     * kalau port native tidak tersedia (mis. engine tanpa native).
     *
     * @see id.mdd.ticketing.shared.card.NativeCardActivator
     * @see id.mdd.ticketing.shared.card.ValueBlockActivator
     */
    val activator: CardActivator = nativeActivationPort
        ?.let { NativeCardActivator(reader, it, keys) }
        ?: ValueBlockActivator(reader, keys)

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
     * ⭐ **Dua jalur**:
     *  - **native** (`libmdd-lib.so`) — dipakai kalau engine native terpasang
     *    **dan** payload venue tersedia; top up jalan di dalam sesi vendor
     *    yang sudah dibuka.
     *  - **DECARD** (lama) — dipakai kalau native tidak tersedia ⇒ fallback
     *    aman, jalur lama tidak pernah dimatikan.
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
        val native = nativeEngine
        val payload = native?.let { nativePayloadProvider() }

        // ⭐ Tanpa engine native ATAU tanpa payload venue ⇒ **jalur lama**
        //   (DECARD) tetap dipakai ⇒ fallback aman, tidak ada perubahan
        //   perilaku produksi kalau native belum dikonfigurasi.
        if (native == null || payload.isNullOrBlank()) {
            return topUpDecard(amount, timeoutMs, block, expectedUidHex)
        }

        return topUpNative(native, payload, amount, timeoutMs, block, expectedUidHex)
    }

    /**
     * ⭐⭐⭐ Jalur **DECARD** (lama) — tulis value block sendiri.
     */
    private fun topUpDecard(
        amount: Int,
        timeoutMs: Int,
        block: Int?,
        expectedUidHex: String?,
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
     * ⭐⭐⭐ Jalur **NATIVE** — top up lewat `libmdd-lib.so`.
     *
     * ⭐ Aturan vendor yang dipatuhi:
     *  - native top-up **wajib** di dalam sesi vendor yang sudah terbuka;
     *  - saldo sebelum top up dibaca lebih dulu ⇒ cek mismatch saldo bisa
     *    dilakukan (`saldo lama + amount == saldo baru`);
     *  - `mddTicketingGenerateCrc` **tidak pernah** dipanggil dari kita.
     */
    private fun topUpNative(
        native: NativeCardEngine,
        payload: String,
        amount: Int,
        timeoutMs: Int,
        block: Int?,
        expectedUidHex: String?,
    ): CardRead {
        require(amount > 0) { "Nominal top-up harus > 0" }

        val targetBlock = block ?: MifareLayout.MAIN_VALUE_BLOCK

        // ⭐ (a) Baca saldo SEBELUM top-up ⇒ `before` diketahui (cek mismatch)
        //     + UID terkunci sebelum ada penulisan.
        val before = session.readBalance(timeoutMs, targetBlock)
        val uidHex = before.handle.uidHex()
        assertUidMatches(uidHex, expectedUidHex)

        // ⭐ (b) Native top-up WAJIB jalan di dalam sesi vendor yang sudah
        //   terbuka. `openVendorSession` dipanggil **TEPAT SEKALI** per
        //   operasi (memanggilnya dua kali merusak state kartu).
        val outcome: TopUpOutcome = try {
            native.withExclusiveAccess {
                val opened = native.openVendorSession(payload)
                if (!opened.ok) {
                    throw CardException(
                        CardException.MIFARE_WRITE,
                        "Sesi kartu vendor gagal dibuka: ${opened.error ?: "tidak diketahui"}",
                    )
                }
                // ⭐ Validasi kunci (`mddTicketingValidateKeyJNI`) TIDAK menjadi
                //   gate top-up — sama seperti alur vendor
                //   (`MifareTicketingV2.topupBalanceCardTask` tidak pernah
                //   memanggilnya). Key B turunan venue yang menentukan
                //   keabsahan tulis: kartu non-venue ⇒ auth ditolak `0x5001`
                //   ⇒ write gagal ⇒ tidak ada credit server (fail-closed).
                if (!opened.keyValidated) {
                    println(
                        "CardService: kunci kartu tidak tervalidasi oleh MDD_WK venue - " +
                            "lanjut ke tulis native (fail-closed di level autentikasi sektor)",
                    )
                }
                native.topUpWithOutcome(nativeSessionId(), amount, before.balance)
            }
        } finally {
            // ⭐ Lepas kartu supaya tidak tertinggal *selected*
            //   (gejala lapangan: anti-collision `1003`).
            runCatching { native.releaseCard() }
        }

        // ⭐ (c) Native gagal ⇒ lempar, jangan karang saldo.
        if (!outcome.ok) {
            throw CardException(
                CardException.MIFARE_WRITE,
                "Top up native gagal: ${outcome.error ?: "tidak diketahui"}",
            )
        }

        val newBalance = outcome.balance
            ?: throw CardException(
                CardException.MIFARE_WRITE,
                "Top up native tidak mengembalikan saldo",
            )

        // ⭐ (d) Cek mismatch saldo (aturan vendor:
        //   `saldo lama + amount == saldo baru`).
        if (newBalance.toLong() != before.balance.toLong() + amount.toLong()) {
            throw CardException(
                CardException.MIFARE_WRITE,
                "Mismatch saldo setelah top up native",
            )
        }

        // ⭐ Cek UID ulang — best effort (kartu bisa diganti di tengah).
        verifyUidAfterNative(expectedUidHex, targetBlock)

        // ⭐ (e) Counter tidak tersedia dari native ⇒ ambil dari value block
        //   yang sudah dibaca di (a) — jangan karang angka.
        return CardRead(
            uidHex = uidHex,
            balance = newBalance,
            counter = before.counter,
        )
    }

    /**
     * ⭐ Cek UID **setelah** operasi native (best effort).
     *
     * Kegagalan baca diabaikan — yang dijaga hanya: UID tidak boleh berganti
     * di tengah operasi (kartu tertukar).
     */
    private fun verifyUidAfterNative(expectedUidHex: String?, block: Int) {
        if (expectedUidHex == null) return

        val actual = runCatching { session.readBalance(5000, block).handle.uidHex() }
            .getOrNull() ?: return

        assertUidMatches(actual, expectedUidHex)
    }

    /**
     * ⭐ Session id native — unix **DETIK** (bukan milidetik), sama seperti
     *   vendor (`new Date().getTime()/1000L`).
     */
    fun nativeSessionId(): Int = nativeSessionIdProvider()

    /**
     * Potong saldo (mis. pembayaran tiket).
     *
     * ⭐⭐⭐ **Dua jalur** (parity dengan [topUp]):
     *  - **native** (`libmdd-lib.so` → `mddTicketingDeductJNI`) — dipakai
     *    kalau engine native terpasang **dan** payload venue tersedia.
     *  - **DECARD** (lama) — dipakai kalau native tidak tersedia ⇒ fallback
     *    aman, jalur lama tidak pernah dimatikan.
     *
     * ⭐ **Kenapa native wajib jadi jalur utama:**
     * penulisan value block lewat `dc_write_hex` **terbukti GAGAL `FFFF` di
     * SEMUA kartu** — termasuk kartu venue yang top-up native-nya **berhasil**
     * (`mddTicketingBalanceTopupJNI` → `0x9000`). Jadi jalur DECARD untuk
     * deduct **tidak pernah benar-benar memotong saldo**.
     *
     * ⭐ **Fail-closed**: vendor TIDAK memverifikasi saldo potong, jadi kita
     * yang cek `saldo_sebelum - amount == saldo_sesudah`. Kalau tidak sama ⇒
     * `CardException` (palang TIDAK boleh terbuka).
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
        val native = nativeEngine
        val payload = native?.let { nativePayloadProvider() }

        // ⭐ Tanpa engine native ATAU tanpa payload venue ⇒ **jalur lama**
        //   (DECARD) tetap dipakai ⇒ fallback aman.
        if (native == null || payload.isNullOrBlank()) {
            return deductDecard(amount, timeoutMs, block, expectedUidHex)
        }

        return deductNative(native, payload, amount, timeoutMs, block, expectedUidHex)
    }

    /**
     * ⭐⭐⭐ Jalur **NATIVE** — potong lewat `mddTicketingDeductJNI`.
     *
     * ⭐ Meniru [topUpNative] persis: baca → cek UID → native → cek mismatch
     *   → lepas kartu.
     */
    private fun deductNative(
        native: NativeCardEngine,
        payload: String,
        amount: Int,
        timeoutMs: Int,
        block: Int?,
        expectedUidHex: String?,
    ): CardRead {
        require(amount > 0) { "Nominal potong harus > 0" }

        val targetBlock = block ?: MifareLayout.MAIN_VALUE_BLOCK

        // ⭐ (a) Baca saldo SEBELUM potong ⇒ `before` diketahui (cek mismatch)
        //     + UID terkunci sebelum ada penulisan.
        val before = session.readBalance(timeoutMs, targetBlock)
        val uidHex = before.handle.uidHex()
        assertUidMatches(uidHex, expectedUidHex)

        // ⭐ (b) Native deduct WAJIB di dalam sesi vendor yang sudah dibuka.
        //   `openVendorSession` dipanggil **TEPAT SEKALI** per operasi.
        val outcome: TopUpOutcome = try {
            native.withExclusiveAccess {
                val opened = native.openVendorSession(payload)
                if (!opened.ok) {
                    throw CardException(
                        CardException.MIFARE_WRITE,
                        "Sesi kartu vendor gagal dibuka: ${opened.error ?: "tidak diketahui"}",
                    )
                }
                native.deductWithOutcome(nativeSessionId(), amount, before.balance)
            }
        } finally {
            // ⭐ Lepas kartu supaya tidak tertinggal *selected*
            //   (gejala lapangan: anti-collision `1003`).
            runCatching { native.releaseCard() }
        }

        // ⭐ (c) Native gagal ⇒ lempar, jangan karang saldo.
        if (!outcome.ok) {
            throw CardException(
                CardException.MIFARE_WRITE,
                "Deduct native gagal: ${outcome.error ?: "tidak diketahui"}",
            )
        }

        val newBalance = outcome.balance
            ?: throw CardException(
                CardException.MIFARE_WRITE,
                "Deduct native tidak mengembalikan saldo",
            )

        // ⭐ (d) Cek mismatch saldo — aturan DEDUCT:
        //   `saldo_sebelum - amount == saldo_sesudah`.
        //   Vendor tidak memverifikasi ⇒ **kita** yang fail-closed.
        if (newBalance.toLong() != before.balance.toLong() - amount.toLong()) {
            throw CardException(
                CardException.MIFARE_WRITE,
                "Mismatch saldo setelah deduct native (sebelum ${before.balance}, " +
                    "sesudah $newBalance, potong $amount)",
            )
        }

        // ⭐ Cek UID ulang — best effort (kartu bisa diganti di tengah).
        verifyUidAfterNative(expectedUidHex, targetBlock)

        // ⭐ (e) Counter tidak tersedia dari native ⇒ ambil dari value block
        //   yang sudah dibaca di (a) — jangan karang angka.
        return CardRead(
            uidHex = uidHex,
            balance = newBalance,
            counter = before.counter,
        )
    }

    /**
     * ⭐⭐⭐ Jalur **DECARD** (lama) — tulis value block sendiri.
     */
    private fun deductDecard(
        amount: Int,
        timeoutMs: Int,
        block: Int?,
        expectedUidHex: String?,
    ): CardRead {
        // ⭐ Cek UID **SEBELUM** memotong (parity dengan `topUpDecard`,
        //   bug F8.2e). Kalau kartu yang tertukar ter-tap, saldo akan
        //   berkurang di kartu yang salah DAN hilang dari kartu yang benar.
        if (expectedUidHex != null) {
            val before = session.readBalance(timeoutMs, block ?: MifareLayout.MAIN_VALUE_BLOCK)
            assertUidMatches(before.handle.uidHex(), expectedUidHex)
        }

        val balance = if (block != null) {
            session.deduct(amount, timeoutMs = timeoutMs, block = block)
        } else {
            session.deduct(amount, timeoutMs = timeoutMs)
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

    private companion object {
        /** Unix **detik** — dasar session id native (identik vendor). */
        fun unixSeconds(): Int = (System.currentTimeMillis() / 1000L).toInt()
    }
}
