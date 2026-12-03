package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.util.Log
import com.decard.NDKMethod.BasicOper
import com.medicom.dudikov.mybanklibrary.mddMoneyLib
import com.medicom.dudikov.mybanklibrary.nativeLib
import id.mdd.ticketing.shared.gate.RuntimeKeyPolicy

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
) : MddEngine {

    private var lib: mddMoneyLib? = null
    private var native: nativeLib? = null

    /** ⭐ VID reader DECARD (hex, tanpa "0x") — `dumpsys usb`: 0x257B. */
    private val READER_VID_HEX = "257b"

    /** ⭐ PID reader DECARD (hex, tanpa "0x") — `dumpsys usb`: 0xA001. */
    private val READER_PID_HEX = "a001"

    /** ⭐ Reader sudah ter-open (hasil `dc_open` terakhir). */
    @Volatile
    private var readerOpen: Boolean = false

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

    /** Tipe kartu terakhir. */
    private var lastCardType: Int = 0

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
            if (!activateLibrary()) return false
            native
        } ?: return false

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
        val n = native ?: run {
            if (!activateLibrary()) return false
            native
        } ?: return false

        return runCatching {
            val readBack = runCatching { n.getKeyJNI() }.getOrNull()
            val matched = readBack != null && readBack.contentEquals(runtimeKey)
            if (matched) {
                Log.i(TAG, "verifyRuntimeKeyParity OK — panjang=${runtimeKey.size} parity=MATCH")
            } else {
                Log.e(
                    TAG,
                    "verifyRuntimeKeyParity GAGAL — kunci native tidak cocok dengan " +
                        "material server (panjang terbaca=${readBack?.size ?: -1})",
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
        val device = UsbReaderProvider.findReader(context) ?: run {
            Log.w(TAG, "ensureReaderOpen: reader TIDAK ter-enumerate")
            return false
        }

        // ⭐ Re-enumerate ⇒ path/handle lama tak berlaku lagi.
        if (device.deviceName != readerOpenDeviceName) {
            if (readerOpen) Log.i(TAG, "reader re-enumerate: $readerOpenDeviceName → ${device.deviceName}")
            readerOpen = false
            readerOpenDeviceName = device.deviceName
        }
        if (readerOpen) return true

        if (!UsbReaderProvider.isReaderReady(context)) {
            // ⭐ Izin basi (re-enumerate) ⇒ minta ulang; flag one-shot di
            // provider karena itu di-*force*.
            UsbReaderProvider.requestPermission(context, force = true)
            return false
        }

        val result = runCatching {
            BasicOper.dc_open("AUSB", context, "$READER_VID_HEX:$READER_PID_HEX:bulk:bulk", 0)
        }.getOrElse {
            Log.e(TAG, "ensureReaderOpen: dc_open EXCEPTION ${it.javaClass.simpleName}: ${it.message}")
            -1
        }
        Log.i(TAG, "ensureReaderOpen: dc_open = $result")
        if (result > 0) {
            readerOpen = true
            // ⭐ Setipe kartu (0 = MIFARE Classic) — proven 26 Nov 2026.
            runCatching { BasicOper.dc_config_card(0) }
                .onSuccess { Log.i(TAG, "dc_config_card(0) = $it") }
                .onFailure { Log.w(TAG, "dc_config_card gagal: ${it.message}") }
        }
        return readerOpen
    }

    override fun readCard(timeoutMs: Int): MddEngine.CardSnapshot? {
        // ⭐ activateLibrary() DULU: `lib` masih null pada panggilan pertama
        //   ⇒ kalau dicek lebih dulu, pustaka tak pernah termuat.
        if (!activateLibrary()) return null
        if (lib == null) return null
        // ⭐⭐ Reader harus ter-open & izinnya valid sebelum baca kartu.
        if (!ensureReaderOpen()) return null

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
        val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse {
            Log.e(TAG, "readCard: dc_card_n_hex EXCEPTION ${it.javaClass.simpleName}: ${it.message}")
            return null
        }
        // ⚠️ Status saja dicetak — UID (identitas kartu) tidak pernah ke log.
        Log.i(TAG, "readCard: dc_card_n_hex status=${raw.substringBefore('|')}")

        val uid = parseDecardUid(raw) ?: return null
        lastUid = uid
        // ⭐ Saldo kartu dibaca dari value block (butuh auth sektor) — belum
        //   diaktifkan di jalur ini; saldo authoritative = server.
        lastBalance = 0
        lastCardType = 0

        Log.i(
            TAG,
            "readCard OK — uidTerbaca=${uid != null} " +
                "saldo=$lastBalance tipeKartu=$lastCardType",
        )
        return MddEngine.CardSnapshot(
            uid = uid ?: ByteArray(0),
            balance = lastBalance,
            cardType = lastCardType,
        )
    }

    override fun authenticateSector(sector: Int, key: ByteArray): Boolean {
        val n = native ?: return false
        val block = (sector * 4).toByte()
        val out = IntArray(16)
        val ok = runCatching {
            n.mifareAuthJNI(
                block,
                KEY_TYPE_A,
                key,
                block,
                ByteArray(16),
                0,
                out,
            )
        }.getOrElse {
            Log.e(TAG, "authenticateSector ERROR: ${it.message}")
            false
        }
        if (ok) {
            lastSector = sector
            lastSectorKey = key.copyOf()
        }
        return ok
    }

    override fun readBlock(block: Int): ByteArray {
        val n = native ?: return ByteArray(16)
        val out = ByteArray(16)
        val status = IntArray(4)
        val ok = runCatching {
            n.mifareReadBlockJNI(block.toByte(), out, status)
        }.getOrElse {
            Log.e(TAG, "readBlock ERROR: ${it.message}")
            false
        }
        if (!ok) return ByteArray(16)
        return out
    }

    override fun writeBlock(block: Int, data: ByteArray): Boolean {
        val n = native ?: return false
        val status = IntArray(4)
        return runCatching {
            n.mifareWriteBlockJNI(block.toByte(), data, status)
        }.getOrElse {
            Log.e(TAG, "writeBlock ERROR: ${it.message}")
            false
        }
    }

    override fun isCardPresent(): Boolean = lastUid != null

    override fun topUp(sessionId: Int, amount: Int): Boolean {
        val l = lib ?: return false
        val blocks = IntArray(16)
        val strings = arrayOfNulls<String>(8)
        val status = IntArray(8)
        // ⚠️ Generate CRC dulu — MAC value block wajib ada sebelum tulis.
        runCatching { l.mddTicketingGenerateCrc(blocks) }
        return runCatching {
            l.mddTicketingBalanceTopupJNI(sessionId, amount, blocks, strings, status)
        }.getOrElse {
            Log.e(TAG, "topUp ERROR: ${it.message}")
            false
        }
    }

    override fun deduct(sessionId: Int, amount: Int): Boolean {
        val l = lib ?: return false
        val blocks = IntArray(16)
        val strings = arrayOfNulls<String>(8)
        val status = IntArray(8)
        runCatching { l.mddTicketingGenerateCrc(blocks) }
        return runCatching {
            l.mddTicketingDeductJNI(sessionId, amount, blocks, strings, status)
        }.getOrElse {
            Log.e(TAG, "deduct ERROR: ${it.message}")
            false
        }
    }

    override fun activateCard(): Boolean {
        val l = lib ?: return false
        val strings = arrayOfNulls<String>(8)
        val ints = IntArray(8)
        return runCatching {
            l.mddTicketingActivate(strings, ints)
        }.getOrElse {
            Log.e(TAG, "activateCard ERROR: ${it.message}")
            false
        }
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

        /** Key type A (ASCII 'A'). */
        private const val KEY_TYPE_A: Byte = 65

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
