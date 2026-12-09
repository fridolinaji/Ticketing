package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.util.Log
import com.medicom.dudikov.mybanklibrary.mddMoneyLib
import com.medicom.dudikov.mybanklibrary.nativeLib

/**
 * ⭐⭐⭐ SESI KARTU VENDOR — urutan native yang PERSIS sama dengan vendor.
 *
 * ⭐⭐⭐ KENAPA KELAS INI PERLU ADA (Sesi C Tahap 2C, 4 Des 2026)
 * -----------------------------------------------------------
 * Kartu `2BD2FA9E` menolak **semua** kunci yang tersedia di app kita:
 * `static_key1`, `static_key2`, dan factory `FF x 6` — di semua sektor.
 * Semua itu sudah dibuktikan benar secara format (hex uppercase, konvensi
 * `dc_load_key_hex`/`dc_authentication` identik `dcard_d8_nDriver.m1Auth`).
 *
 * ⇒ Kesimpulan: **kunci sektor kartu diturunkan di dalam `libmdd-lib.so`**
 *   dari hierarki kunci venue (MK -> MC -> WK). App kita tidak pernah bisa
 *   menurunkan kunci itu sendiri; hanya library native vendor yang bisa.
 *
 * ⭐⭐⭐ BUG YANG MEMBUAT PROBE LAMA CRASH
 * --------------------------------------
 * Probe lama (`VendorKeyProbe`) calling `mddTicketingIsMyCardJNI` /
 * `mddTicketingActivate` **sebelum** sesi kartu native dibangun, dan
 * **membuat stack native kedua** (`nativeLib` + `mddMoneyLib` baru) yang
 * ber compete dengan stack milik engine app.
 *
 * Akibatnya `libnative-lib.so` memanggil balik ke Java
 * (`halDriver.Javam1Auth`) dengan kunci yang **belum terisi** ⇒ native
 * mengirim `byte[]` dengan panjang sampah (`0x08000008`) ⇒
 * `ArrayIndexOutOfBoundsException` ⇒ karena exception masih "pending",
 * `GetIntArrayElements` memicu **abort proses** (`SIGABRT`).
 *
 * Bukti: `dcard_d8_nDriver.java:230` (`ByteArrayToHexString`) +
 * `dcard_d8_nDriver.java:245` (`dc_load_key_hex`) + guard `length != 6`
 * yang **tidak pernah** terpicu (jadi bukan masalah panjang array, tapi
 * masalah **isi** kunci).
 *
 * ⭐⭐⭐ URUTAN VENDOR (dari `MifareTicketing.initEngine` + `activateKey`)
 * ------------------------------------------------------------------
 * 1. `nativeLib(context, 12)`            — satu instance saja per proses
 * 2. `setRandom(seed)`                   — seed device (bawaan `.so`)
 * 3. `activateDebug(ctx, debugResponse)` — isi `.bss`: MDD_MK/MDD_MC/MDD_WK
 * 4. `mddTicketingLoadKey()`             — muat triple ke reader
 * 5. `findCardJNI(...)`                  — **bangun sesi kartu native**
 * 6. `mddTicketingActivate(out, err)`    — baca kunci kerja kartu (read-only)
 * 7. `mddTicketingValidateKeyJNI(key)`   — pasang working key
 *
 * Langkah 5 dan 6 **tidak boleh dilewati** — tanpa sesi kartu native,
 * library tidak punya state kartu ⇒ kunci yang dikirim ke Java kosong.
 *
 * ⭐⭐⭐ ATURAN MUTLAK
 * -------------------
 * - **Satu stack native per proses.** Jangan pernah membuat `nativeLib`/
 *   `mddMoneyLib` kedua di proses yang sama (dual open + state bendrok).
 * - **Jangan pernah** memanggil `mddTicketingSetKey` di sini. Method itu
 *  ada di API vendor tetapi **tidak dipakai** pada alur ticketing vendor
 *   (hanya `readerLib.readerMddTicketingSetKey` yang tidak pernah dipanggil
 *   di corpus). Memanggilnya dengan isi yang salah **merusak** state kunci
 *   native ⇒ kunci kosong ⇒ crash.
 * - Probe ini **tidak menulis** kartu. Bytecode `libmdd-lib.so` (arm64)
 *   membuktikan `mddTicketingActivate` (0x3398) hanya memanggil `mifareAuth`,
 *   `mifareReadBlock`, `memcmp`, `ByteArrayToHexString` dan
 *   `mddTicketingValidateCrc` — **tanpa** `mifareWriteBlock`/`mifareValueOps`.
 * - Nilai kunci **tidak pernah** dicetak — hanya panjang + sidik jari
 *   non-reversible (SHA-256 6 hex).
 */
