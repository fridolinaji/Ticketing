package com.medicom.dudikov.mybanklibrary

/**
 * ⭐⭐⭐ Binding JNI ke `libmdd-lib.so` — **owner class HARUS persis**.
 *
 * ## Bukti (audit 27 Nov 2026)
 *
 * `nm -D --defined-only libmdd-lib.so` → **36 export JNI**, semua berawalan:
 * ```
 * Java_com_medicom_dudikov_mybanklibrary_mddMoneyLib_*
 * ```
 * ⇒ Class owner yang benar adalah `com.medicom.dudikov.mybanklibrary.mddMoneyLib`.
 *
 * ⚠️ Object bridging di package `id.mdd.ticketing.cardreadervendor`
 * (`VendorMddLib`) **SALAH owner** — symbol yang dihasilkannya
 * (`Java_id_mdd_ticketing_cardreadervendor_VendorMddLib_*`) tidak ada di
 * `.so` mana pun ⇒ `UnsatisfiedLinkError` setiap dipanggil.
 * Semua pemanggilan native ticketing harus lewat class di file ini.
 *
 * ## Peran library ini
 *
 * `libmdd-lib.so` adalah **inti ticketing vendor**: topup/deduct, CRC value
 * block, set/load key, dan pembacaan. Logika value block + MAC/CRC +
 * counter anti-replay sudah benar di native ⇒ tidak perlu reimplementasi.
 *
 * ## Yang TIDAK ada di sini
 *
 * `libreader-lib.so` **tidak punya export `Java_*` sama sekali** (5.524 byte,
 * 3 symbol, identik SHA dengan corpus) ⇒ **tidak** bisa dipakai sebagai JNI
 * shim. Pembacaan reader harus lewat `nativeLib` (libnative-lib.so) atau
 * `BasicOper` (libdc_mobile_mate.so).
 *
 * Bukti source of truth:
 * `.corpus/jadx_apiutils/sources/com/medicom/dudikov/mybanklibrary/mddMoneyLib.java`
 */
class mddMoneyLib {

    init {
        System.loadLibrary("mdd-lib")
    }

    // ── Topup / deduct ────────────────────────────────────────────────

    /**
     * ⭐ Topup saldo (naik).
     *
     * @param sessionId id sesi/transaksi (unix detik, vendor pakai `Date.getTime()/1000`).
     * @param amount    jumlah dalam satuan kartu.
     * @param blocks    buffer value block (12/13/14 + status).
     * @param strings   buffer string keluaran (mis. nomor kartu).
     * @param status    buffer status keluaran.
     */
    external fun mddTicketingBalanceTopupJNI(
        sessionId: Int,
        amount: Int,
        blocks: IntArray,
        strings: Array<String?>,
        status: IntArray,
    ): Boolean

    /**
     * ⭐ Deduct saldo (potong).
     *
     * Signature identik topup — vendor memakai pola yang sama
     * (`readerLib.readerDeduct`).
     */
    external fun mddTicketingDeductJNI(
        sessionId: Int,
        amount: Int,
        blocks: IntArray,
        strings: Array<String?>,
        status: IntArray,
    ): Boolean

    // ── CRC / value block ─────────────────────────────────────────────

    /** ⭐ Generate CRC/MAC value block (blok 12/13/14). */
    external fun mddTicketingGenerateCrc(blocks: IntArray): Boolean

    // ── Identitas kartu ──────────────────────────────────────────────

    /**
     * ⭐ Cek apakah kartu milik MDD (produk ticketing).
     *
     * Vendor: `mddTicketingIsMyCardJNI(String[], int[], int[], int[], int[])`.
     */
    external fun mddTicketingIsMyCardJNI(
        stringsOut: Array<String?>,
        intsOut1: IntArray,
        intsOut2: IntArray,
        intsOut3: IntArray,
        intsOut4: IntArray,
    ): Boolean

    /** Baca REG DB kartu (data registrasi). */
    external fun mddTicketingGetRegDbJNI(
        stringsOut: Array<String?>,
        intsOut: IntArray,
    ): Boolean

    /**
     * ⭐⭐⭐ Baca informasi kartu lengkap (read-only).
     *
     * Kontrak **persis vendor** (`MifareTicketingV2.getCardInfoNative`):
     *
     * ```
     * mddTicketingCardInfoJNI(
     *     strArr,    // [0] = cardNumber
     *     iArr,      // [0] = balance
     *     iArr2,     // [0] = point
     *     iArr3,     // [0] = ignored (vendor pakai new int[1])
     *     iArr4,     // [0] = cardExpirity  (uint epoch detik)
     *     iArr5,     // [0] = ticketExpirity (uint epoch detik)
     *     strArr2,   // [0] = name (kartu)
     *     iArr6,     // [0] = deposit
     *     iArr7,     // [0] = minBalance
     *     iArr8,     // [0] = errorCode
     * )
     * ```
     *
     * ⚠️ `cardExpirity` dibaca dari **blok persona kartu** — inilah nilai
     * yang dibandingkan native terhadap `cSessionId` saat top-up
     * (penolakan `0x100f` = 4111 `ERROR_CARD_EXPIRED`).
     */
    external fun mddTicketingCardInfoJNI(
        strArr: Array<String?>,
        iArr: IntArray,
        iArr2: IntArray,
        iArr3: IntArray,
        iArr4: IntArray,
        iArr5: IntArray,
        strArr2: Array<String?>,
        iArr6: IntArray,
        iArr7: IntArray,
        iArr8: IntArray,
    ): Boolean

