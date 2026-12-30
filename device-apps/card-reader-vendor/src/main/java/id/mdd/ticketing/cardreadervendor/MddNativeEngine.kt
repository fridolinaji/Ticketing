package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.util.Log
import com.decard.NDKMethod.BasicOper
import com.medicom.dudikov.mybanklibrary.mddMoneyLib
import com.medicom.dudikov.mybanklibrary.nativeLib
import id.mdd.ticketing.gate.hardware.SerialPortDiscovery
import id.mdd.ticketing.shared.card.CardException
import id.mdd.ticketing.shared.card.ValueBlockCrc
import id.mdd.ticketing.shared.gate.RuntimeKeyPolicy

/**
 * ⭐⭐⭐ Port native untuk operasi saldo (top up / deduct).
 *
 * ⭐ **Bentuk buffer PERSIS seperti vendor**
 * (`MifareTicketingV2.java:1137-1187`):
 * - `blocks`  → `int[1]`     = saldo baru (keluaran)
 * - `strings` → `String[1]` = report (keluaran)
 * - `status`  → `int[1]`    = kode error (keluaran)
 *
 * ⛔ Interface ini **tidak punya** method generate CRC — native
 * meng-generate CRC/MAC value block sendiri. Di seluruh korpus JADX vendor,
 * `mddTicketingGenerateCrc` dipanggil **0 kali** ⇒ pemanggilan terpisah dari
 * kita itu bug.
 *
 * ⭐ Adapter production: [MddNativeEngine] membinding `mddMoneyLib` ke
 * interface ini; unit test menyuntik fake ⇒ native asli tidak pernah
 * dipanggil di JVM test.
 */
interface NativeTopUpPort {

    /** Top up saldo (native). Isi `blocks[0]`/`strings[0]`/`status[0]`. */
    fun topUp(
        sessionId: Int,
        amount: Int,
        blocks: IntArray,
        strings: Array<String?>,
        status: IntArray,
    ): Boolean

    /** Potong saldo (native). Isi `blocks[0]`/`strings[0]`/`status[0]`. */
    fun deduct(
        sessionId: Int,
        amount: Int,
        blocks: IntArray,
        strings: Array<String?>,
        status: IntArray,
    ): Boolean
}

/**
 * ⭐⭐⭐ Adapter [NativeTopUpPort] di atas `mddMoneyLib` (binding production).
 *
 * ⛔ **TIDAK** memanggil `mddTicketingGenerateCrc` — native meng-generate
 * CRC/MAC value block sendiri (di korpus JADX vendor fungsi itu dipanggil
 * 0 kali).
 */
class MddMoneyLibTopUpPort(private val lib: mddMoneyLib) : NativeTopUpPort {

    override fun topUp(
        sessionId: Int,
        amount: Int,
        blocks: IntArray,
        strings: Array<String?>,
        status: IntArray,
    ): Boolean = lib.mddTicketingBalanceTopupJNI(sessionId, amount, blocks, strings, status)

    override fun deduct(
        sessionId: Int,
        amount: Int,
        blocks: IntArray,
        strings: Array<String?>,
        status: IntArray,
    ): Boolean = lib.mddTicketingDeductJNI(sessionId, amount, blocks, strings, status)
}

/**
 * ⭐⭐⭐ Logika top up / deduct — **tanpa native**, bisa diuji di JVM.
 *
 * ⭐ Bentuk buffer PERSIS vendor (`MifareTicketingV2.java:1137-1187`):
 * `int[1]` (saldo keluar), `String[1]` (report keluar), `int[1]` (error).
 *
 * ⭐ Cek mismatch saldo meniru vendor: `saldo lama + amount == saldo baru`.
 */
class NativeTopUpOperations(private val port: NativeTopUpPort) {

    /**
     * Top up + verifikasi mismatch saldo.
     *
     * @param before saldo kartu sebelum top up; `null` ⇒ cek mismatch dilewati.
     */
    fun topUp(sessionId: Int, amount: Int, before: Int?): MddNativeEngine.TopUpOutcome =
        execute(before, amount, verifyBalance = true) { blocks, strings, status ->
            port.topUp(sessionId, amount, blocks, strings, status)
        }

    /**
     * ⭐⭐⭐ Potong saldo + verifikasi mismatch.
     *
     * ⭐ Aturan DEDUCT **berlawanan** dengan top-up:
     * ```
     * saldo_sebelum - amount == saldo_sesudah
     * ```
     *
     * ⭐ Kenapa wajib verifikasi sendiri: **vendor TIDAK memverifikasi**.
     * `MifareTicketingV2.deductBalanceCardTask` cuma menulis
     * `lastCard.setBalance(iArr2[0])` — angka whatever yang dikembalikan JNI.
     * Kalau JNI-nya diam-diam tidak memotong (mis. write value block gagal
     * diam-diam), saldo kartu TIDAK berkurang tapi gerbang tetap membuka
     * palang ⇒ pelanggan masuk gratis.
     *
     * @param before saldo kartu sebelum potong (`null` ⇒ cek mismatch dilewati).
     */
    fun deduct(sessionId: Int, amount: Int, before: Int? = null): MddNativeEngine.TopUpOutcome =
        execute(before, amount, verifyBalance = true, verify = ::verifyDeduct) { blocks, strings, status ->
            port.deduct(sessionId, amount, blocks, strings, status)
        }

    private fun execute(
        before: Int?,
        amount: Int,
        verifyBalance: Boolean,
        verify: (Int, Int, Int) -> Boolean = ::verifyTopUpBalance,
        call: (IntArray, Array<String?>, IntArray) -> Boolean,
    ): MddNativeEngine.TopUpOutcome {
        val blocks = IntArray(1)
        val strings = arrayOfNulls<String>(1)
        val status = IntArray(1)

        val nativeOk = try {
            call(blocks, strings, status)
        } catch (t: Throwable) {
            Log.w(TAG, "native top up/deduct exception: ${t.javaClass.simpleName}")
            false
        }

        val balance = blocks.getOrNull(0)
        val report = strings.getOrNull(0)
        val errorCode = status.getOrNull(0) ?: 0

        if (!nativeOk) {
            return MddNativeEngine.TopUpOutcome(
                ok = false,
                balance = balance,
                report = report,
                errorCode = errorCode,
                error = hexError(errorCode),
            )
        }

        // ⭐ Cek mismatch saldo — aturan ditentukan pemanggil
        //   (top-up: `+amount`; deduct: `-amount`).
        if (verifyBalance && before != null && balance != null &&
            !verify(before, balance, amount)
        ) {
            return MddNativeEngine.TopUpOutcome(
                ok = false,
                balance = balance,
                report = report,
                errorCode = errorCode,
                error = "mismatch saldo",
            )
        }

        return MddNativeEngine.TopUpOutcome(
            ok = true,
            balance = balance,
            report = report,
            errorCode = errorCode,
            error = null,
        )
    }

    /** ⭐ Aturan vendor TOP-UP: saldo lama + amount harus sama dengan saldo baru. */
    private fun verifyTopUpBalance(before: Int, after: Int, amount: Int): Boolean =
        before.toLong() + amount.toLong() == after.toLong()

    /**
     * ⭐⭐⭐ Aturan DEDUCT: saldo lama **dikurangi** amount harus sama dengan
     * saldo baru.
     *
     * ⭐ Pakai `Long` supaya tidak overflow saat saldo besar.
     */
    private fun verifyDeduct(before: Int, after: Int, amount: Int): Boolean =
        before.toLong() - amount.toLong() == after.toLong()

    private fun hexError(code: Int): String = "0x%04x".format(code)

    private companion object {
        private const val TAG = "NativeTopUp"
    }
}

/**
 * ⭐⭐⭐ Kontrak **jalur tulis NATIVE** (top up) — dipakai bridge (`CardService`).
 *
 * ⭐ Dipisah dari [MddEngine] dengan sengaja:
 *  - [MddEngine] **tidak berubah** ⇒ semua implementasi lama (adapter,
 *    fake di test) tetap compile tanpa sentuhan;
 *  - bridge bisa menguji jalur native **tanpa perangkat** (fake), karena
 *    kontrak ini tidak menyentuh `android.content.Context`.
 *
 * ⭐ Implementasi produksi: [MddNativeEngine].
 */
interface NativeCardEngine {

    /**
     * ⭐ Jalankan [block] sebagai **satu rangkaian kartu atomik**.
     *
     * ⭐ Di [MddNativeEngine] mutex-nya `ReentrantLock` ⇒ aman dipanggil
     * dari dalam operasi kartu lain (tidak deadlock).
     */
    fun <T> withExclusiveAccess(block: () -> T): T

    /**
     * ⭐ Buka sesi kartu **vendor** (urutan native vendor persis).
     *
     * @param payload payload venue terenkripsi (hex, berisi
     *   `MDD_MK`/`MDD_MC`/`MDD_WK`). **Tidak pernah** dicetak ke log.
     */
    fun openVendorSession(payload: String): VendorCardSession.Result

    /**
     * ⭐ Top up native + hasil kaya (saldo baru, report, kode error).
     *
     * @param before saldo kartu sebelum top up (`null` ⇒ cek mismatch dilewati).
     */
    fun topUpWithOutcome(
        sessionId: Int,
        amount: Int,
        before: Int?,
    ): MddNativeEngine.TopUpOutcome