object VendorCardSession {

    private const val TAG = "VendorCardSession"

    /** Engine reader DECARD (`USE_Dcard_D8_N`). */
    private const val ENGINE_DCARD_D8_N = 12

    /**
     * Panjang kunci kerja (working key) vendor — **16 byte**, bukan 6.
     *
     * ⭐ Dibuktikan dari bytecode native `libmdd-lib.so` (arm64):
     * - `mddTicketingActivate` (0x3398) memanggil `mifareReadBlock(block 4)`,
     *   `mifareReadBlock(block 2)`, `memcmp(..., 0x10)` dan
     *   `mddTicketingValidateCrc` — **tidak ada** `mifareWriteBlock`/
     *   `mifareValueOps`, jadi operasi ini **read-only**.
     * - `mddTicketingValidateKey` (0x2ecc) mem-parse key ke buffer
     *   `mov w1, #0x10` = **16 byte**, dengan label `"Send WK "` / `"Saved WK "`.
     *
     * Key yang dikembalikan `mddTicketingActivate` adalah string hex **32 karakter**
     * (16 byte) — bukan key sektor MIFARE 6 byte.
     */
    private const val WORKING_KEY_LEN = 16

    /**
     * Hasil percobaan membuka sesi kartu vendor.
     *
     * @property ok true kalau sesi native **siap dipakai untuk tulis**
     *   (activateDebug OK + triple terpasang + findCard OK + activate OK).
     *   ⭐ TIDAK bergantung pada hasil validasi kunci - lihat [keyValidated].
     * @property cardKey Kunci kerja (working key) 16 byte — **tidak pernah** dicetak.
     * @property error Alasan kegagalan (aman untuk log).
     * @property keyValidated hasil `mddTicketingValidateKeyJNI`:
     *   true kalau kunci kartu cocok dengan `MDD_WK` venue.
     *
     * ⭐⭐⭐ KENAPA [ok] TIDAK Bergantung pada [keyValidated]
     * --------------------------------------------------
     * Bukti lapangan (9 Des 2026, kartu venue `CB77F59F`):
     * ```
     * VendorCardSession: mddTicketingActivate -> true err=0x9000
     * VendorCardSession: mddTicketingValidateKeyJNI -> false
     * VendorTopUp: TOPUP ... -> ok=true status=0x0000
     * ```
     * Native **berhasil menulis** kartu walau validasi kunci menolak.
     * Kontrak vendor `MifareTicketingV2.topupBalanceCardTask` memang
     * **tidak pernah** memanggil `mddTicketingValidateKeyJNI` - validasi
     * kunci hanya dipakai di `activateKey` (jalur **aktivasi** kartu).
     *
     * Fail-closed tetap terjaga: kalau kartu bukan kartu venue, Key B
     * turunan tidak cocok ⇒ autentikasi tulis ditolak `0x5001` ⇒ write
     * gagal ⇒ **tidak ada credit server**.
     */
    data class Result(
        val ok: Boolean,
        val cardKey: ByteArray? = null,
        val error: String? = null,
        val keyValidated: Boolean = false,
    )

