package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.util.Log
import id.mdd.ticketing.shared.card.NativeActivationPort
import id.mdd.ticketing.shared.card.PersonaProfile
import id.mdd.ticketing.shared.card.ValueBlockCrc
import id.mdd.ticketing.shared.card.MifareLayout

/**
 * ⭐⭐⭐ PORT AKTIVASI NATIVE VENDOR — implementasi di atas `MddNativeEngine`.
 *
 * ⭐⭐⭐ KENAPA INI YANG DIPAKAI (Task 8, 10 Des 2026)
 * --------------------------------------------------
 * Penulisan value block blok 12 lewat `dc_write_hex` **terbukti GAGAL `FFFF`
 * di SEMUA kartu** — termasuk kartu venue `CB77F59F` yang top-up native-nya
 * **berhasil** (lihat `references/card-activation-registrasi.md` §1b).
 * ⇒ Aktivasi **wajib** lewat native vendor.
 *
 * ⭐⭐⭐ URUTAN (mengikuti korpus vendor `MifareTicketingV2.postPersoCardPOSTask`)
 * ---------------------------------------------------------------------------
 * ```
 * activateLibrary()
 * → openVendorSession(payload venue)   ← TEPAT SEKALI per operasi
 * → mddTicketingSetPerso(name, regDb, cSessionId, cardExpDelta, version, deposit, minBalance, out)
 * → mddTicketingSetCardType(3)
 * ```
 *
 * ⭐⭐⭐ ATURAN MUTLAK (skill `native-card-topup-production`)
 * -------------------------------------------------------
 * 1. `openVendorSession` **TEPAT SEKALI** per operasi — memanggilnya dua kali
 *    merusak state kunci ⇒ `jmethodID was NULL` / SIGABRT.
 * 2. **TIDAK** forge `MDD_WK`/payload di jalur tulis ⇒ `0x5001 ERROR_MIFARE_AUTH`.
 *    Payload venue dipakai **apa adanya**.
 * 3. Kegagalan **tidak boleh** melempar exception melewati batas JNI —
 *    semuanya jadi `false` (fail-closed).
 * 4. `mddTicketingActivate` itu **read-only** (baca kunci kerja kartu).
 *    Yang **menulis** persona = `mddTicketingSetPerso`.
 */