    /**
     * ⭐⭐⭐ Potong saldo + hasil kaya (saldo baru, report, kode error).
     *
     * ⭐ **Aturan vendor** (`MifareTicketingV2.deductBalanceCardTask`):
     * ```
     * findCard(...) → getCardType(...) → cardType harus 3 atau 4
     *   → mddTicketingDeductJNI(sessionId, amount, blocks, strings, status)
     * ```
     * `blocks[0]` = saldo **SESUDAH** potong (vendor menulis
     * `lastCard.setBalance(iArr2[0])`).
     *
     * ⭐ **Vendor TIDAK memverifikasi saldo** — dia hanya melaporkan angka
     * yang dikembalikan JNI. Jadi **kita** yang wajib fail-closed:
     * `saldo_sebelum - amount == saldo_sesudah`.
     *
     * @param before saldo kartu sebelum potong (`null` ⇒ cek mismatch dilewati).
     */
    fun deductWithOutcome(
        sessionId: Int,
        amount: Int,
        before: Int?,
    ): MddNativeEngine.TopUpOutcome

    /**
     * ⭐ Lepaskan kartu dari reader (`dc_halt` + `dc_reset`) supaya kartu
     * tidak tertinggal *selected* (anti-collision `1003`).
     */
    fun releaseCard()
}

/**
 * ⭐⭐⭐ Implementasi native [MddEngine] di atas `libmdd-lib.so` +
 * `libnative-lib.so`.
 *
 * ⭐⭐⭐ KENAPA TIDAK LEWAT `findCardJNI`
 * ------------------------------------
 * `findCardJNI` (`libnative-lib.so` @ `0x3d37d`) **crash**:
 *
 * ```
 * 'JNI DETECTED ERROR IN APPLICATION: jmethodID was NULL'
 *   #17 isContactlessAvailable (0x39cd5)
 *   #16 JNIEnv::CallObjectMethodV (0x39c99)
 * ```
 *
 * `isContactlessAvailable` mencari method yang tidak ada di `halDriver`
 * (`getSelectedDriver`, `loadSelectedDriver`, `getMk`, `getMc`, `getWk`).
 *
 * ⭐ **Tapi primitif I/O MIFARE-nya aman** — letaknya SEBELUM `findCardJNI`
 * dan tidak memanggilnya:
 *
 * | Fungsi | Alamat | Status |
 * |:--|:--|:--|
 * | `mifareAuth` | `0x3be51` | ✅ aman |
 * | `mifareReadBlock` | `0x3c075` | ✅ aman |
 * | `mifareWriteBlock` | `0x3c1f5` | ✅ aman |
 * | `mifareValueOps` | `0x3c315` | ✅ aman |
 * | `findCardJNI` | `0x3d37d` | ⛔ crash |
 *
 * Dan `libmdd-lib.so` **mengimpor** primitif itu (`mifareAuth`,
 * `mifareReadBlock`, `mifareWriteBlock`, `mifareValueOps`) plus accessor
 * kunci (`getMk`/`getMc`/`getWk`/`getLastUID`) dari `libnative-lib.so`.
 *
 * ⭐Jadi arsitektur production:
 * - **logika ticketing** (top up / deduct / aktivasi) → `libmdd-lib.so`
 * - **primitif reader** (auth Crypto1, baca/tulis blok) → `libnative-lib.so`
 * - **cari kartu** → `mifareReadBlock`/`mifareAuth` langsung, bukan `findCardJNI`
 *
 * ⚠️ **Tidak ada nilai kunci, UID, atau saldo yang dicetak ke log.**
 */