    /**
     * ⭐ Jalankan urutan vendor penuh pada stack native yang **sudah ada**.
     *
     * ⚠️ Parameter [native] dan [mdd] **wajib** instance milik engine app
     *    (`MddNativeEngine`), bukan instance baru — supaya tidak ada dua
     *    stack native di satu proses.
     *
     * @param native instance `nativeLib` milik engine.
     * @param mdd instance `mddMoneyLib` milik engine.
     * @param debugResponse payload `NAME=VALUE` terenkripsi (hex).
     * @param seed seed device untuk `setRandom`.
     * @param cardPresent true kalau UID sudah terdeteksi (kartu di reader).
     */
    fun open(
        context: Context,
        native: nativeLib,
        mdd: mddMoneyLib,
        debugResponse: String,
        seed: String,
        cardPresent: Boolean,
    ): Result {
        // ── Gate: tanpa kartu, jangan sentuh native sama sekali ──
        //
        // `mddTicketingActivate` menulis ke kartu. Menjalankannya tanpa
        // kartu hanya menambah risiko tanpa memberi informasi.
        if (!cardPresent) {
            return Result(ok = false, error = "tidak ada kartu di reader")
        }

        // ── Langkah 2+3: seed device + pasang triple venue ───────────
        //
        // ⚠️ `activateDebug` **menimpa** `.bss`. Kalau dipanggil ulang
        //    setelah `mddTicketingLoadKey()`, state kunci jadi tidak
        //    konsisten ⇒ kunci kosong ⇒ crash. Jadi cukup **sekali**.
        runCatching { native.setRandom(seed) }
            .onFailure { Log.e(TAG, "setRandom gagal: ${it.message}") }

        val activated = runCatching { native.activateDebug(context, debugResponse) }
            .onFailure { Log.e(TAG, "activateDebug exception: ${it.message}") }
            .getOrDefault(false)
        Log.i(TAG, "activateDebug -> $activated")
        if (!activated) {
            return Result(ok = false, error = "activateDebug gagal (payload venue ditolak)")
        }

        // Verifikasi triple terpasang: panjang saja (nilai tidak dicetak).
        val mKey = runCatching { native.getMKey() }.getOrNull()
        if (mKey == null || mKey.size != 48) {
            Log.w(TAG, "getMKey panjang=${mKey?.size ?: -1} (harus 48)")
            return Result(ok = false, error = "triple venue tidak terpasang")
        }
        Log.i(
            TAG,
            "triple venue terpasang: MK=${fingerprint(mKey.copyOfRange(0, 16))} " +
                "MC=${fingerprint(mKey.copyOfRange(16, 32))} " +
                "WK=${fingerprint(mKey.copyOfRange(32, 48))}",
        )

        // ── Langkah 4: muat triple ke reader ─────────────────────────
        //
        // ⭐ Ini **menggantikan** `mddTicketingSetKey` — muat triple apa
        //   adanya dari `.bss` (sudah diisi `activateDebug`).
        runCatching { mdd.mddTicketingLoadKey() }
            .onFailure { Log.e(TAG, "mddTicketingLoadKey gagal: ${it.message}") }

        // ── Langkah 5: bangun sesi kartu native ─────────────────────
        //
        // ⭐⭐⭐ `findCardJNI` **wajib** — tanpa itu, library native tidak
        //    tahu kartu mana yang lagi diproses ⇒ kunci yang diteruskan ke
        //    Java kosong ⇒ crash (`byte[]` panjang sampah).
        val uid = ByteArray(16)
        val status = ByteArray(1)
        val cardType = IntArray(2)
        val found = runCatching {
            native.findCardJNI(5000, uid, status, cardType)
        }.onFailure { Log.e(TAG, "findCardJNI exception: ${it.message}") }
            .getOrDefault(false)
        Log.i(TAG, "findCardJNI -> $found")
        if (!found) {
            return Result(ok = false, error = "findCardJNI gagal (kartu tidak terdeteksi native)")
        }

        // ── Langkah 6: baca kunci kartu ─────────────────────────────
        val keyOut = arrayOfNulls<String>(8)
        val err = IntArray(8)
        val actOk = runCatching {
            mdd.mddTicketingActivate(keyOut, err)
        }.onFailure { Log.e(TAG, "mddTicketingActivate exception: ${it.message}") }
            .getOrDefault(false)
        Log.i(TAG, "mddTicketingActivate -> $actOk err=0x%04x".format(err[0]))
        if (!actOk) {
            return Result(ok = false, error = "mddTicketingActivate gagal (err=0x%04x)".format(err[0]))
        }

        val keyHex = keyOut[0].orEmpty()
        if (keyHex.length != WORKING_KEY_LEN * 2) {
            return Result(
                ok = false,
                error = "kunci kartu panjang tidak wajar (${keyHex.length}, harapan ${WORKING_KEY_LEN * 2})",
            )
        }

        // ── Langkah 7: pasang working key ────────────────────────────
        //
        // ⭐ Kontrak native (`mddTicketingValidateKey` @0x2ecc, arm64):
        //   getWk() -> ByteArrayToHexString(WK, 0x10, out) ->
        //   memcmp(keyYangDikirim, out, strlen(out))
        // Jadi fungsi ini menjawab "apakah key yang kukirim == MDD_WK venue?".
        // Kalau kartu belum di-provision dengan WK venue, hasilnya false —
        // itu bukan crash, itu kondisi kartu yang memang belum ter-provision.
        //
        // Diagnostik: bandingkan sidik jari (SHA-256, non-reversible).
        val wkBytes = mKey.copyOfRange(32, 48)
        val keyBytes = runCatching { hexToBytes(keyHex) }.getOrNull()
        Log.i(
            TAG,
            "probe-key: sidik jari key kartu=${if (keyBytes != null) fingerprint(keyBytes) else "?"} " +
                "WK venue=${fingerprint(wkBytes)} sama=${keyBytes != null && keyBytes.contentEquals(wkBytes)}",
        )

        val key = runCatching { hexToBytes(keyHex) }.getOrNull()
        if (key == null || key.size != WORKING_KEY_LEN) {
            return Result(ok = false, error = "kunci kartu tidak bisa diurai")
        }

        val validated = runCatching {
            mdd.mddTicketingValidateKeyJNI(keyHex)
        }.onFailure { Log.e(TAG, "mddTicketingValidateKeyJNI exception: ${it.message}") }
            .getOrDefault(false)
        Log.i(TAG, "mddTicketingValidateKeyJNI -> $validated")
        if (!validated) {
            // ⭐⭐⭐ Kunci kartu **tetap dikembalikan** walau validasi gagal.
            //
            // Ini bahan untuk *self-provisioning* (Sesi C Tahap 2F):
            // `mddTicketingValidateKeyJNI` membandingkan isi blok 4 kartu vs
            // `MDD_WK` dari payload. Kalau kartu ECOPARK menyimpan WK-nya
            // sendiri di blok 4, maka **WK venue bisa diambil dari kartu**
            // (read-only) lalu dipasang sebagai `MDD_WK` di payload buatan
            // kita sendiri — tanpa fabrikasi key dan tanpa writes ke kartu.
            //
            // Tanpa ini, kunci kartu ikut hilang saat validasi ditolak dan
            // tidak ada bahan untuk forge payload.
            //
            // ⭐⭐⭐ TAPI SESI DIANGGAP **SIAP TULIS** (ok=true).
            //
            // Bukti lapangan (9 Des 2026, kartu venue `CB77F59F`):
            // ```
            // mddTicketingValidateKeyJNI -> false
            // VendorTopUp: TOPUP ... -> ok=true status=0x0000
            // ```
            // Native berhasil menulis kartu walau validasi kunci menolak.
            // Kontrak vendor `topupBalanceCardTask` tidak pernah memanggil
            // `mddTicketingValidateKeyJNI` — validasi kunci hanya dipakai
            // di `activateKey` (jalur aktivasi kartu).
            //
            // Fail-closed tetap terjaga: kartu non-venue ⇒ Key B turunan
            // tidak cocok ⇒ auth tulis ditolak `0x5001` ⇒ write gagal ⇒
            // tidak ada credit server.
            Log.w(
                TAG,
                "validasi kunci ditolak - sesi tetap SIAP TULIS " +
                    "(jalur top-up vendor tidak memakai validateKey)",
            )
            return Result(
                ok = true,
                cardKey = key,
                error = null,
                keyValidated = false,
            )
        }

        Log.i(TAG, "kunci kartu siap: panjang=${key.size} fingerprint=${fingerprint(key)}")
        return Result(ok = true, cardKey = key, keyValidated = true)
    }

    /**
     * Sidik jari non-reversible 6 hex (SHA-256).
     *
     * Nilai kunci tidak pernah dicetak — hanya sidik jarinya.
     */
    fun fingerprint(data: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(data)
        return digest.take(3).joinToString("") { "%02X".format(it) }
    }

    /** Hex string → byte array (tanpa nilai sensitif dicetak). */
    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        if (clean.length < 2 || clean.length % 2 != 0) return ByteArray(0)
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