    /**
     * ⭐⭐⭐ Tulis persona kartu (RE-PERSO) — **WRITE ke kartu fisik**.
     *
     * Kontrak vendor (`MifareTicketingV2.postPersoCardPOSTask`):
     *
     * ```java
     * mddTicketingSetPerso(
     *     name,                       // nama kartu
     *     HexStringToByteArray(regDb),// regDB (16 digit: epoch issued + 6 nol)
     *     cSessionId,                 // epoch detik SEKARANG
     *     hostCardExpirity,           // cSessionId + delta (dari host)
     *     version,
     *     deposit,
     *     minBalance,
     *     iArr                        // out
     * )
     * ```
     *
     * ⚠️ `hostCardExpirity` HARUS = `cSessionId + delta` dengan delta **relatif**
     * (detik). Nilai mutlak akan menulis expiry yang sudah lewat.
     */
    external fun mddTicketingSetPerso(
        str: String,
        bArr: ByteArray,
        i: Int,
        i2: Int,
        i3: Int,
        i4: Int,
        i5: Int,
        iArr: IntArray,
    ): Boolean

    /** Reset saldo kartu. */
    external fun mddTicketingCardResetBalance(intsOut: IntArray): Boolean

    // ── Key ───────────────────────────────────────────────────────────

    /**
     * ⭐ Muat kunci kartu ke reader.
     *
     * ⚠️ Native ini menarik triple MK/MC/WK (48 byte) dari `.bss`
     * `0x86070/0x86080/0x86090` `libnative-lib.so` — **wajib** diisi lebih dulu
     * lewat `setDebugResponsJNI` (jalur key ceremony), kalau tidak kartu
     * tidak bisa diautentikasi.
     */
    external fun mddTicketingLoadKey()

    /**
     * ⭐ Set kunci (MK/MC/WK) — 3 string hex.
     *
     * ⚠️ Produksi harus lewat key ceremony existing
     * (`GateMasterKeyCommand` / `DeviceKeyService`), **bukan** hardcode.
     */
    external fun mddTicketingSetKey(mk: String, mc: String, wk: String)

    /** Validasi kunci kartu. */
    external fun mddTicketingValidateKeyJNI(key: String): Boolean

    // ── Tipe & konfigurasi kartu ──────────────────────────────────────

    /** Tipe kartu. */
    external fun mddTicketingGetCardType(intsOut: IntArray, intsIn: IntArray): Boolean

    /** Data "clear" kartu. */
    external fun mddTicketingGetClear(intsOut: IntArray): Boolean

    /** Set tipe kartu. */
    external fun mddTicketingSetCardType(cardType: Int, intsOut: IntArray): Boolean

    /** Set konfigurasi ticketing. */
    external fun mddTicketingSetConfig(key: String, value: String)

    /** Aktivasi ticketing (binding kartu ke produk). */
    external fun mddTicketingActivate(stringsOut: Array<String?>, intsOut: IntArray): Boolean

    /** Aktivasi library ticketing (sekali per aplikasi). */
    external fun mddTicketingActiveLibrary(): Boolean

    /** Riwayat transaksi kartu. */
    external fun mddTicketingHistory(stringsOut: Array<String?>, intsOut: IntArray): Boolean

    // ── Gate (serial gerbang) ─────────────────────────────────────────

    /** Topup via gate (5 parameter nilai + status). */
    external fun mddTicketingGateTopup(
        p1: Int,
        p2: Int,
        p3: Int,
        p4: Int,
        p5: Int,
        status: IntArray,
    ): Boolean

    /** Topup via gate (versi jamak). */
    external fun mddTicketingGateTopups(
        ints1: IntArray,
        ints2: IntArray,
        p3: Int,
        p4: Int,
        p5: Int,
        status: IntArray,
    ): Boolean

    /** Set masa berlaku kartu via gate. */
    external fun mddTicketingGateSetExpirity(
        p1: Int,
        p2: Int,
        p3: Int,
        p4: Int,
        p5: Int,
        status: IntArray,
    ): Boolean

    /** Ambil kuota gate. */
    external fun mddTicketingGateGetQuotas(p1: Int, p2: Int, intsOut: IntArray): Int

    /** Redeem produk via gate. */
    external fun mddTicketingGateRedeem(p1: Int, p2: Int, intsOut: IntArray): Boolean

    /** Ambil data gate (kartu + produk). */
    external fun mddTicketingGateGetData(
        stringsOut1: Array<String?>,
        stringsOut2: Array<String?>,
        intsOut: IntArray,
    ): Boolean

    /** Daftar produk di gate. */
    external fun mddTicketingGateGetProductList(data: ByteArray, intsOut: IntArray): Boolean

    /** Daftar kuantitas di gate. */
    external fun mddTicketingGateGetQuantityList(data: ByteArray, intsOut: IntArray): Boolean

    /** Tulis kuota di gate. */
    external fun mddTicketingGateWriteQuotas(index: Int, data: ByteArray, intsOut: IntArray): Boolean
}
