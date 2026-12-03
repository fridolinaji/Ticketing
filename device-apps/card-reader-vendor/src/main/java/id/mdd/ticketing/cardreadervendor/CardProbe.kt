package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ Probe diagnostik reader DECARD (F8.2b E2E).
 *
 * Dijalankan dari app `loket` saat start (dev flag) untuk membuktikan:
 *  1. `.so` vendor benar-benar termuat.
 *  2. Reader USB bisa dibuka **tanpa** vendor app (tanpa login).
 *  3. Serial number reader terbaca.
 *  4. UID kartu yang di-tap terbaca.
 *
 * Semua hasil ditulis ke logcat dengan tag [CardProbe] supaya bisa dibaca
 * lewat ADB tanpa UI.
 *
 * ⚠️ **Diagnostik saja** — modul ini tidak mengubah alur produksi.
 */
object CardProbe {

    private const val TAG = "CardProbe"

    /**
     * ⭐ Broadcast receiver untuk memicu probe on-demand dari ADB.
     *
     * Contoh:
     * ```
     * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.PROBE
     * ```
     */
    class ProbeReceiver : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
            val waitForever = intent.getBooleanExtra("wait", true)
            Thread {
                run(context, timeoutMs = 120_000, waitForever = waitForever)
            }.start()
        }
    }

    /** VID reader DECARD (hex, tanpa "0x"). */
    private const val VID_HEX = "257b"

    /** PID reader DECARD (hex, tanpa "0x"). */
    private const val PID_HEX = "a001"

    /** Jumlah percobaan buka reader. */
    private const val OPEN_RETRY = 5

    /** Jeda antar percobaan (ms). */
    private const val OPEN_RETRY_DELAY_MS = 1500L

    /** Jeda antar polling kartu (ms). */
    private const val POLL_MS = 250L

    /**
     * ⭐⭐ F8.2d — Guard anti-probe-ganda.
     *
     * Bukti (D2 Mini, 30 Nov 2026): label "percobaan" tidak urut
     * (`percobaan 1`, `percobaan 3`, `percobaan 2`, `percobaan 4`) ⇒ **dua
     * probe jalan bersamaan**. Penyebabnya: `ProbeReceiver` memakai
     * `wait=true` default ⇒ probe berjalan 120 detik, sementara watchdog V6
     * mengirim broadcast PROBE lagi tiap 35 detik ⇒ probe tumpang tindih dan
     * saling()`dc_open()` pada reader yang sama.
     */
    private val probeRunning = AtomicBoolean(false)

    /** ⭐ Engine `USE_Dcard_D8_N` — reader DECARD via USB (libnative-lib.so). */
    private const val ENGINE_DCARD_D8_N = 12

    /**
     * ⭐ Probe jalur `nativeLib` (`libnative-lib.so`).
     *
     * Engine `USE_Dcard_D8_N` = 12 → reader DECARD via USB.
     */
    private fun probeNativeLib(context: Context) {
        try {
            Log.i(TAG, "=== PROBE2 START (nativeLib, engine=12 USE_Dcard_D8_N) ===")

            // ⭐ WAJIB lewat VendorLibraryBootstrap: `libdc_mobile_mate.so`
            // harus ter-load lebih dulu, kalau tidak inisialisasi driver
            // DECARD memanggil `BasicOper.dc_setLanguageEnv` yang simbolnya
            // belum ada → ART membatalkan proses (crash), bukan exception.
            val lib = VendorLibraryBootstrap.openNative(context, ENGINE_DCARD_D8_N)
            if (lib == null) {
                Log.e(TAG, "nativeLib TIDAK terinisialisasi — pustaka DECARD gagal dimuat")
                return
            }
            Log.i(TAG, "nativeLib() constructed OK")

            // ⭐ Master key 48 byte (Mk/Mc/Wk) — sumber key ceremony.
            //
            // ⚠️⚠️ NILAI TIDAK PERNAH DICETAK (aturan no-secrets-in-logs).
            //   Hanya panjang & sidik jari non-reversible yang dicatat.
            val mKey = lib.getMKey()
            Log.i(TAG, "getMKey() length = ${mKey?.size ?: -1}")
            if (mKey != null && mKey.isNotEmpty()) {
                Log.i(TAG, "masterKey tersedia — fingerprint = ${fingerprintBytes(mKey)}")
                // Turunkan Dk persis seperti ApiUtils.initDeriveKey() vendor:
                //   Dk = AES/CBC/PKCS5(IV=0, Wk, hex(AES/CBC/PKCS5(IV=0, Mc, Mk)))
                Log.i(TAG, "derivedKey tersedia — fingerprint = ${fingerprintText(deriveKeyHex(mKey))}")
            }

            // ⭐⭐⭐ PROBE PARITY KUNCI 3DES (A3, 2 Des 2026).
            //
            // `getKeyJNI()` (`libnative-lib.so` @ `0x3d8bc`) **tidak punya
            // cabang** — ia selalu memuat 24 byte dari `.rodata` @ `0x7d036`.
            // Dan 24 byte itu sha256-identik dengan `material->key()` yang
            // dipegang server (canonical material).
            //
            // ⇒ Sidik jari yang dicetak di sini HARUS sama dengan sidik jari
            //   `material->key()` di server. Kalau sama ⇒ device & server
            //   memegang kunci 3DES yang sama **tanpa perlu key ceremony
            //   di-install** (parity sudah bawaan dari `.rodata`).
            //
            // ⚠️ Nilai kunci tidak pernah dicetak — hanya panjang & sidik jari.
            val keyJni = runCatching { lib.getKeyJNI() }.getOrNull()
            Log.i(TAG, "getKeyJNI() length = ${keyJni?.size ?: -1}")
            if (keyJni != null && keyJni.isNotEmpty()) {
                Log.i(
                    TAG,
                    "PARITY-3DES: fingerprint = ${fingerprintBytes(keyJni)} " +
                        "(bandingkan dengan fingerprint material->key() di server)",
                )
            }

            // ⭐⭐⭐ JANGAN pernah memanggil `findCardJNI` dari sini.
            //
            // ⚠️⚠️ **BUKTI CRASH (D2 Mini, 1 Des 2026):**
            // ```
            //   at com.medicom.dudikov.mybanklibrary.nativeLib.findCardJNI(Native method)
            //   at id.mdd.ticketing.cardreadervendor.CardProbe.probeNativeLib(CardProbe.kt:102)
            //   at id.mdd.ticketing.loket.MainActivity.onCreate$lambda$0(MainActivity.kt:65)
            //   → art/runtime/java_vm_ext.cc:470] JNI DETECTED ERROR IN APPLICATION:
            //     jmethodID was NULL
            //   → Fatal signal 6 (SIGABRT)
            // ```
            // `findCardJNI` → `isContactlessAvailable` → `CallObjectMethodV`
            // mencari method yang tidak ada di `halDriver` versi kita
            // (`getSelectedDriver`/`loadSelectedDriver`/`getMk`/`getMc`/`getWk`)
            // ⇒ `GetMethodID` NULL ⇒ **SELURUH PROSES APP MATI** (SIGABRT).
            //
            // Jalur yang AMAN untuk cari kartu = engine ticketing vendor
            // `mddTicketingIsMyCardJNI` (lihat `MddNativeEngine`), yang tidak
            // butuh `halDriver` dan sudah terbukti tidak crash di device.
            val snapshot = MddNativeEngine(context).readCard(timeoutMs = 5000)
            Log.i(
                TAG,
                "mddTicketingIsMyCardJNI (engine MDD) — kartuTerbaca=${snapshot != null} " +
                    "tipe=${snapshot?.cardType ?: -1}",
            )
            if (snapshot != null) {
                Log.i(TAG, "UID_MDD = ${bytesToHex(snapshot.uid)}")
            }

            lib.tryCloseLibJNI()
            Log.i(TAG, "=== PROBE2 END ===")
        } catch (t: Throwable) {
            Log.e(TAG, "PROBE2 ERROR: ${t.javaClass.simpleName}: ${t.message}", t)
        }
    }

    private fun bytesToHex(data: ByteArray): String =
        data.joinToString("") { "%02X".format(it) }

    /**
     * ⭐ Sidik jari non-reversible untuk material kunci (versi byte).
     *
     * ⚠️ **Aturan no-secrets-in-logs:** nilai kunci tidak boleh muncul di
     * log, dokumen, atau ringkasan. Yang aman dicatat hanya **panjang**,
     * **lokasi**, dan **sidik jari yang tidak bisa dibalik**.
     *
     * SHA-256 → 6 hex char (24 bit) — cukup untuk membedakan kunci
     * berbeda tanpa membocorkan isinya.
     */
    private fun fingerprintBytes(data: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(data)
        return digest.take(3).joinToString("") { "%02x".format(it) }
    }

    /** Versi string (untuk hasil hex). */
    private fun fingerprintText(text: String): String =
        fingerprintBytes(text.toByteArray(Charsets.UTF_8))

    /**
     * ⭐ Turunkan `Dk` persis seperti `ApiUtils.initDeriveKey()` vendor.
     *
     * ```
     * Mk, Mc, Wk = mKey[0..15], [16..31], [32..47]   (16 byte each)
     * key1str    = hex(AES/CBC/PKCS5(IV=0, Mc, Mk))     → 32 hex char
     * key2B16    = AES/CBC/PKCS5(IV=0, Wk, key1str.asBytes())[0..15]
     * Dk         = key2B16
     * ```
     *
     * ⚠️ Perhatikan keanehan vendor: **hex string** `key1str` di-encode
     *   sebagai UTF-8 byte lalu di-encrypt — bukan byte mentah.
     */
    private fun deriveKeyHex(mKey: ByteArray): String {
        return try {
            val mk = mKey.copyOfRange(0, 16)
            val mc = mKey.copyOfRange(16, 32)
            val wk = mKey.copyOfRange(32, 48)

            val key1Str = bytesToHex(encryptAesCbc(mk, mc))
            val key1Bytes = key1Str.toByteArray(Charsets.UTF_8)
            val key2 = encryptAesCbc(key1Bytes, wk)
            bytesToHex(key2.copyOf(16))
        } catch (t: Throwable) {
            "ERR:${t.message}"
        }
    }

    /** AES/CBC/PKCS5Padding dengan IV = 16 byte nol. */
    private fun encryptAesCbc(data: ByteArray, key: ByteArray): ByteArray {
        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            javax.crypto.Cipher.ENCRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(key, "AES"),
            javax.crypto.spec.IvParameterSpec(ByteArray(16)),
        )
        return cipher.doFinal(data)
    }

    /**
     * Jalankan probe lengkap.
     *
     * @param context context aplikasi.
     * @param timeoutMs batas waktu mencari kartu.
     */
    fun run(context: Context, timeoutMs: Int = 8000, waitForever: Boolean = false) {
        // ⭐⭐ F8.2d — Cegah probe tumpang tindih (saling dc_open reader yang sama).
        if (!probeRunning.compareAndSet(false, true)) {
            Log.w(TAG, "PROBE sudah berjalan — request ini diabaikan")
            return
        }
        try {
            Log.i(TAG, "=== PROBE START ===")

            val loaded = BasicOper.loadLibrary()
            Log.i(TAG, "loadLibrary(dc_mobile_mate) = $loaded")
            if (!loaded) {
                Log.e(TAG, "PROBE GAGAL: library native tidak termuat")
                return
            }

            BasicOper.dc_setLanguageEnv(1)
            Log.i(TAG, "dc_setLanguageEnv(1) OK")

            // ⭐ Format parameter `path` ke `dc_open`:
            //   "VID:PID:endpointIn:endpointOut" (hex, tanpa "0x")
            // Nama endpoint harus PERSIS salah satu dari:
            //   bulk | interrupt | control | none
            //
            // Bukti (D2 Mini 26 Nov 2026, log `debug_driver_genius_pro_java`):
            //   compareVidPid : table vid =257b pid= 3111   ← default .so
            //   compareVidPid : device vid =257b pid= a001 ← reader kita
            //   compareVidPid : failed                      ← PID tidak cocok
            //
            // Reader DECARD 257B:A001 punya endpoint (dumpsys usb):
            //   bulk IN 0x83 (32B), bulk OUT 0x03 (32B), interrupt 0x87 (8B)
            //   ⇒ pilih "bulk" untuk IN dan OUT.
            val path = "$VID_HEX:$PID_HEX:bulk:bulk"

            // ⭐ Retry: permission USB mungkin belum diberikan saat app start.
            // `.so` butuh `usbManager.hasPermission(device)` == true.
            var openResult = 0
            for (attempt in 1..OPEN_RETRY) {
                openResult = BasicOper.dc_open("AUSB", context, path, 0)
                Log.i(TAG, "dc_open(AUSB, path=$path) = $openResult (percobaan $attempt)")
                // ⭐⭐ F8.2d — `return@repeat` hanya keluar dari SAMPAI iterasi itu,
                // bukan menghentikan loop ⇒ `dc_open` tetap dipanggil 5× walaupun
                // percobaan pertama sukses (memicu open ganda pada reader).
                // Yang benar: `break`.
                if (openResult > 0) break
                if (attempt < OPEN_RETRY) Thread.sleep(OPEN_RETRY_DELAY_MS)
            }
            if (openResult <= 0) {
                // ⭐⭐ F8.2d — JANGAN `return` di sini.
                //
                // Dulu `return` ⇒ jalur `nativeLib`/`findCardJNI` (tujuan utama
                // validasi F8.2c) **tidak pernah dieksekusi** kalau `dc_open`
                // gagal — persis kondisi di tablet saat reader belum terpasang.
                // Sekarang: lanjut ke `probeNativeLib` supaya jalur native tetap
                // diuji (dan hasilnya tetap tercatat di logcat).
                //
                // ⛔ PENTING: `findCardJNI` **TIDAK** dipanggil lagi di sini.
                // Jalur itu memanggil `isContactlessAvailable` → `CallObjectMethodV`
                // dengan `jmethodID` NULL ⇒ SIGABRT ⇒ proses app mati.
                // Jalur native yang aman = engine ticketing MDD (`libmdd-lib.so`).
                Log.e(
                    TAG,
                    "PROBE GAGAL: reader tidak bisa dibuka (=$openResult) — " +
                        "lanjut ke engine ticketing MDD (bukan findCardJNI)",
                )
                probeNativeLib(context)
                return
            }

            val ver = BasicOper.dc_getver()
            Log.i(TAG, "dc_getver() = $ver")
            val sn = if (ver.startsWith("0000")) ver.substring(4) else ""
            Log.i(TAG, "SN_READER = $sn")

            val reset = BasicOper.dc_reset()
            Log.i(TAG, "dc_reset() = $reset")

            val cfg = BasicOper.dc_config_card(0)
            Log.i(TAG, "dc_config_card(0) = $cfg")

            // ⭐ Poll UID sampai ketemu. Mode "wait" = tanpa batas waktu,
            // supaya operator bisa menaruh kartu kapan saja.
            val deadline = if (waitForever) Long.MAX_VALUE
                else System.currentTimeMillis() + timeoutMs
            var uidHex = ""
            var lastLog = ""
            var poll = 0
            while (System.currentTimeMillis() < deadline) {
                val card = BasicOper.dc_card_n_hex(1)
                poll++
                val parts = card.split("|")
                if (parts.size > 1 && parts[0].startsWith("0000")) {
                    val candidate = parts[1].trim()
                    if (candidate.isNotEmpty()) {
                        uidHex = candidate
                        Log.i(TAG, "KARTU TERDETEKSI setelah $poll polling: UID=$uidHex")
                        break
                    }
                }
                // Log hanya saat status berubah — hammered logcat tidak berguna.
                if (card != lastLog) {
                    lastLog = card
                    Log.i(TAG, "dc_card_n_hex(1) = $card")
                }
                Thread.sleep(POLL_MS)
            }

            if (uidHex.isNotEmpty()) {
                Log.i(TAG, "UID_CARD = $uidHex")

                // ⭐ UID panjang (7 byte untuk MIFARE 4K) — `dc_card_n_hex(2)`
                //   meminta UID lengkap, `dc_card_n_hex(1)` = UID pendek (4 byte).
                runCatching {
                    val uidLong = BasicOper.dc_card_n_hex(2)
                    Log.i(TAG, "UID_CARD_LONG = $uidLong")
                }

                // ⭐ Baca value block — TANPA auth dulu.
                //   ⚠️ Format balasan library: "0000|" + payload.
                //   ⇒ payload mulai di index **5** (bukan 4) — vendor memakai
                //     `substring(5)`. Ini sempat jadi bug parsing.
                for (block in intArrayOf(0, 1, 12, 13, 14)) {
                    val read = runCatching { BasicOper.dc_read_hex(block) }
                        .getOrElse { "ERR:${it.message}" }
                    Log.i(TAG, "dc_read_hex($block) = $read")
                }

                // ⭐ Auth dengan key default MIFARE A (`A00000000000`).
                //   ⚠️ `m1Auth` di driver vendor: keyType = (keyTypeByte == 'A')
                //     ? 0 : 4, dan sector = block >> 2.
                //   ⇒ untuk blok 12/13/14, sector = 3 (12>>2), keyType 0.
                val keyHex = "A00000000000"
                for (sector in intArrayOf(0, 3)) {
                    for (keyType in intArrayOf(0, 4)) {
                        val load = runCatching { BasicOper.dc_load_key_hex(keyType, sector, keyHex) }
                            .getOrElse { "ERR:${it.message}" }
                        val auth = runCatching { BasicOper.dc_authentication(keyType, sector) }
                            .getOrElse { "ERR:${it.message}" }
                        Log.i(TAG, "auth sector=$sector keyType=$keyType load=$load auth=$auth")
                        if (auth.startsWith("0000")) {
                            for (block in intArrayOf(12, 13, 14)) {
                                val read = runCatching { BasicOper.dc_read_hex(block) }
                                    .getOrElse { "ERR:${it.message}" }
                                Log.i(TAG, "AUTHED dc_read_hex($block) = $read")
                            }
                        }
                    }
                }

                Log.i(TAG, "PROBE OK: reader + kartu terbaca")
            } else {
                Log.w(TAG, "UID_CARD = (kosong) — tidak ada kartu terdeteksi")
                Log.i(TAG, "PROBE OK: reader terbaca, kartu belum")
            }

            BasicOper.dc_exit()
            Log.i(TAG, "=== PROBE END ===")

            // ─────────────────────────────────────────────────────────
            // ⭐ PROBE 2 — jalur `nativeLib` (libnative-lib.so), engine
            //   USE_Dcard_D8_N = 12 (reader DECARD USB).
            //   Ini jalur yang dipakai vendor app untuk ticketing:
            //   findCardJNI → mddTicketingSetCardType → (getMKey → derive key)
            // ─────────────────────────────────────────────────────────
            probeNativeLib(context)
        } catch (t: Throwable) {
            Log.e(TAG, "PROBE ERROR: ${t.javaClass.simpleName}: ${t.message}", t)
        } finally {
            // ⭐⭐ F8.2d — Selalu lepas guard, bahkan kalau exception.
            // Kalau tidak, satu probe yang crash akan memblokir semua probe
            // berikutnya (probe tidak akan pernah jalan lagi).
            probeRunning.set(false)
        }
    }
}