class MddNativeActivationPort(
    private val context: Context,
    private val engine: MddNativeEngine,
    /** Supplier payload venue (hex). `null`/kosong ⇒ jalur native tidak bisa dipakai. */
    private val payloadProvider: () -> String?,
    /** Nama kartu default untuk persona (dipakai kalau UID tidak dipakai sebagai nama). */
    private val cardNameProvider: () -> String = { "TKL-CARD" },
    /** Masa berlaku kartu (detik) — kontrak vendor: `cSessionId + delta`. */
    private val expiryDeltaSec: Int = DEFAULT_EXPIRY_DELTA_SEC,
) : NativeActivationPort {

    private companion object {
        const val TAG = "MddNativeActivationPort"

        /** 365 hari — sama dengan default vendor. */
        const val DEFAULT_EXPIRY_DELTA_SEC = 31_536_000

        /** Type kartu persona versi vendor (`postPersoCard` → `SetCardType(3)`). */
        const val PERSONA_CARD_TYPE = 3

        /** Blok 1 = label/nama persona (ASCII). */
        const val PERSONA_NAME_BLOCK = 1

        /** Panjang data yang dibaca untuk nama persona. */
        const val PERSONA_NAME_BLOCK_SIZE = 16
    }

    override fun activateNative(cardNumber: String): Boolean {
        val payload = runCatching { payloadProvider() }.getOrNull()
        if (payload.isNullOrBlank()) {
            Log.w(TAG, "aktivasi native GAGAL: payload venue tidak tersedia")
            return false
        }

        // ⭐ Nama persona (opsional) — dibaca **SEBELUM** sesi native dibuka,
        //   karena sesi native menimpa state autentikasi kartu.
        val personaName = readPersonaNameFromBlock1()

        return try {
            runActivation(payload, cardNumber, personaName)
        } catch (t: Throwable) {
            // Fail-closed: exception apa pun (termasuk JNI) ⇒ false, jangan crash LOKET.
            Log.e(TAG, "aktivasi native GAGAL: ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    private fun runActivation(payload: String, cardNumber: String, personaName: String?): Boolean {
        if (!engine.activateLibrary()) {
            Log.w(TAG, "aktivasi native GAGAL: engine native tidak aktif")
            return false
        }

        // ⭐ Sesi vendor dibuka **TEPAT SEKALI** per operasi.
        val session = engine.openVendorSession(payload)
        if (!session.ok) {
            Log.w(TAG, "aktivasi native GAGAL: sesi vendor gagal — ${session.error ?: "tidak diketahui"}")
            return false
        }

        // ⭐⭐⭐ INFO KARTU (nama, deposit, minBalance) — OPSIONAL, bukan blocker!
        //
        // Bukti keras (10 Des 2026, kartu persona vendor `2BD2FA9E`):
        // ```
        // mddTicketingCardInfoJNI → err=0x1027 (4135 CRC_ERROR)
        // ```
        //，原因: native validasi MAC value block sebagai **little-endian**,
        // sedangkan kartu persona vendor menyimpannya **big-endian**:
        // ```
        // kartu 2BD2FA9E : B12 = 0000000000000000FFFFFFFFA56EE68C
        //   crc32(seed=0, blk[0..11]) = 0xA56EE68C  → kartu simpan BIG-endian
        // kartu venue     : B12 = ... crc32(seed=0, blk[0..11]) = 0xE47ADF7D
        //   → kartu simpan LITTLE-endian (kon'si native) ⇒ CardInfoJNI LOLOS
        // ```
        // ⇒ `CardInfoJNI` **hanya READ**. Kegagalannya **TIDAK boleh**
        // menghalangi WRITE persona. Kalau read gagal ⇒ pakai default aman.
        val info = readCardInfo()
        if (info == null) {
            // ⭐ Kegagalan READ **tidak boleh** memblokir WRITE persona
            //    (kebijakan + alasan: `NativeActivationPolicy`).
            if (!NativeActivationPolicy.mayProceedToWrite(lastCardInfoError)) {
                Log.w(TAG, "aktivasi native GAGAL: info kartu tidak terbaca dan write dicegah")
                return false
            }
            Log.w(
                TAG,
                ("aktivasi native: CardInfoJNI GAGAL err=0x%04x " +
                    "(MAC endianness kartu ≠ native) — lanjut WRITE persona dengan default")
                    .format(lastCardInfoError),
            )
        } else {
            Log.i(
                TAG,
                "aktivasi native: kartu=${info.cardNumber.ifBlank { cardNumber }} " +
                    "tipe=${info.cardType} nama=${info.name} deposit=${info.deposit} " +
                    "minBalance=${info.minBalance}",
            )
        }

        // ⭐ Param persona — kontrak vendor `MifareTicketing.postPersoCard`:
        //   mddTicketingSetPerso(name, regDb, cSessionId, cardExpirity, version, deposit, minBalance, out)
        //   dengan `cardExpirity = cSessionId + delta`.
        val cSessionId = (System.currentTimeMillis() / 1000L).toInt()
        // regDB = 16 digit: epoch issued + 6 nol (kontrak vendor).
        val regDb = NativePersonaParams.regDb(cSessionId)
        val regDbBytes = runCatching { hexToBytes(regDb) }.getOrNull()
        if (regDbBytes == null) {
            Log.w(TAG, "aktivasi native GAGAL: regDb tidak bisa jadi hex byte")
            return false
        }

        // ⭐ Nama persona: pakai nama yang TERBACA dari kartu kalau ada;
        //   kalau `CardInfoJNI` gagal → baca blok 1 (label vendor) langsung.
        val name = NativeActivationPolicy.personaName(
            fromCardInfo = info?.name,
            fromBlock1 = personaName,
            fallback = cardNameProvider(),
        )
        val version = 1
        // Default aman untuk venue: deposit sewa 0, min balance 0.
        val deposit = info?.deposit ?: NativeActivationPolicy.defaultDeposit()
        val minBalance = info?.minBalance ?: NativeActivationPolicy.defaultMinBalance()
        // ⭐⭐⭐ PARAM KE-4 `mddTicketingSetPerso` = **EPOCH ABSOLUT** (bukan delta).
        //
        // Bukti keras (kartu `54082C39`, 14 Des 2026 — dua percobaan terkontrol):
        // ```
        // kirim delta 31536000        → tertulis 31536000 → terbaca 1971-01-01 07:00:00 ❌
        // kirim cSessionId + 31536000 → tertulis 1828771178 → terbaca 2027-12-14 14:59:38 ✅
        // ```
        // ⇒ native TIDAK menjumlahkan `cSessionId` — nilai yang dikirim = nilai yang ditulis.
        // Kontrak vendor `MifareTicketingV2:548` mengonfirmasi: Java menghitung
        // `hostCardExpirity = cSessionId + delta` lalu meneruskannya apa adanya (`:861`).
        val deltaSec = NativePersonaParams.expiryDeltaSec(expiryDeltaSec)
        val hostCardExpirity = NativePersonaParams.hostCardExpirity(cSessionId, deltaSec)
        val expectedExpiry = NativePersonaParams.expectedExpiry(cSessionId, deltaSec)
        Log.i(
            TAG,
            "aktivasi native: cSessionId=$cSessionId delta=$deltaSec " +
                "⇒ epoch absolut dikirim=$hostCardExpirity (expiry harapan=$expectedExpiry)",
        )

        val setPerso = engine.withMddLib { mdd ->
            val out = IntArray(4)
            val ok = runCatching {
                mdd.mddTicketingSetPerso(
                    name,
                    regDbBytes,
                    cSessionId,
                    hostCardExpirity,
                    version,
                    deposit,
                    minBalance,
                    out,
                )
            }.getOrDefault(false)
            ok to out[0]
        }
        if (setPerso == null) {
            Log.w(TAG, "aktivasi native GAGAL: mddMoneyLib tidak aktif")
            return false
        }
        val (persoOk, persoErr) = setPerso
        if (!persoOk) {
            Log.e(TAG, "aktivasi native GAGAL: mddTicketingSetPerso err=0x%04x".format(persoErr))
            return false
        }
        Log.i(TAG, "aktivasi native: mddTicketingSetPerso OK")

        // ⭐ Set card type persona (vendor: 3).
        val typeOk = engine.withMddLib { mdd ->
            val out = IntArray(1)
            val ok = runCatching { mdd.mddTicketingSetCardType(PERSONA_CARD_TYPE, out) }
                .getOrDefault(false)
            ok to out[0]
        }
        Log.i(
            TAG,
            "aktivasi native: mddTicketingSetCardType($PERSONA_CARD_TYPE) ok=${typeOk?.first} " +
                "err=0x%04x".format(typeOk?.second ?: -1),
        )
        if (typeOk?.first != true) {
            Log.e(TAG, "aktivasi native GAGAL: mddTicketingSetCardType gagal")
            return false
        }

        // ⭐⭐⭐ VERIFIKASI PASCA-WRITE — WAJIB.
        //
        // Native **hanya bisa** menulis kartu yang value block-nya valid
        // menurut konvensinya (CRC little-endian). Kartu persona vendor
        // (`2BD2FA9E`) menyimpan MAC **big-endian** ⇒ `CardInfoJNI` sebelum
        // tulis gagal `0x1027` (4135 CRC_ERROR).
        //
        // Setelah `SetPerso` + `SetCardType(3)`, native menulis ulang value
        // block dengan konvensi **native** ⇒ `CardInfoJNI` **harus** LOLOS.
        // Kalau masih gagal ⇒ kartu BELUM benar-benar aktif ⇒ GAGAL
        // (fail-closed: server tidak boleh mendaftarkan kartu ini).
        val after = readCardInfo()
        if (after == null) {
            Log.w(
                TAG,
                "aktivasi native GAGAL: CardInfoJNI masih gagal setelah SetPerso — " +
                    "kartu belum aktif native",
            )
            return false
        }
        Log.i(
            TAG,
            "aktivasi native TERVERIFIKASI: nama=${after.name} " +
                "cardExp=${after.cardExpiry} ticketExp=${after.ticketExpiry} " +
                "saldo=${after.balance} deposit=${after.deposit}",
        )
        // ⭐ Expiry hasil tulis harus ≈ nilai harapan (cSessionId + delta).
        //   Kalau meleset ⇒ parameter persona salah (bug overflow int32).
        if (after.cardExpiry != 0L &&
            kotlin.math.abs(after.cardExpiry - expectedExpiry) > 86_400L
        ) {
            Log.w(
                TAG,
                "aktivasi native: expiry hasil tulis ${after.cardExpiry} ≠ " +
                    "harapan $expectedExpiry (beda > 1 hari) — parameter persona perlu dicek",
            )
        }

        return true
    }

    /**
     * ⭐⭐⭐ Baca profil persona dari kartu fisik (read-back native).
     *
     * Sumber nilai = **kartu** (bukan nilai yang dikirim saat write), supaya
     * profil yang dikirim ke server selalu mencerminkan kondisi kartu sebenarnya.
     *
     * - `reg_db`  → `mddTicketingGetRegDbJNI`
     * - `card_type` → `mddTicketingGetCardType`
     * - `card_expirity` → `mddTicketingCardInfoJNI` (blok persona kartu)
     *
     * @return profil, atau `null` kalau ada bagian yang tidak terbaca
     *         (fail-closed — pemanggil **tidak boleh** mengarang nilai).
     */
    override fun readPersonaProfile(): PersonaProfile? {
        val regDb = readRegDb()
        if (regDb.isNullOrBlank()) {
            Log.w(TAG, "profil persona GAGAL: reg_db tidak terbaca")
            return null
        }
        val info = readCardInfo()
        if (info == null) {
            Log.w(TAG, "profil persona GAGAL: CardInfoJNI tidak terbaca")
            return null
        }
        if (info.cardExpiry <= 0L) {
            Log.w(TAG, "profil persona GAGAL: card_expirity tidak terbaca")
            return null
        }
        Log.i(
            TAG,
            "profil persona: reg_db=$regDb tipe=${info.cardType} expiry=${info.cardExpiry}",
        )
        return PersonaProfile(
            regDb = regDb,
            // ⭐ 0 = "tidak diketahui" (GetCardType gagal) ⇒ `null`,
            //    supaya server tidak menerima tipe yang dikarang.
            cardType = info.cardType.takeIf { it > 0 },
            cardExpiry = info.cardExpiry,
        )
    }

    /**
     * ⭐ Baca `reg_db` kartu lewat `mddTicketingGetRegDbJNI`.
     *
     * Vendor: `MifareTicketingV2.getRegDB()` → `mddTicketingGetRegDbJNI(strArr, intsOut)`
     * dengan `strArr[0]` = reg_db (16 digit).
     */
    private fun readRegDb(): String? {
        return engine.withMddLib { mdd ->
            val strArr = arrayOfNulls<String>(1)
            val intsOut = IntArray(1)
            val ok = runCatching { mdd.mddTicketingGetRegDbJNI(strArr, intsOut) }
                .getOrDefault(false)
            if (!ok) {
                return@withMddLib null
            }
            strArr[0]?.trim()?.takeIf { it.isNotEmpty() }
        }
    }

    /**
     * ⭐ Baca value block utama lewat engine native (read-back).
     *
     * Mengembalikan `null` kalau tidak terbaca — pemanggil wajib memperlakukan
     * itu sebagai **gagal** (fail-closed).
     */
    override fun readValueBlock(): ByteArray? {
        val block = runCatching {
            engine.readBlock(MifareLayout.MAIN_VALUE_BLOCK)
        }.getOrElse {
            Log.w(TAG, "read value block gagal: ${it.message}")
            return null
        }
        if (block.size != ValueBlockCrc.BLOCK_SIZE) {
            Log.w(TAG, "read value block gagal: ukuran ${block.size} (harus 16)")
            return null
        }
        return block
    }

    /**
     * ⭐ Baca nama persona dari **blok 1** (label vendor) secara langsung.
     *
     * Dipakai kalau `mddTicketingCardInfoJNI` gagal (kartu persona vendor
     * menyimpan MAC big-endian ⇒ native tolak read ⇒ 0x1027).
     * Blok 1 pada kartu persona berisi ASCII label (mis. "MDD TICKETING").
     */
    private fun readPersonaNameFromBlock1(): String? {
        val raw = runCatching { engine.readBlock(PERSONA_NAME_BLOCK) }.getOrNull()
            ?: return null
        if (raw.size < PERSONA_NAME_BLOCK_SIZE) return null
        val sb = StringBuilder()
        for (b in raw) {
            val v = b.toInt() and 0xFF
            if (v == 0x00 || v == 0xFF) break
            if (v < 0x20 || v > 0x7E) return null
            sb.append(v.toChar())
        }
        return sb.toString().takeIf { it.isNotBlank() }
    }

    /** Hex → byte (tanpa dependensi vendor eksternal). */
    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    /** Info kartu yang dibutuhkan persona (nama, deposit, minBalance). */
    private data class CardInfo(
        val cardNumber: String,
        val name: String,
        val deposit: Int,
        val minBalance: Int,
        val cardType: Int,
        val balance: Int = 0,
        val cardExpiry: Long = 0L,
        val ticketExpiry: Long = 0L,
    )

    /** ⭐ Error terakhir dari `mddTicketingCardInfoJNI` (0 = belum dipanggil). */
    private var lastCardInfoError: Int = 0

    private fun readCardInfo(): CardInfo? = engine.withMddLib { mdd ->
        val strArr = arrayOfNulls<String>(1)
        val strArr2 = arrayOfNulls<String>(1)
        val balance = IntArray(1)
        val point = IntArray(1)
        val ignored = IntArray(1)
        val cardExpiry = IntArray(1)
        val ticketExpiry = IntArray(1)
        val deposit = IntArray(1)
        val minBalance = IntArray(1)
        val err = IntArray(1)
        val ok = runCatching {
            mdd.mddTicketingCardInfoJNI(
                strArr, balance, point, ignored,
                cardExpiry, ticketExpiry, strArr2,
                deposit, minBalance, err,
            )
        }.getOrDefault(false)
        // ⭐ CardInfoJNI butuh 11 argumen — pastikan urutannya benar.
        if (!ok) {
            lastCardInfoError = err[0]
            Log.w(TAG, "aktivasi native: mddTicketingCardInfoJNI gagal err=0x%04x".format(err[0]))
            return@withMddLib null
        }
        lastCardInfoError = 0

        val cardTypeOut = IntArray(1)
        val cardTypeInts = IntArray(1)
        val cardTypeOk = runCatching {
            mdd.mddTicketingGetCardType(cardTypeOut, cardTypeInts)
        }.getOrDefault(false)

        CardInfo(
            cardNumber = strArr[0].orEmpty(),
            name = strArr2[0].orEmpty(),
            deposit = deposit[0],
            minBalance = minBalance[0],
            // ⭐ Fail-closed: kalau `GetCardType` gagal ⇒ tipe TIDAK diketahui
            //   (0 = "tidak diketahui" menurut vendor), bukan asal menebak angka.
            cardType = if (cardTypeOk) cardTypeOut.getOrNull(0) ?: 0 else 0,
            balance = balance[0],
            // Native menyimpan expiry sebagai UInt ⇒ konversi ke Long.
            cardExpiry = (cardExpiry[0].toLong() and 0xFFFFFFFFL),
            ticketExpiry = (ticketExpiry[0].toLong() and 0xFFFFFFFFL),
        )
    }
}
