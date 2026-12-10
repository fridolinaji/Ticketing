package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.util.Log
import id.mdd.ticketing.shared.card.NativeActivationPort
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
    }

    override fun activateNative(cardNumber: String): Boolean {
        val payload = runCatching { payloadProvider() }.getOrNull()
        if (payload.isNullOrBlank()) {
            Log.w(TAG, "aktivasi native GAGAL: payload venue tidak tersedia")
            return false
        }

        return try {
            runActivation(payload, cardNumber)
        } catch (t: Throwable) {
            // Fail-closed: exception apa pun (termasuk JNI) ⇒ false, jangan crash LOKET.
            Log.e(TAG, "aktivasi native GAGAL: ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    private fun runActivation(payload: String, cardNumber: String): Boolean {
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

        // ⭐ Info kartu (nama, deposit, minBalance, regDb) — dibaca sebelum persona.
        val info = readCardInfo()
        if (info == null) {
            Log.w(TAG, "aktivasi native GAGAL: info kartu tidak terbaca")
            return false
        }
        Log.i(
            TAG,
            "aktivasi native: kartu=${info.cardNumber.ifBlank { cardNumber }} " +
                "tipe=${info.cardType} nama=${info.name} deposit=${info.deposit} " +
                "minBalance=${info.minBalance}",
        )

        // ⭐ Param persona — kontrak vendor `MifareTicketing.postPersoCard`:
        //   mddTicketingSetPerso(name, regDb, cSessionId, cardExpirity, version, deposit, minBalance, out)
        //   dengan `cardExpirity = cSessionId + delta`.
        val cSessionId = (System.currentTimeMillis() / 1000L).toInt()
        // regDB = 16 digit: epoch issued + 6 nol (kontrak vendor).
        val regDb = (cSessionId.toLong().toString() + "000000").take(16)
        val regDbBytes = runCatching { hexToBytes(regDb) }.getOrNull()
        if (regDbBytes == null) {
            Log.w(TAG, "aktivasi native GAGAL: regDb tidak bisa jadi hex byte")
            return false
        }

        val name = info.name.ifBlank { cardNameProvider() }
        val version = 1
        val deposit = info.deposit
        val minBalance = info.minBalance
        // ⚠️ `hostCardExpirity` = `cSessionId + delta` (NILAI ABSOLUT).
        val hostCardExpirity = cSessionId + expiryDeltaSec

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

        return true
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
    )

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
            Log.w(TAG, "aktivasi native: mddTicketingCardInfoJNI gagal err=0x%04x".format(err[0]))
            return@withMddLib null
        }

        val cardTypeOut = IntArray(1)
        val cardTypeInts = IntArray(1)
        runCatching { mdd.mddTicketingGetCardType(cardTypeOut, cardTypeInts) }

        CardInfo(
            cardNumber = strArr[0].orEmpty(),
            name = strArr2[0].orEmpty(),
            deposit = deposit[0],
            minBalance = minBalance[0],
            cardType = cardTypeOut.getOrNull(0) ?: -1,
        )
    }
}