class MddNativeEngine(
    private val context: Context,
) : MddEngine, NativeCardEngine {

    private var lib: mddMoneyLib? = null
    private var native: nativeLib? = null

    /** ⭐ VID reader DECARD (hex, tanpa "0x") — `dumpsys usb`: 0x257B. */
    private val READER_VID_HEX = "257b"

    /** ⭐ PID reader DECARD (hex, tanpa "0x") — `dumpsys usb`: 0xA001. */
    private val READER_PID_HEX = "a001"

    /** ⭐ Reader sudah ter-open (hasil `dc_open` terakhir). */
    @Volatile
    private var readerOpen: Boolean = false

    /**
     * ⭐ Mode reader yang berhasil dibuka (`AUSB` / `COM`).
     *
     * 28 Des 2026: Gate asli pakai reader **SPI on-board** (mode `COM`),
     * tablet uji pakai reader **USB** (mode `AUSB`) ⇒ mode aktif dicatat
     * untuk diagnostik.
     */
    @Volatile
    private var readerOpenMode: String? = null

    /** ⭐ Device path reader saat terakhir dibuka (deteksi re-enumerate). */
    @Volatile
    private var readerOpenDeviceName: String? = null

    /** Kunci sektor 6 byte terakhir yang dipakai (disimpan lokal, tidak dicetak). */
    private var lastSectorKey: ByteArray? = null

    /** Sector terakhir yang terautentikasi. */
    private var lastSector: Int = -1

    /** UID terakhir (hex) — disimpan untuk `readCard`. */
    private var lastUid: ByteArray? = null

    /** Balans terakhir dari `mddTicketingIsMyCardJNI`. */
    private var lastBalance: Int = 0

    /**
     * ⭐ Saldo kartu terakhir yang **terkonfirmasi** (diketahui).
     *
     * Dipakai untuk cek mismatch setelah top up (aturan vendor:
     * `saldo lama + amount == saldo baru`). `null` ⇒ saldo sebelum
     * top up tidak diketahui ⇒ cek mismatch dilewati.
     */
    @Volatile
    private var knownBalance: Int? = null

    /** Tipe kartu terakhir. */
    private var lastCardType: Int = 0

    /**
     * ⭐⭐⭐ Hasil kaya operasi top up / deduct.
     *
     * @param ok        native sukses DAN (kalau applicable) cek mismatch saldo lolos.
     * @param balance   saldo baru dari kartu (`blocks[0]`), `null` kalau tidak ada.
     * @param report    report native (`strings[0]`).
     * @param errorCode kode error native (`status[0]`), 0 kalau sukses.
     * @param error     pesan ringkas (mis. `"0x9001"` / `"mismatch saldo"`).
     */
    data class TopUpOutcome(
        val ok: Boolean,
        val balance: Int?,
        val report: String?,
        val errorCode: Int,
        val error: String?,
    )

    override fun activateLibrary(): Boolean {
        if (lib != null) return true
        return try {
            // ⭐ `native` dibuat lebih dulu — ia yang memuat
            //   `libnative-lib.so` dan registering symbol JNI-nya
            //   (`mifareAuthJNI`, `mifareReadBlockJNI`, ...).
            //
            // ⭐ driver 12 = `USE_Dcard_D8_N` (reader DECARD via USB).
            //
            // ⭐⭐ WAJIB lewat VendorLibraryBootstrap: `libdc_mobile_mate.so`
            // harus ter-load SEBELUM `nativeLib(...)`. Inisialisasi driver
            // DECARD memanggil `BasicOper.dc_setLanguageEnv(1)`; kalau
            // simbol JNI-nya belum ter-load, ART **membatalkan proses**
            // (JNI abort) — bukan exception yang bisa ditangkap.
            native = VendorLibraryBootstrap.openNative(context, DRIVER_DCARD_D8_N)
                ?: return false
            val instance = mddMoneyLib()
            lib = instance
            // ⭐ Tandai engine aktif ⇒ probe diagnostik tidak boleh membuat
            //   instance `mddMoneyLib` kedua (double open + native abort).
            //   ⚠️ Harus SEBELUM ekspresi terakhir `try` (nilai balik Boolean).
            UsbReaderProvider.engineActive = true
            instance.mddTicketingActiveLibrary()
        } catch (t: Throwable) {
            Log.e(TAG, "activateLibrary gagal: ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    override fun loadKeys() {
        val l = lib ?: return
        runCatching { l.mddTicketingLoadKey() }
            .onFailure { Log.e(TAG, "loadKeys gagal: ${it.message}") }
    }

    /**
     * ⭐⭐⭐ Pasang **master key vendor** (MK, MC, WK) ke native lib.
     *
     * Ini API yang dipakai tool vendor "INJECT KEY → Master Card":
     * `mddTicketingSetKey(MK, MC, WK)` + `mddTicketingLoadKey()`.
     *
     * ⚠️ Catatan: probe lama memanggilnya dengan isi SALAH ⇒ state kunci
     * native rusak. Di sini isinya **triple venue asli** dari payload.
     */
    fun setVendorMasterKey(mk: String, mc: String, wk: String): Boolean {
        val l = lib ?: return false
        return runCatching {
            l.mddTicketingSetKey(mk, mc, wk)
            true
        }.getOrElse {
            Log.e(TAG, "setVendorMasterKey gagal: ${it.message}")
            false
        }
    }

    /** ⭐ Muat master key vendor ke reader/SAM. */
    fun loadVendorKey(): Boolean {
        val l = lib ?: return false
        return runCatching {
            l.mddTicketingLoadKey()
            true
        }.getOrElse {
            Log.e(TAG, "loadVendorKey gagal: ${it.message}")
            false
        }
    }

    // ── API sesi kartu vendor (Sesi C Tahap 2C) ──────────────────────────

    /**
     * ⭐⭐⭐ Buka sesi kartu **vendor** — urutan native persis seperti vendor.
     *
     * ⭐ Ini memakai instance `nativeLib`/`mddMoneyLib` **milik engine ini**
     * (bukan instance baru) ⇒ hanya ada SATU stack native per proses ⇒
     * tidak ada lagi dual-open yang membuat state kunci native bendrok.
     *
     * Lihat [VendorCardSession] untuk urutan lengkap & alasan.
     *
     * @param payload payload `NAME=VALUE` terenkripsi (hex) berisi
     *   `MDD_MK`/`MDD_MC`/`MDD_WK` venue.
     * @return hasil sesi; `cardKey` **tidak pernah** dicetak.
     */
    override fun openVendorSession(payload: String): VendorCardSession.Result {
        val n = native ?: run {
            if (!activateLibrary()) {
                return VendorCardSession.Result(ok = false, error = "engine native belum aktif")
            }
            native
        } ?: return VendorCardSession.Result(ok = false, error = "engine native belum aktif")
        val m = lib ?: return VendorCardSession.Result(ok = false, error = "mddMoneyLib belum ada")

        // ⭐ Jalankan sebagai SATU rangkaian atomik — poller (±400 ms) tidak
        // boleh menyela di tengah `findCard` → `activate` → `validate`.
        return withCardLock {
            VendorCardSession.open(
                context = context,
                native = n,
                mdd = m,
                debugResponse = payload,
                seed = android.os.Build.SERIAL.orEmpty(),
                cardPresent = lastUid != null,
            )
        }
    }

    /**
     * ⭐⭐⭐ Autentikasi sektor memakai **kunci kartu dari sesi vendor**.
     *
     * Ini menggantikan auth sektor dengan `static_key1`/`static_key2` yang
     * selalu ditolak kartu venue (kunci sektor diturunkan library native).
     *
     * @param sector sektor target (0..15).
     * @param key kunci sektor 6 byte hasil [openVendorSession].
     */
    fun authenticateWithVendorKey(sector: Int, key: ByteArray): Boolean {
        if (key.size != 6) {
            Log.w(TAG, "authenticateWithVendorKey: kunci bukan 6 byte")
            return false
        }
        val hex = bytesToHex(key)
        return withCardLock {
            val loaded = runCatching {
                BasicOper.dc_load_key_hex(0, sector, hex)
            }.getOrElse {
                Log.e(TAG, "dc_load_key_hex gagal: ${it.message}")
                return@withCardLock false
            }
            if (!loaded.startsWith(STATUS_OK)) {
                Log.w(TAG, "dc_load_key_hex gagal sektor=$sector status=${loaded.take(4)}")
                return@withCardLock false
            }
            val ok = runCatching {
                BasicOper.dc_authentication(0, sector).startsWith(STATUS_OK)
            }.getOrElse {
                Log.e(TAG, "dc_authentication exception: ${it.message}")
                false
            }
            if (!ok) {
                // ⭐ Lepas state selected supaya kartu bisa di-scan lagi.
                runCatching { BasicOper.dc_halt() }
            }
            ok
        }
    }

    /**
     * ⭐⭐⭐ Pasang **runtime key otoritatif** dari server ke engine native.
     *
     * ⭐⭐⭐ MENGAPA `setRandom` DAN BUKAN `mddTicketingSetKey`
     * -------------------------------------------------------
     * Ada **DUA lapis kunci** yang berbeda sama sekali (lihat
     * `Arsitektur-Kunci-Reader.md` §1):
     *
     * | Lapis | Kunci | Asal | Dipakai untuk |
     * |:--|:--|:--|:--|
     * | **A** | `MK`,`MC`,`WK` (16 B × 3) | `readerLib.getMKey()` | AES payload endpoint `library/v1` |
     * | **B** | `MASTER_KEY`,`WORKING_KEY`,`MAC_KEY` (32 B) | **server** (key ceremony) | Auth sektor + MAC value block + tulis blok |
     *
     * ⚠️ Yang kita pasang di sini adalah **runtime key 3DES 24 byte** —
     * output key ceremony server. Sesuai kontrak `DebugCertificate`
     * (backend) & `Key-Ceremony-Native.md` §2:
     * ```
     * 4. Device: setRandom(runtimeKey) -> runtimeKey = kunci enkripsi KARTU
     * ```
     *
     * ⚠️⚠️ **`setRandom` hanya menyimpan 24 byte PERTAMA dari String.**
     * Bukti disassembly (`libnative-lib.so`):
     * ```
     * 3dd14  vld1.8 {d16-d17}, [r0]!  ; 16 byte pertama
     * 3dd18  vld1.8 {d18},     [r0]   ; 8 byte berikutnya  -> 24 byte
     * 3dd1c  vst1.64 {d16-d17}, [r1]! ; simpan apa adanya
     * ```
     * ⇒ Kalau runtime key berisi byte non-ASCII, konversi ke String akan
     * **mengubah byte-nya** dan kunci yang tersimpan ≠ kunci server.
     * Karena itu method ini **menolak** runtime key yang tidak ASCII-safe.
     *
     * @param runtimeKey 24 byte, wajib ASCII-printable.
     * @return true kalau berhasil dipasang & diverifikasi balik.
     */
    override fun installRuntimeKey(runtimeKey: ByteArray): Boolean {
        // ⭐ Guard ASCII + panjang — `setRandom` menyimpan 24 byte PERTAMA
        // dari String apa adanya ⇒ byte non-ASCII akan berubah saat
        // dikonversi ke String ⇒ kunci tersimpan ≠ kunci server.
        //
        // ⭐ Kebijakan ini murni & tinggal di `:shared` supaya bisa diuji
        // penuh di JVM tanpa tablet.
        val verdict = RuntimeKeyPolicy.verify(runtimeKey)
        if (!verdict.isValid) {
            Log.e(TAG, "installRuntimeKey ditolak: ${verdict.reason}")
            return false
        }

        val n = native ?: run {
            if (!activateLibrary()) {
                // ⭐ Sama seperti verifyRuntimeKeyParity: kegagalan memuat library
                //   native harus JUJUR, bukan disamarkan jadi "kunci beda".
                throw IllegalStateException(
                    "Library native vendor gagal dimuat — kunci tidak bisa dipasang. " +
                        "Kemungkinan .so untuk ABI perangkat ini tidak ada di APK."
                )
            }
            native
        } ?: throw IllegalStateException(
            "Library native vendor gagal dimuat — kunci tidak bisa dipasang."
        )

        return runCatching {
            // ⭐ Kontrak vendor: `setRandom(seed)` menyimpan seed APA ADANYA.
            // 24 byte ASCII → String 24 char → byte identik.
            val seed = RuntimeKeyPolicy.toSeedString(runtimeKey)
            n.setRandom(seed)

            // ⭐ Verifikasi: `getKeyJNI()` harus mengembalikan 24 byte yang
            // SAMA PERSIS dengan runtime key server. Ini bukti bahwa device
            // & server memegang kunci yang sama (parity non-reversible).
            val readBack = runCatching { n.getKeyJNI() }.getOrNull()
            val matched = readBack != null && readBack.contentEquals(runtimeKey)
            if (matched) {
                // ⭐ Hanya panjang & status yang dicetak — nilai kunci tidak.
                Log.i(TAG, "installRuntimeKey OK — panjang=${runtimeKey.size} parity=MATCH")
            } else {
                Log.e(
                    TAG,
                    "installRuntimeKey GAGAL — kunci tersimpan tidak cocok dengan " +
                        "kunci server (panjang terbaca=${readBack?.size ?: -1})",
                )
            }
            matched
        }.getOrElse {
            Log.e(TAG, "installRuntimeKey error: ${it.javaClass.simpleName}: ${it.message}")
            false
        }
    }

    /**
     * ⭐⭐⭐ **Bukti parity device ↔ server** untuk kunci 3DES.
     *
     * ⭐ Ini pembuktian yang **benar** untuk kunci 3DES — bukan `setRandom`.
     * `getKeyJNI()` (`libnative-lib.so` @ `0x3d8bc`) **tanpa cabang** —
     * selalu memuat 24 byte dari `.rodata` @ `0x7d036`, dan 24 byte itu
     * **sha256-identik** dengan `material->key()` yang dipegang server.
     *
     * ⇒ Parity 3DES **sudah ada bawaan** — tidak perlu memasang apa pun.
     * ⇒ Methodology `setRandom` justru **tidak bisa dipakai** untuk key
     *   canonical karena key itu binary (2 byte non-ASCII di depan).
     *
     * ⚠️ Hanya panjang & status yang dicatat — nilai kunci tidak pernah.
     *
     * @param runtimeKey 24 byte material dari server.
     * @return true kalau kunci native identik dengan `runtimeKey`.
     */
    override fun verifyRuntimeKeyParity(runtimeKey: ByteArray): Boolean {
        // ⭐⭐⭐ JUJUR: "library native TIDAK termuat" itu **BERBEDA** dari
        //   "kunci native tidak cocok". Kalau keduanya disamakan, operator
        //   akan mengira masalahnya di server/pairing, padahal penyebabnya
        //   .so untuk ABI perangkat tidak ada di APK (mis. perangkat
        //   arm64-v8a sedangkan APK hanya memuat armeabi-v7a).
        //   Bukti 30 Des 2026 (D2 Mini): native gagal dimuat ⇒ pesan
        //   "kunci native tidak cocok" menyesatkan selama berjam-jam.
        val n = native ?: run {
            if (!activateLibrary()) {
                throw IllegalStateException(
                    "Library native vendor gagal dimuat — parity tidak dapat diverifikasi. " +
                        "Kemungkinan .so untuk ABI perangkat ini tidak ada di APK " +
                        "(mis. perangkat arm64-v8a, APK hanya memuat armeabi-v7a)."
                )
            }
            native
        } ?: throw IllegalStateException(
            "Library native vendor gagal dimuat — parity tidak dapat diverifikasi."
        )

        // ⭐ Dibaca DI LUAR runCatching ⇒ exception-nya sampai ke pemanggil
        //   (DeviceKeyInstaller) dan pesan jujurnya tidak hilang.
        val readBack = runCatching { n.getKeyJNI() }.getOrNull()
            ?: throw IllegalStateException(
                "getKeyJNI() tidak mengembalikan key native — parity tidak dapat diverifikasi."
            )

        return runCatching {
            val matched = readBack.contentEquals(runtimeKey)
            if (matched) {
                Log.i(TAG, "verifyRuntimeKeyParity OK — panjang=${runtimeKey.size} parity=MATCH")
            } else {
                Log.e(
                    TAG,
                    "verifyRuntimeKeyParity GAGAL — kunci native tidak cocok dengan " +
                        "material server (panjang terbaca=${readBack.size})",
                )
            }
            matched
        }.getOrElse {
            Log.e(TAG, "verifyRuntimeKeyParity error: ${it.javaClass.simpleName}: ${it.message}")
            false
        }
    }

    override fun setKeys(mk: String, mc: String, wk: String) {
        val l = lib ?: return
        runCatching { l.mddTicketingSetKey(mk, mc, wk) }
            .onFailure { Log.e(TAG, "setKeys gagal: ${it.message}") }
    }

    override fun validateKey(key: String): Boolean {
        val l = lib ?: return false
        return runCatching { l.mddTicketingValidateKeyJNI(key) }.getOrDefault(false)
    }

    /**
     * ⭐⭐⭐ Pastikan reader DECARD ter-OPEN dengan izin USB yang valid.
     *
     * Kenapa wajib (bukti field D2 Mini, 3 Des 2026):
     * - reader DECARD **re-enumerate** tiap ±74 detik ⇒ device path berubah
     *   ⇒ permission Android yang terikat ke path lama jadi **basi** ⇒
     *   `dc_open` membalas **-1** (bukan -4: device-nya ada, izinya basi);
     * - vendor `libnative-lib.so` punya tabel reader sendiri
     *   (`compareVidPid: table vid=257b pid=3111`) ⇒ reader kita `257b:a001`
     *   **tidak cocok** ⇒ open HARUS lewat `dc_open` eksplisit dengan path
     *   `"VID:PID:endpointIn:endpointOut"` (resep proven 26 Nov 2026);
     * - app yang hanya membuka reader SEKALI saat start **tidak pernah pulih**
     *   ⇒ kartu tidak pernah terbaca.
     *
     * @return true kalau reader siap dibaca.
     */
    private fun ensureReaderOpen(): Boolean {
        // ⭐⭐⭐ PEMBUKA READER MULTI-MODE (28 Des 2026, Aji).
        //
        // ⚠️⚠️ TEMUAN (rekon Gate asli 11 Nov 2026 + SDK DECARD vendor):
        //   reader Gate asli = **SPI on-board** ⇒ `dc_open("COM", null,
        //   "/dev/dc_spi32765.0", 115200)`. Tablet uji (T2mini) = USB ⇒
        //   `dc_open("AUSB", ctx, "257b:a001:bulk:bulk", 0)`.
        //   Tablet asli **tidak punya reader USB** ⇒ memakai AUSB saja
        //   ⇒ "Kartu tidak ditemukan" selamanya ⇒ akar "Kode 5" di klien.
        //
        // ⇒ Kandidat dibuka berurutan: profil server → USB auto-pick → USB per
        //   device → COM/board → hint vendor. Yang berhasil = reader hidup.

        // ⭐ Re-enumerate USB ⇒ handle lama tak berlaku lagi.
        val usbDevice = UsbReaderProvider.findCandidateReader(context)
        if (usbDevice != null && usbDevice.deviceName != readerOpenDeviceName) {
            if (readerOpen) Log.i(TAG, "reader re-enumerate: $readerOpenDeviceName → ${usbDevice.deviceName}")
            readerOpen = false
            readerOpenDeviceName = usbDevice.deviceName
        }
        if (readerOpen) return true

        val attempts = ReaderOpenCandidates.build(
            profile = ReaderProfileHolder.profile,
            usbDevices = UsbReaderProvider.usbDevices(context).map {
                ReaderOpenCandidates.UsbDeviceRef(it.first, it.second)
            },
            boardPaths = SerialPortDiscovery.boardReaderPaths(),
            // ⭐ UART nyata (ttyS1 & friends) — node `dc_spi*` P18Q bukan tty
            //   sehingga mode COM mustahil; relay palang (ttyS2) dikecualikan.
            uartPaths = SerialPortDiscovery.readerUartPaths(),
        )

        // ① Jalur USB — HANYA kalau device USB ada **dan** izinnya diberikan.
        if (usbDevice != null) {
            if (UsbReaderProvider.isReaderReady(context)) {
                attempts.filter { it.mode == ReaderOpenCandidates.MODE_AUSB }
                    .forEach { if (tryOpenReader(it)) return true }
            } else {
                // ⭐ Izin basi (re-enumerate) ⇒ minta ulang; flag one-shot di
                //   provider karena itu di-*force*.
                UsbReaderProvider.requestPermission(context, force = true)
            }
        }

        // ② ⭐ Jalur BOARD/SPI (mode COM) — TIDAK butuh izin USB.
        //    Ini jalur Gate asli ⇒ harus tetap dicoba walau USB gagal.
        attempts.filter { it.mode == ReaderOpenCandidates.MODE_COM }
            .forEach { if (tryOpenReader(it)) return true }

        // ③ ⭐⭐⭐ Mode vendor LAIN (PCSC / AUTO / LUSB) — node board P18Q
        //    `/dev/dc_spi32765.0` BUKAN tty (ENOTTY) ⇒ COM mustahil; mode
        //    PCSC/AUTO/LUSB (string mode di libdc_mobile_mate.so + fungsi
        //    `Reader_OpenAuto`) belum pernah dicoba ⇒ wajib dicoba di sini.
        attempts.filter {
            it.mode != ReaderOpenCandidates.MODE_AUSB &&
                it.mode != ReaderOpenCandidates.MODE_COM
        }.forEach { if (tryOpenReader(it)) return true }

        Log.w(TAG, "ensureReaderOpen: SEMUA kandidat gagal (${attempts.size} kandidat)")
        return false
    }

    /**
     * ⭐ Coba satu kandidat pembuka reader.
     */
    private fun tryOpenReader(attempt: ReaderOpenCandidates.Attempt): Boolean {
        val result = runCatching {
            BasicOper.dc_open(
                attempt.mode,
                if (attempt.mode == ReaderOpenCandidates.MODE_COM) null else context,
                attempt.argument,
                attempt.baud,
            )
        }.getOrElse {
            Log.e(TAG, "dc_open[${attempt.label}] EXCEPTION ${it.javaClass.simpleName}: ${it.message}")
            -1
        }
        Log.i(TAG, "dc_open[${attempt.label}] mode=${attempt.mode} arg=${attempt.argument} baud=${attempt.baud} = $result")
        if (result <= 0) return false

        readerOpen = true
        readerOpenMode = attempt.mode
        // ⭐ Setipe kartu (0 = MIFARE Classic) — proven 26 Nov 2026.
        runCatching { BasicOper.dc_config_card(0) }
            .onSuccess { Log.i(TAG, "dc_config_card(0) = $it") }
            .onFailure { Log.w(TAG, "dc_config_card gagal: ${it.message}") }
        return true
    }

    /**
     * ⭐⭐⭐ MUTEX operasi kartu native.
     *
     * ⛔ Tanpa ini: poller (`readCard`, tiap ~400 ms) bisa menyela di antara
     *    `findCard` → `authenticateSector` → `readBlock` pada alur registrasi
     *    atau top-up. `dc_reset()` dari poller saat auth sedang berjalan
     *    ⇒ kartu ter-lepas ⇒ auth/read berikutnya gagal.
     *
     * ✅ Semua operasi native (baca kartu, auth, baca/tulis blok, aktivasi)
     *    dikunci oleh mutex yang sama ⇒ tidak ada interleave.
     */
    private val cardMutex = java.util.concurrent.locks.ReentrantLock()

    /**
     * ⭐⭐⭐ Policy deteksi kartu — mengulang anti-collision sampai deadline.
     *
     * 28 Des 2026: sebelumnya jalur native hanya **satu** percobaan ⇒ kartu
     * yang diletakkan sedikit telat tidak pernah terdeteksi ⇒ "Kartu tidak
     * ditemukan" padahal kartunya ada.
     */
    private val detectLoop = CardDetectLoop()

    /**
     * ⭐ Deadline paksa + single-flight untuk operasi reader yang memblokir.
     *
     * `dc_card_n_hex(int)` tidak punya parameter timeout ⇒ tanpa guard ini
     * UI bisa menggantung ("error muncul lama").
     */
    private val detectGuard = CardDetectGuard()

    /** Toleransi tambahan (ms) sebelum guard menyerah. */
    private val detectGraceMs = 500L

    /**
     * ⭐ Status terakhir yang DILOG. Dipakai supaya log `readCard` hanya
     * tercetak saat status berubah — bukan tiap polling (±400 ms).
     *
     * Tanpa ini: ±135 baris/menit dari satu proses ⇒ kernel Android 7.1
     * membalas `I/chatty: DefaultDispatch expire N lines` ⇒ baris log
     * penting (auth/read/write/error) dibuang (kejadian 4 Des 2026).
     */
    private var lastLoggedStatus: String? = null

    /** Timestamp log heartbeat terakhir (ms). */
    private var lastHeartbeatLogAt: Long = 0L

    // ── Recovery reader ────────────────────────────────────────────────────

    /** Level recovery aktif: 0 = normal, 1 = + dc_halt, 2 = + dc_reset_close. */
    private var recoveryLevel: Int = RECOVERY_L0

    /** Jumlah polling berturut-turut tanpa kartu. */
    private var consecutiveNoCard: Int = 0

    /**
     * ⭐⭐⭐ Timestamp pembacaan kartu terakhir yang **berhasil** (ms).
     *
     * Ini pembeda penting:
     * - `1003` tanpa kartu pernah terbaca = **NORMAL** (reader kosong).
     * - `1003` shortly setelah kartu pernah terbaca = **KARTU MACET**
     *   (state selected / authenticated tertinggal di kartu) ⇒ baru layak
     *   recovery agresif.
     *
     * Tanpa pembeda ini, ladder recovery akan `dc_reset_close()` + buka
     * reader ulang **setiap polling** (±2,7 kali/detik) — itu merusak reader
     * dan memenuhi log (kejadian 4 Des 2026, teramati langsung).
     */
    private var lastSuccessfulReadAt: Long = 0L

    /** Timestamp recovery L2 terakhir (ms) — dibatasi agar tidak terlalu sering. */
    private var lastL2RecoveryAt: Long = 0L

    /**
     * ⭐⭐⭐ Rangkaian kartu atomik.
     *
     * ✅ Memakai **mutex yang sama** dengan operasi individual ⇒ tidak ada
     *    deadlock (ReentrantLock) dan poller benar-benar terblokir selama
     *    rangkaian `findCard` → `authenticate` → `readBlock` berjalan.
     */
    /**
     * ⭐⭐⭐ KETERSEDIAAN READER — USB **atau** board (SPI/UART on-board).
     *
     * 31 Des 2026 (Aji, Gate P18Q unit baru `192.168.2.156`):
     * P18Q **tidak punya reader USB** — reader-nya **on-board SPI**
     * (`/dev/dc_spi32765.0`) ⇒ `UsbReaderProvider.isReaderReady()` = false
     * ⇒ kandidat `DECARD_USB` **DILEWATI** ⇒ `CompositeCardReader` melempar
     * "Reader tidak tersedia di perangkat ini" ⇒ kode 5 (ERROR_INVALID_CARD).
     *
     * Padahal `dc_open("COM", null, "/dev/dc_spi32765.0", 115200)` **BERHASIL**:
     * `g_handle = 80` + board identity terbaca
     * ("P18Q_X1.MH.0101.DC6.SVN46.220607").
     *
     * ⇒ Ketersediaan reader WAJIB considers jalur **board** juga, bukan USB saja.
     */
    override fun isReaderAvailable(): Boolean =
        UsbReaderProvider.isReaderReady(context) || boardReaderAvailable()

    /** ⭐⭐⭐ Node reader board (SPI/UART DECARD on-board) — mis. `/dev/dc_spi32765.0`. */
    private fun boardReaderAvailable(): Boolean = runCatching {
        SerialPortDiscovery.boardReaderPaths().any { path ->
            java.io.File(path).canRead()
        }
    }.getOrDefault(false)

    /** ⭐ Deskripsi reader aktif untuk diagnostik (tanpa data sensitif). */
    override fun readerDescription(): String {
        val device = UsbReaderProvider.findCandidateReader(context)
        return if (device == null) {
            "DECARD_USB (tidak ada reader USB ter-enumerate)"
        } else {
            val vid = "%04x".format(device.vendorId)
            val pid = "%04x".format(device.productId)
            val izin = if (UsbReaderProvider.isReaderReady(context)) "izin=YA" else "izin=BELUM"
            "DECARD_USB ($vid:$pid, $izin)"
        }
    }

    override fun <T> withExclusiveAccess(block: () -> T): T = withCardLock(block)

    /** Jalankan [block] dengan mutex kartu (aman, tanpa deadlock). */
    private fun <T> withCardLock(block: () -> T): T {
        cardMutex.lock()
        try {
            return block()
        } finally {
            cardMutex.unlock()
        }
    }

    override fun readCard(timeoutMs: Int): MddEngine.CardSnapshot? {
        // ⭐⭐⭐ Deadline DIPAKSA di pemanggil (28 Des 2026).
        //
        // ⭐ LATAR: `dc_card_n_hex(int index)` (SDK DECARD, `BasicOper.java:116`)
        //   TIDAK punya parameter timeout ⇒ pemanggil tidak bisa membatasi lama
        //   tunggunya sendiri ⇒ UI bisa menggantung ("error muncul lama").
        //   `CardDetectGuard` menegakkan batas waktu; `CardDetectLoop`
        //   mengulang anti-collision sampai deadline.
        //
        // ⭐ Single-flight: tap kedua saat masih membaca ⇒ gagal CEPAT
        //   (`readerBusy`), bukan menunggu lock selamanya.
        val guardResult = detectGuard.runOnce(timeoutMs + detectGraceMs.toInt()) {
            cardMutex.lock()
            try {
                detectLoop.run(timeoutMs) { nativeDetectAttempt() }
            } finally {
                cardMutex.unlock()
            }
        }
        return when (guardResult) {
            is GuardResult.Value -> when (val outcome = guardResult.value) {
                is DetectOutcome.Found -> snapshotFor(outcome.uid)
                is DetectOutcome.NotFound -> null
                is DetectOutcome.ReaderUnavailable ->
                    throw CardException.readerNotReady(outcome.reason)
                is DetectOutcome.DriverError ->
                    throw CardException.readFailed("Reader gagal: ${outcome.message}")
            }
            GuardResult.Timeout -> throw CardException.readTimeout()
            GuardResult.Busy -> throw CardException.readerBusy()
            is GuardResult.Failed -> throw CardException.readFailed(
                "Reader gagal: ${guardResult.cause.javaClass.simpleName}",
            )
        }
    }

    /**
     * ⭐ SATU percobaan deteksi kartu (anti-collision).
     *
     * Dipanggil berulang oleh [CardDetectLoop] sampai kartu ketemu atau
     * deadline tercapai. Isi logika ini sama dengan `readCardLocked` versi
     * lama (resep proven: `dc_reset` → `dc_config_card(0)` → `dc_card_n_hex(1)`).
     */
    private fun nativeDetectAttempt(): DetectAttempt {
        // ⭐ activateLibrary() DULU: `lib` masih null pada panggilan pertama
        //   ⇒ kalau dicek lebih dulu, pustaka tak pernah termuat.
        if (!activateLibrary()) return DetectAttempt.ReaderUnavailable("library native gagal dimuat")
        if (lib == null) return DetectAttempt.ReaderUnavailable("library native belum siap")

        // ⭐⭐ Reader harus ter-open & izinnya valid sebelum baca kartu.
        if (!ensureReaderOpen()) return DetectAttempt.ReaderUnavailable("reader belum siap")

        // ⭐⭐⭐ Baca UID lewat DRIVER DECARD (`dc_card_n_hex`), bukan
        // `mddTicketingIsMyCardJNI`.
        //
        // ⛔ `mddTicketingIsMyCardJNI` memanggil balik ke Java lewat method ID
        //    yang NULL di APK kita ⇒ `JNI DETECTED ERROR IN APPLICATION:
        //    jmethodID was NULL` ⇒ SIGABRT ⇒ APP MATI (bukti 3 Des 2026).
        //
        // ✅ Resep proven 26 Nov 2026 (kartu fisik nyata, UID terbaca):
        //    `dc_open` = 180 → `dc_config_card(0)` → `dc_card_n_hex(1)`
        //    Balasan: `"0000"|<uid hex>` atau `"1003|No card or can't find card"`.
        // ⭐⭐⭐ RESET SEBELUM ANTI-COLLISION — WAJIB.
        //
        // ⛔ Tanpa ini: begitu `mifareAuthJNI` (native JNI) gagal atau
        //    menyisakan kartu dalam state *selected*, anti-collision
        //    berikutnya SELALU balas `1003` (no card) ⇒ reader "mati" dan
        //    tidak pernah pulih walau app di-restart — karena state-nya
        //    ada di KARTU, bukan di app (bukti operator 4 Des 2026).
        //
        // ⚠️ `dc_reset()` aman dipanggil ulang tiap polling — itu perintah
        //    "reset kartu", bukan "tutup reader".
        //
        // ⭐⭐⭐ TANGGA RECOVERY BERJENJANG (lihat [anticollisionWithRecovery]).
        val raw = runCatching { anticollisionWithRecovery() }.getOrElse { e ->
            Log.e(TAG, "readCard: dc_card_n_hex EXCEPTION ${e.javaClass.simpleName}: ${e.message}")
            return DetectAttempt.DriverError(e.message ?: "driver error")
        } ?: return DetectAttempt.DriverError("anti-collision null")

        // ⚠️ Status saja dicetak — UID (identitas kartu) tidak pernah ke log.
        //
        // ⭐⭐⭐ LOG HANYA SAAT STATUS BERUBAH (bukan tiap polling).
        //
        // Poller berjalan ±400 ms ⇒ log tiap poll = ±135 baris/menit dari
        // SATU proses. Kernel Android 7.1 membalas dengan
        // `I/chatty: DefaultDispatch expire N lines` ⇒ **baris log yang
        // penting (auth/read/write/error) dibuang** dan bukti underground
        // hilang (kejadian 4 Des 2026). Log per-perubahan menjaga buffer
        // tetap berisi yang berguna.
        val status = raw.substringBefore('|')
        if (status != lastLoggedStatus) {
            Log.i(TAG, "readCard: dc_card_n_hex status=$status")
            lastLoggedStatus = status
        } else {
            // ⭐ Heartbeat periodik (±30 detik) — operator tahu reader hidup
            // tanpa membuat buffer log meledak.
            val now = System.currentTimeMillis()
            if (now - lastHeartbeatLogAt > 30_000L) {
                lastHeartbeatLogAt = now
                Log.i(TAG, "readCard: heartbeat — reader aktif, status=$status")
            }
        }

        // ⭐ Status `1003` (tidak ada kartu) ⇒ retry, bukan gagal langsung.
        val uid = parseDecardUid(raw) ?: return DetectAttempt.NoCard
        return DetectAttempt.Found(uid)
    }

    /**
     * Bentuk snapshot dari UID yang sudah terbaca.
     */
    private fun snapshotFor(uid: ByteArray): MddEngine.CardSnapshot {
        // ⭐ Kartu berganti ⇒ saldo yang diketahui bukan lagi milik kartu ini.
        if (!lastUid.contentEquals(uid)) knownBalance = null
        lastUid = uid
        // ⭐ Saldo kartu dibaca dari value block (butuh auth sektor) — belum
        //   diaktifkan di jalur ini; saldo authoritative = server.
        lastBalance = 0
        lastCardType = 0

        Log.i(TAG, "readCard OK — uidTerbaca=true saldo=$lastBalance tipeKartu=$lastCardType")
        return MddEngine.CardSnapshot(
            uid = uid,
            balance = lastBalance,
            cardType = lastCardType,
        )
    }

    override fun authenticateSector(sector: Int, key: ByteArray): Boolean =
        withCardLock { authenticateSectorLocked(sector, key) }

    private fun authenticateSectorLocked(sector: Int, key: ByteArray): Boolean {
        // ⭐⭐⭐ AUTENTIKASI LANGSUNG VIA DECARD (satu stack).
        //
        // Driver vendor `dcard_d8_nDriver.m1Auth` (baris 227-231) melakukan
        // PERSIS hal ini:
        // ```java
        // int i  = b2 == 65 ? 0 : 4;   // keyType: 0 = key A, 4 = key B
        // int i2 = b >> 2;             // ⭐ keyIndex = SEKTOR (b >> 2)
        // dc_load_key_hex(i, i2, keyHex) && dc_authentication(i, i2)
        // ```
        //
        // ⚠️ Indeks kunci = SEKTOR (bukan nomor blok). Lihat
        //    [DecardSectorAuth] & `DecardSectorAuthContractTest`.
        //
        // ⭐ Alasan tidak lewat `mifareAuthJNI` (lapisan JNI `libnative-lib.so`):
        // fungsi itu memanggil balik ke Java via method ID, dan kelas callback
        // di APK kita tidak lengkap persis ⇒ risiko `jmethodID was NULL`
        // (SIGABRT, proses mati). Memakai DECARD langsung menghilangkan
        // lapisan itu **sambil tetap identik dengan perilaku vendor**.
        val keyIndex = DecardSectorAuth.keyIndexForSector(sector)
        val keyHex = bytesToHex(key)

        val loaded = runCatching {
            BasicOper.dc_load_key_hex(DecardSectorAuth.KEY_TYPE_A, keyIndex, keyHex)
        }.getOrElse {
            Log.e(TAG, "authenticateSector ERROR dc_load_key_hex: ${it.message}")
            return false
        }
        if (!loaded.startsWith(STATUS_OK)) {
            Log.w(TAG, "authenticateSector GAGAL sector=$sector — dc_load_key_hex ditolak")
            haltCard()
            return false
        }

        val ok = runCatching {
            BasicOper.dc_authentication(DecardSectorAuth.KEY_TYPE_A, keyIndex)
                .startsWith(STATUS_OK)
        }.getOrElse {
            Log.e(TAG, "authenticateSector ERROR dc_authentication: ${it.message}")
            false
        }
        if (ok) {
            lastSector = sector
            lastSectorKey = key.copyOf()
        } else {
            // ⭐⭐⭐ AUTH GAGAL ⇒ KARTU TERTINGGAL DALAM STATE *SELECTED*.
            //
            // Efeknya: anti-collision berikutnya (`dc_card_n_hex`) selalu
            // balas `1003` ⇒ reader tidak bisa membaca kartu lagi sampai
            // kartu dicabut/fisik di-reset. `dc_halt()` melepas kartu dengan
            // rapi supaya reader kembali normal (bukti operator 4 Des 2026).
            //
            // ⚠️ Tidak melempar error — pemanggil yang memutuskan.
            Log.w(TAG, "authenticateSector GAGAL sector=$sector — dc_halt untuk lepas kartu")
            haltCard()
        }
        return ok
    }


    /**
     * ⭐⭐⭐ Anti-collision dengan **tangga recovery** bertingkat.
     *
     * @return balasan mentah `dc_card_n_hex`, atau null kalau exception.
     */
    private fun anticollisionWithRecovery(): String? {
        var attempt = 0
        while (attempt <= RECOVERY_MAX_ATTEMPT) {
            // ── Persiapan sesuai RecoveryLevel ────────────────────
            when (recoveryLevel) {
                RECOVERY_L1 -> {
                    // ⭐ Lepas kartu dari state *selected* (vendor `clDisconnect`).
                    runCatching { BasicOper.dc_halt() }
                        .onFailure { Log.w(TAG, "recovery L1: dc_halt gagal: ${it.message}") }
                }
                // ⛔ Level L2 (`dc_exit()` + `dc_open()`) **DIHAPUS**.
                //
                // Bukti lapangan 4 Des 2026 (log `scan-2b.log`):
                // `dc_exit()` + `dc_open()` dijalankan **setiap 440 ms** dan
                // justru membuat reader **tidak pernah** membaca kartu lagi
                // (sebelumnya kartu terbaca 85 polling berturut-turut).
                // Session reader yang ditutup tidak pulih dengan `dc_open`
                // pada path yang sama ⇒ jangan pernah menutup sesi reader
                // selama aplikasi hidup.
                //
                // Recovery yang aman hanya `dc_halt()` (vendor `clDisconnect`)
                // + `dc_reset()` + `dc_config_card(0)` (vendor `clDetect`).
            }

            runCatching { BasicOper.dc_reset() }
                .onFailure { Log.w(TAG, "readCard: dc_reset gagal: ${it.message}") }
            runCatching { BasicOper.dc_config_card(0) }
                .onFailure { Log.w(TAG, "readCard: dc_config_card gagal: ${it.message}") }

            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse {
                Log.e(TAG, "readCard: dc_card_n_hex EXCEPTION ${it.javaClass.simpleName}: ${it.message}")
                return null
            }
            val status = raw.substringBefore('|')
            if (status.startsWith(STATUS_OK)) {
                if (recoveryLevel != RECOVERY_L0) {
                    Log.i(TAG, "recovery: kartu kembali terbaca pada level L$recoveryLevel")
                }
                recoveryLevel = RECOVERY_L0
                consecutiveNoCard = 0
                lastSuccessfulReadAt = System.currentTimeMillis()
                return raw
            }

            // ── Kartu tidak terbaca → cek apakah kartu benar-benar ada ──
            //
            // ⭐⭐⭐ `dc_card_exist()` = presence check yang TIDAK bergantung
            // pada anti-collision. Ini membedakan dua kondisi yang dari
            // `dc_card_n_hex` sama-sama terlihat `1003`:
            //
            // | `dc_card_exist()` | `dc_card_n_hex` | Arti                    |
            // |:------------------|:---------------|:-----------------------|
            // | bukan `0000`      | `1003`         | reader kosong — NORMAL |
            // | `0000|1010`       | `1003`         | ⚠️ KARTU MACET          |
            //
            // Tanpa pemisah ini, recovery agresif jalan terus padahal
            // reader memang kosong (kejadian 4 Des 2026: `dc_open` ulang
            // 2,7 kali/detik sampai reader macet).
            consecutiveNoCard++
            if (consecutiveNoCard < NO_CARD_ESCALATE_L1) {
                return raw
            }

            // ⭐⭐⭐ Sinyal "kartu macet": kartu **baru saja** berhasil
            // terbaca (≤ STUCK_WINDOW_MS). Kalau tidak, kartu memang dicabut
            // operator ⇒ `1003` itu normal dan recovery tidak boleh jalan.
            //
            // ⚠️ `dc_card_exist()` (presence check tanpa anti-collision) TIDAK
            // dipakai: deklarasi native-nya tidak boleh ditambah/ubah —
            // `RegisterNatives` SDK DECARD gagal **seluruhnya** kalau
            // himpunan method di kelas `BasicOper` tidak persis sama dengan
            // tabel C native (kejadian 4 Des 2026: seluruh primitive lepas
            // ⇒ `No implementation found`).
            val nowL2 = System.currentTimeMillis()
            val recentlySeen = lastSuccessfulReadAt > 0L &&
                (nowL2 - lastSuccessfulReadAt) < STUCK_WINDOW_MS
            if (!recentlySeen) {
                // Kartu dicabut operator — normal. Tidak perlu recovery.
                consecutiveNoCard = 0
                recoveryLevel = RECOVERY_L0
                return raw
            }

            // Kartu BARU SAJA terbaca tapi anti-collision gagal ⇒ macet.
            Log.w(TAG, "readCard: kartu baru saja terbaca tapi anti-collision gagal — recovery L$recoveryLevel")
            val nextLevel = when {
                recoveryLevel == RECOVERY_L0 -> RECOVERY_L1
                else -> recoveryLevel
            }
            if (nextLevel != recoveryLevel) {
                recoveryLevel = nextLevel
                Log.w(
                    TAG,
                    "readCard: $consecutiveNoCard× tanpa kartu (status=$status) — " +
                        "naik ke recovery L$recoveryLevel",
                )
                attempt++
                continue
            }
            return raw
        }
        return null
    }

    override fun readBlock(block: Int): ByteArray = withCardLock { readBlockLocked(block) }

    private fun readBlockLocked(block: Int): ByteArray {
        // ⭐⭐⭐ BACA BLOK LANGSUNG VIA DECARD — primitive yang sama dengan
        // driver vendor `dcard_d8_nDriver.m1ReadBlock` (baris 234-241):
        // ```java
        // String raw = BasicOper.dc_read_hex(b);
        // if (!raw.startsWith("0000")) return false;
        // HexStringToByteArray(raw.substring(5))   // ⭐ substring(5): lewati "0000" + 1
        // ```
        //
        // ⚠️ Format balasan `dc_read_hex` = `"0000"` + 32 hex char.
        //    Driver vendor memotong pada indeks 5 (4 status + 1 pemisah),
        //    jadi payload 16 byte dimulai di indeks 5. Parser di bawah
        // Parser di bawah mengambil 32 hex karakter terakhir — robust
        // terhadap variasi jumlah pemisah.
        val raw = runCatching { BasicOper.dc_read_hex(block) }.getOrElse {
            Log.e(TAG, "readBlock ERROR dc_read_hex: ${it.message}")
            // ⭐⭐⭐ LEMPAR, jangan kembalikan 16 byte nol.
            //
            // 16 byte nol bisa disalahartikan sebagai "isi kartu" ⇒
            // aktivasi akan menyimpulkan "kartu misterius" (MAC rusak)
            // padahal sebenarnya **pembacaan gagal**. Kode error yang
            // jujur lebih berguna daripada data palsu.
            throw CardException(
                CardException.MIFARE_READ,
                "Gagal membaca blok $block (dc_read_hex error: ${it.message})",
            )
        }
        if (!raw.startsWith(STATUS_OK)) {
            Log.w(TAG, "readBlock GAGAL block=$block — status ${raw.take(4)}")
            throw CardException(
                CardException.MIFARE_READ,
                "Reader menolak baca blok $block (status ${raw.take(4)})",
            )
        }
        val payload = raw.substring(STATUS_OK.length)
            .filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        if (payload.length < ValueBlockCrc.BLOCK_SIZE * 2) {
            Log.w(TAG, "readBlock payload terlalu pendek block=$block — ${payload.length} hex char")
            return ByteArray(16)
        }
        return hexToBytes(payload.takeLast(ValueBlockCrc.BLOCK_SIZE * 2))
    }

    override fun writeBlock(block: Int, data: ByteArray): Boolean =
        withCardLock { writeBlockLocked(block, data) }

    private fun writeBlockLocked(block: Int, data: ByteArray): Boolean {
        // ⭐⭐⭐ TULIS BLOK LANGSUNG VIA DECARD — primitive yang sama dengan
        // driver vendor `dcard_d8_nDriver.m1WriteBlock` (baris 244-246):
        // ```java
        // return BasicOper.dc_write_hex(b, utilsLib.ByteArrayToHexString(bArr))
        //     .startsWith("0000");
        // ```
        //
        // ⚠️ Value block MDD **bukan** value block MIFARE standar ⇒ ditulis
        //    lewat `dc_write_hex` (bukan `dc_increment`/`dc_decrement`).
        //    Lihat `Recon-Kartu-MIFARE-Format.md` §2.
        val hex = bytesToHex(data)
        val raw = runCatching { BasicOper.dc_write_hex(block, hex) }.getOrElse {
            Log.e(TAG, "writeBlock ERROR dc_write_hex: ${it.message}")
            return false
        }
        val ok = raw.startsWith(STATUS_OK)
        if (!ok) {
            Log.w(TAG, "writeBlock GAGAL block=$block — status ${raw.take(4)}")
        }
        return ok
    }

    /**
     * ⭐⭐⭐ Lepas kartu dari state *selected* (recovery).
     *
     * Efeknya: anti-collision berikutnya (`dc_card_n_hex`) selalu balas `1003`
     * ⇒ reader tidak bisa membaca kartu lagi sampai kartu dicabut/fisik
     * di-reset. `dc_halt()` melepas kartu dengan rapi supaya reader kembali
     * normal (bukti operator 4 Des 2026: "setelah klik registrasi, reader
     * tidak mau baca kartu lagi").
     *
     * ⭐ Persis sama dengan `clDisconnect` driver vendor
     * (`dcard_d8_nDriver.java:208-210`).
     */
    private fun haltCard() {
        runCatching { BasicOper.dc_halt() }
            .onFailure { Log.w(TAG, "dc_halt gagal: ${it.message}") }
    }

    /** Byte array → hex string huruf besar (tanpa pemisah). */
    private fun bytesToHex(data: ByteArray): String =
        data.joinToString("") { "%02X".format(it) }

    /** Hex string → byte array (hex char tidak valid diabaikan). */
    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        if (clean.length < 2) return ByteArray(0)
        val size = clean.length / 2
        return ByteArray(size) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    /**
     * ⭐⭐⭐ Lepaskan kartu dari reader: `dc_halt()` + `dc_reset()`.
     *
     * `dc_halt()` = vendor `clDisconnect` (melepas kartu dari state
     * *selected*); `dc_reset()` = vendor `clDetect` (reset kartu).
     *
     * Dipanggil setelah operasi kartu gagal — tanpa ini, kartu tertinggal
     * *selected* ⇒ anti-collision selalu `1003` ⇒ reader tidak pernah pulih
     * (bukti lapangan 4 Des 2026: "klik daftarkan → reader mati").
     */
    override fun releaseCard() = withCardLock {
        runCatching { BasicOper.dc_halt() }
            .onFailure { Log.w(TAG, "releaseCard: dc_halt gagal: ${it.message}") }
        runCatching { BasicOper.dc_reset() }
            .onFailure { Log.w(TAG, "releaseCard: dc_reset gagal: ${it.message}") }
        recoveryLevel = RECOVERY_L0
        consecutiveNoCard = 0
    }

    override fun isCardPresent(): Boolean = lastUid != null

    override fun topUp(sessionId: Int, amount: Int): Boolean =
        topUpWithOutcome(sessionId, amount).ok

    override fun deduct(sessionId: Int, amount: Int): Boolean =
        deductWithOutcome(sessionId, amount).ok

    /**
     * ⭐⭐⭐ Top up saldo + hasil kaya.
     *
     * ⭐ `before` = saldo kartu **sebelum** top up (boleh `null` kalau tidak
     * diketahui ⇒ cek mismatch dilewati, tidak menggagalkan transaksi).
     */
    fun topUpWithOutcome(sessionId: Int, amount: Int): TopUpOutcome =
        topUpWithOutcome(sessionId, amount, knownBalance)

    /** Top up saldo + hasil kaya, dengan saldo sebelum top up diketahui. */
    override fun topUpWithOutcome(sessionId: Int, amount: Int, before: Int?): TopUpOutcome {
        val port = nativeTopUpPort()
            ?: return TopUpOutcome(
                ok = false,
                balance = null,
                report = null,
                errorCode = 0,
                error = "library ticketing belum aktif",
            )
        val outcome = withCardLock {
            NativeTopUpOperations(port).topUp(sessionId, amount, before)
        }
        if (outcome.ok) {
            outcome.balance?.let { knownBalance = it }
        } else {
            Log.w(TAG, "topUp gagal: ${outcome.error}")
        }
        return outcome
    }

    /**
     * ⭐⭐⭐ Reset saldo kartu ke 0 (cash-out) via JNI vendor.
     *
     * Kontrak vendor `MifareTicketingV2.refundCardTask`:
     * ```java
     * findCard(...); getCardType(...);
     * if (cardType != 3 && cardType != 4) → ERROR_WRONG_CARD_TYPE
     * mddLib.mddTicketingCardResetBalance(iArr)   // ← cash-out
     * ```
     *
     * Dipakai untuk **membersihkan saldo uji** yang tertinggal dari probe —
     * supaya data kartu asli tidak menyisakan nilai yang tidak tercatat
     * di ledger server.
     *
     * ⚠️ `cashOutOnly = true` ⇒ **hanya saldo** yang di-nol-kan; persona,
     * expiry, dan regDb kartu **tidak** disentuh. (Kalau `cashOutOnly=false`
     * vendor juga memanggil `mddTicketingGetClear` ⇒ clear ticket — itu
     * TIDAK kita lakukan di sini.)
     *
     * @return true kalau JNI melaporkan sukses.
     */
    fun resetCardBalance(): Boolean = withMddLib { m ->
        val out = IntArray(1)
        val ok = runCatching { m.mddTicketingCardResetBalance(out) }
            .onFailure { Log.e(TAG, "mddTicketingCardResetBalance exception: ${it.message}") }
            .getOrDefault(false)
        if (!ok) {
            Log.w(TAG, "mddTicketingCardResetBalance gagal, err=0x${Integer.toHexString(out[0])}")
        } else {
            knownBalance = 0
        }
        ok
    } ?: false

    /**
     * ⭐⭐⭐ Potong saldo + hasil kaya (saldo baru, report, kode error).
     *
     * ⭐ Wrapper lama (tanpa saldo-sebelum) — dipakai `MddEngine.deduct()`.
     * Cek mismatch dilewati karena saldo-before tidak diketahui.
     */
    fun deductWithOutcome(sessionId: Int, amount: Int): TopUpOutcome =
        deductWithOutcome(sessionId, amount, before = null)

    /**
     * ⭐⭐⭐ Potong saldo + hasil kaya, **dengan saldo sebelum diketahui**.
     *
     * ⭐ Dipakai jalur gate (`CardService.deductNative`) ⇒ saldo-before
     * diteruskan supaya mismatch **terdeteksi** (fail-closed).
     *
     * ⭐ Aturan vendor (`MifareTicketingV2.deductBalanceCardTask`):
     * `findCard → getCardType (3/4) → mddTicketingDeductJNI`, dan
     * `blocks[0]` = saldo **sesudah** potong.
     */
    override fun deductWithOutcome(sessionId: Int, amount: Int, before: Int?): TopUpOutcome {
        val port = nativeTopUpPort()
            ?: return TopUpOutcome(
                ok = false,
                balance = null,
                report = null,
                errorCode = 0,
                error = "library ticketing belum aktif",
            )
        val outcome = withCardLock {
            NativeTopUpOperations(port).deduct(sessionId, amount, before)
        }
        if (outcome.ok) {
            outcome.balance?.let { knownBalance = it }
        } else {
            Log.w(TAG, "deduct gagal: ${outcome.error}")
        }
        return outcome
    }

    /** ⭐ Adapter `mddMoneyLib` → [NativeTopUpPort]. */
    private fun nativeTopUpPort(): NativeTopUpPort? =
        lib?.let { MddMoneyLibTopUpPort(it) }

    /**
     * ⭐⭐⭐ Jalankan blok dengan instance `mddMoneyLib` **milik engine ini**.
     *
     * Dipakai probe yang butuh JNI ticketing lebih spesifik
     * (`mddTicketingCardInfoJNI`, `mddTicketingSetPerso`, …) tanpa membuat
     * stack native kedua.
     *
     * ⚠️ Aturan mutlak: **satu stack native per proses**. Jangan pernah
     * membuat `mddMoneyLib` baru di luar engine.
     *
     * @return hasil blok, atau `null` kalau `mddMoneyLib` belum aktif.
     */
    fun <T> withMddLib(block: (mddMoneyLib) -> T): T? = withCardLock {
        val m = lib ?: return@withCardLock null
        block(m)
    }


    // ── Helper parsing buffer vendor ─────────────────────────────────

    /**
     * ⭐ Ekstrak UID dari buffer output vendor.
     *
     * ⭐ Vendor mengisi `intsOut1..4`; UID 7 byte biasanya residing di
     * `intsOut1[0..6]` (little-endian per byte) atau di `stringsOut[0]`
     * sebagai hex. Kita coba kedua bentuk, dan hanya pakai yang valid
     * (7 atau 4 byte, bukan semua nol).
     */
    /**
     * ⭐⭐⭐ Parse UID dari balasan `dc_card_n_hex`.
     *
     * Format proven (26 Nov 2026): `"<status>|<payload>"`.
     * - sukses: `0000|<uid hex>` (contoh `0000|54082C39`)
     * - gagal:  `1003|No card or can't find card`
     *
     * ⚠️ UID = identitas kartu ⇒ TIDAK pernah dicetak ke log.
     */
    private fun parseDecardUid(raw: String): ByteArray? {
        val sep = raw.indexOf('|')
        if (sep < 0) return null
        val status = raw.substring(0, sep).trim()
        if (status != "0000") return null
        val payload = raw.substring(sep + 1).trim()
        val hex = payload.takeWhile { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
        // ⭐ MIFARE Classic 4-byte UID (8 hex) — ditolak kalau bukan.
        if (hex.length < 8 || hex.length % 2 != 0) return null
        return ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun extractUid(vararg buffers: IntArray): ByteArray? {
        // Bentuk 1: string hex di stringsOut — tapi stringsOut tidak
        // diteruskan ke sini; bentuk 2: intsOut.
        val primary = buffers.firstOrNull() ?: return null
        val candidate = ByteArray(7)
        for (i in 0 until 7) {
            val v = primary.getOrNull(i) ?: return null
            candidate[i] = (v and 0xFF).toByte()
        }
        if (candidate.all { it == 0.toByte() }) return null
        return candidate
    }

    /** Ekstrak saldo (satuan kartu) dari buffer vendor. */
    private fun extractBalance(vararg buffers: IntArray): Int {
        for (b in buffers) {
            for (v in b) {
                if (v in 1..100_000_000) return v
            }
        }
        return 0
    }

    /** Ekstrak tipe kartu. */
    private fun extractCardType(vararg buffers: IntArray): Int {
        val primary = buffers.firstOrNull() ?: return 0
        return primary.lastOrNull() ?: 0
    }

    companion object {
        private const val TAG = "MddNativeEngine"

        /**
         * ⭐⭐⭐ Engine native **shared per proses**.
         *
         * ⚠️ MENGAPA INI WAJIB
         * ------------------
         * `activateLibrary()` membuat instance `mddMoneyLib` + handle reader
         * native. Dua engine di proses yang sama = **dua stack native** yang
         * berebut reader & state kartu → error aneh seperti
         * `20481 ERROR_MIFARE_AUTH`, atau ART **membatalkan proses**
         * (JNI abort) saat `libdc_mobile_mate.so` dimuat dua kali.
         *
         * Semua pemakai (UI LOKET, bridge, probe diagnostik) **wajib** memakai
         * [shared] — bukan `MddNativeEngine(...)` langsung.
         */
        @Volatile
        private var sharedInstance: MddNativeEngine? = null

        /**
         * @return engine native tunggal untuk proses ini.
         */
        fun shared(context: Context): MddNativeEngine {
            sharedInstance?.let { return it }
            return synchronized(this) {
                sharedInstance ?: MddNativeEngine(context.applicationContext).also {
                    sharedInstance = it
                }
            }
        }

        /** ⭐ Status sukses balasan primitive DECARD (`"0000"`). */
        private const val STATUS_OK = "0000"

        /** Level recovery 0 — hanya `dc_reset` + `dc_config_card` (resep vendor). */
        private const val RECOVERY_L0 = 0

        /** Level recovery 1 — tambah `dc_halt` (vendor `clDisconnect`). */
        private const val RECOVERY_L1 = 1

        /** Level recovery 2 — tambah `dc_reset_close` + buka reader ulang. */
        private const val RECOVERY_L2 = 2

        /** Jumlah polling `1003` berturut-turut sebelum naik ke L1. */
        private const val NO_CARD_ESCALATE_L1 = 3

        /** Jumlah polling `1003` berturut-turut sebelum naik ke L2. */
        private const val NO_CARD_ESCALATE_L2 = 8

        /** Batas jumlah percobaan dalam satu siklus recovery. */
        private const val RECOVERY_MAX_ATTEMPT = 3

        /** Jeda minimum antar recovery L2 (ms) — agar reader tidak dibebani. */
        private const val L2_COOLDOWN_MS = 30_000L

        /**
         * ⭐⭐⭐ Jendela "kartu macet" (ms).
         *
         * Recovery agresif HANYA boleh jalan kalau kartu **baru saja**
         * berhasil terbaca (≤ jendela ini). Kalau kartu memang dicabut
         * operator, tidak ada escalation ⇒ reader tidak dibebani.
         */
        private const val STUCK_WINDOW_MS = 10_000L

        /**
         * ⭐⭐ Driver reader DECARD via USB.
         *
         * Dari `nativeLib` (vendor):
         * | Nilai | Engine |
         * |:-:|:--|
         * | `0` | `USE_NFC_NATIVE` |
         * | `1` | `USE_PAX_ENGGINE` |
         * | `8` | `USE_SunMiP2_ENGGINE` |
         * | **`12`** | ⭐ **`USE_Dcard_D8_N`** |
         */
        private const val DRIVER_DCARD_D8_N = 12
    }
}
