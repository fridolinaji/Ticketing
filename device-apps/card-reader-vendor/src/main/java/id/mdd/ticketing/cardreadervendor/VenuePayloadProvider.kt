package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.util.Log
import java.io.File

/**
 * SUMBER PAYLOAD VENUE UNTUK JALUR TOP-UP NATIVE.
 *
 * Latar belakang
 * --------------
 * [id.mdd.ticketing.bridge.card.CardService.topUp] memakai jalur native HANYA
 * kalau ada payload venue. Tanpa payload, app diam-diam jatuh ke jalur DECARD
 * lama yang gagal menulis di kartu venue (error `writeBlock GAGAL block=12`).
 *
 * ⚠️ PAYLOAD VENUE MDD BUKAN debugResponse dari endpoint key ceremony.
 *    Yang dipakai adalah file payload di storage privat aplikasi:
 *    - `vendor_dr_forged.hex` -> payload hasil forge (MDD_WK = kunci kartu)
 *    - `vendor_dr.hex`        -> payload venue asli dari server
 *
 * ⚠️ Kedua file HANYA ada di perangkat, tidak di repo. Kalau tidak ada,
 *    provider mengembalikan null dan CardService jatuh ke jalur DECARD
 *    (fallback aman) - aplikasi tidak boleh crash.
 *
 * Aturan
 * ------
 * - Urutan pilihan file: forged dulu, lalu venue asli.
 * - Payload kosong/blank dianggap tidak ada.
 * - Forge on-demand HANYA kalau file venue asli dipakai dan `MDD_WK`-nya
 *   belum cocok dengan kunci kartu (isi blok 4).
 * - Kunci dan payload tidak pernah masuk log - hanya sidik jari SHA-256 6 hex.
 *
 * Bentuk API sengaja dipisah dua
 * -----------------------------
 * - [select], [readPayloadFile], [workingKeyOf] : murni file, tanpa native
 *   (bisa diuji penuh di JVM).
 * - [resolve] : pakai engine native untuk forge on-demand.
 */
object VenuePayloadProvider {

    private const val TAG = "VenuePayload"

    /** Nama file payload venue asli di storage privat aplikasi. */
    const val FILE_VENUE = "vendor_dr.hex"

    /** Nama file payload hasil forge di storage privat aplikasi. */
    const val FILE_FORGED = "vendor_dr_forged.hex"

    /** Penanda sumber payload hasil forge on-demand (bukan dari file). */
    const val SOURCE_FORGED_ON_DEMAND = "forged:on-demand"

    /** Panjang kunci kerja vendor dalam hex - 16 byte = 32 karakter. */
    private const val WORKING_KEY_HEX_LEN = 32

    /** Panjang kunci kerja vendor dalam byte - 16 byte. */
    private const val WORKING_KEY_LEN = 16

    /** Timeout deteksi kartu saat forge on-demand (ms). */
    private const val CARD_DETECT_TIMEOUT_MS = 5000

    /**
     * Counter pemanggilan forge - hanya untuk test dan diagnosis, tidak
     * pernah berisi secret.
     */
    @Volatile
    var forgeInvocationCount: Int = 0
        private set

    /** Reset counter forge (dipakai unit test). */
    fun resetForgeCounter() {
        forgeInvocationCount = 0
    }

    /**
     * Hasil pemilihan payload venue.
     *
     * @property hex payload terenkripsi (hex).
     * @property forged true kalau payload sudah memakai kunci kartu.
     * @property source asal payload (nama file atau penanda forge on-demand).
     */
    data class VenuePayload(
        val hex: String,
        val forged: Boolean,
        val source: String,
    )

    /**
     * Kontras minimum untuk forge on-demand.
     *
     * Sengaja dibuat sempit supaya logika forge bisa diuji TANPA native
     * sungguhan (fake di unit test).
     */
    interface ForgeEngine {

        /** Jalankan blok sebagai satu rangkaian atomik (satu stack native). */
        fun <T> runExclusive(block: () -> T): T

        /** Deteksi kartu di reader; true kalau kartu terdeteksi. */
        fun detectCard(timeoutMs: Int): Boolean

        /** Buka sesi kartu vendor dengan payload hex. */
        fun openVendorSession(payload: String): VendorCardSession.Result

        /** Lepaskan kartu supaya stack native bebas untuk sesi berikutnya. */
        fun releaseCard()
    }

    /**
     * Adapter [ForgeEngine] di atas [MddNativeEngine] (native sungguhan).
     */
    class NativeForgeEngine(private val engine: MddNativeEngine) : ForgeEngine {

        override fun <T> runExclusive(block: () -> T): T = engine.withExclusiveAccess(block)

        override fun detectCard(timeoutMs: Int): Boolean =
            runCatching { engine.readCard(timeoutMs) != null }.getOrDefault(false)

        override fun openVendorSession(payload: String): VendorCardSession.Result =
            engine.openVendorSession(payload)

        override fun releaseCard() = engine.releaseCard()
    }

    // ── Bagian 1: pemilihan file (murni, tanpa native) ──────────────

    /**
     * Pilih payload venue dari storage privat aplikasi.
     *
     * Urutan: file forged dulu, lalu file venue asli.
     * Payload kosong atau blank dianggap tidak ada.
     *
     * @return payload terpilih, atau null kalau tidak ada yang bisa dipakai.
     */
    fun select(filesDir: File): VenuePayload? {
        forgedFile(filesDir)?.let { return it }
        return venueFile(filesDir)
    }

    /** Payload dari file `vendor_dr_forged.hex` (null kalau tidak ada/blank). */
    fun forgedFile(filesDir: File): VenuePayload? {
        val hex = readPayloadFile(File(filesDir, FILE_FORGED)) ?: return null
        return VenuePayload(hex = hex, forged = true, source = FILE_FORGED)
    }

    /** Payload dari file `vendor_dr.hex` (null kalau tidak ada/blank). */
    fun venueFile(filesDir: File): VenuePayload? {
        val hex = readPayloadFile(File(filesDir, FILE_VENUE)) ?: return null
        return VenuePayload(hex = hex, forged = false, source = FILE_VENUE)
    }

    /**
     * Baca file payload venue.
     *
     * @return hex payload, atau null kalau file tidak ada, kosong, atau
     *   isinya bukan hex (payload rusak tidak boleh diteruskan ke native).
     */
    fun readPayloadFile(file: File): String? {
        if (!file.isFile) return null
        val raw = runCatching { file.readText() }.getOrNull() ?: return null
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (text.length % 2 != 0) return null
        if (!text.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return text
    }

    /**
     * Ambil field `MDD_WK` dari plaintext payload (hasil dekripsi).
     *
     * @return hex kunci kerja (32 karakter) atau null kalau field tidak ada.
     */
    fun workingKeyOf(plain: String): String? {
        val wk = VendorPayloadForge.parseFields(plain)["MDD_WK"]?.trim()?.uppercase() ?: return null
        if (wk.length != WORKING_KEY_HEX_LEN) return null
        if (!wk.all { it in '0'..'9' || it in 'A'..'F' }) return null
        return wk
    }

    // ── Bagian 2: forge (murni, tanpa native) ────────────────────────

    /**
     * Forge payload venue: ganti HANYA field `MDD_WK` dengan kunci kartu,
     * lalu encrypt ulang dengan aturan transport vendor.
     *
     * @param payloadHex payload venue terenkripsi.
     * @param cardKeyHex kunci kartu 16 byte dalam hex (32 karakter).
     * @param seed seed device (`Build.SERIAL`) untuk kunci transport.
     * @return payload terenkripsi baru, atau null kalau gagal.
     */
    fun forge(payloadHex: String, cardKeyHex: String, seed: String): String? {
        forgeInvocationCount++
        if (cardKeyHex.length != WORKING_KEY_HEX_LEN) {
            Log.w(TAG, "forge: panjang kunci kartu tidak wajar")
            return null
        }
        val key24 = runCatching { VendorPayloadForge.buildKey(seed) }.getOrNull() ?: return null
        val plain = runCatching { VendorPayloadForge.decrypt(payloadHex, key24) }.getOrNull()
        if (plain == null) {
            Log.w(TAG, "forge: dekripsi payload venue gagal")
            return null
        }
        val forgedPlain = runCatching {
            VendorPayloadForge.withWorkingKey(plain, cardKeyHex)
        }.getOrNull()
        if (forgedPlain == null) {
            Log.w(TAG, "forge: field MDD_WK tidak bisa diganti")
            return null
        }
        return runCatching { VendorPayloadForge.encrypt(forgedPlain, key24) }.getOrNull()
    }

    // ── Bagian 3: resolusi lengkap (pakai native untuk forge) ──────

    /**
     * Resolusi payload venue: pilih file, lalu forge on-demand bila perlu.
     *
     * ⭐ Urutan native dijaga ketat:
     *   1. [ForgeEngine.detectCard] - kartu harus terdeteksi dulu, kalau tidak
     *      sesi vendor ditolak (`cardPresent = lastUid != null`).
     *   2. [ForgeEngine.openVendorSession] - ambil kunci kartu (blok 4).
     *   3. [ForgeEngine.releaseCard] - WAJIB, supaya `activateDebug` pada
     *      sesi berikutnya menimpa `.bss` dengan benar (pola yang sama dengan
     *      `VendorSelfProvisionProbe`).
     *
     * @param filesDir storage privat aplikasi.
     * @param seed seed device untuk aturan transport payload.
     * @param engine engine native untuk forge on-demand; null berarti payload
     *   venue dipakai apa adanya (tanpa forge).
     * @return payload siap pakai, atau null kalau tidak ada payload.
     */
    fun resolve(filesDir: File, seed: String, engine: ForgeEngine?): VenuePayload? {
        val selected = select(filesDir) ?: return null

        // Payload dari file forged sudah memakai kunci kartu -> tidak perlu forge.
        if (selected.forged) return selected

        // Tanpa engine native tidak ada cara mengambil kunci kartu.
        if (engine == null) return selected

        val cardKeyHex = runCatching {
            engine.runExclusive {
                try {
                    engine.detectCard(CARD_DETECT_TIMEOUT_MS)
                    val result = engine.openVendorSession(selected.hex)
                    result.cardKey?.takeIf { it.size == WORKING_KEY_LEN }
                } finally {
                    // WAJIB: lepas kartu sebelum sesi native berikutnya.
                    runCatching { engine.releaseCard() }
                }
            }
        }.getOrNull()?.let { bytesToHex(it) }

        if (cardKeyHex == null) {
            Log.w(TAG, "kunci kartu tidak terbaca - payload venue dipakai apa adanya")
            return selected
        }

        val venueWk = runCatching { VendorPayloadForge.buildKey(seed) }.getOrNull()
            ?.let { key -> runCatching { VendorPayloadForge.decrypt(selected.hex, key) }.getOrNull() }
            ?.let { workingKeyOf(it) }

        if (venueWk != null && venueWk.equals(cardKeyHex, ignoreCase = true)) {
            Log.i(TAG, "MDD_WK venue sudah cocok dengan kartu - forge tidak perlu")
            return selected
        }

        val forgedHex = forge(selected.hex, cardKeyHex, seed)
        if (forgedHex == null) {
            Log.w(TAG, "forge gagal - payload venue dipakai apa adanya")
            return selected
        }
        Log.i(
            TAG,
            "payload venue di-forge on-demand, fingerprint=" +
                VendorPayloadForge.fingerprint(forgedHex.toByteArray()),
        )
        return VenuePayload(hex = forgedHex, forged = true, source = SOURCE_FORGED_ON_DEMAND)
    }

    // ── Bagian 4: pembungkus LAZY untuk CardService ─────────────────

    /**
     * Supplier payload LAZY untuk
     * [id.mdd.ticketing.bridge.card.CardServiceFactory.createWithMdd].
     *
     * ⭐ PENTING: tidak ada stack native yang dibuka sampai `topUp()`
     *    benar-benar jalan. Supervisor cukup memanggil supplier ini saat
     *    operasi, tidak perlu menyiapkan native stack saat app start.
     *
     * @param context konteks aplikasi.
     * @param engine engine native (null berarti tanpa forge on-demand).
     * @return supplier payload hex (null kalau payload tidak tersedia).
     */
    fun lazyProvider(context: Context, engine: MddNativeEngine?): () -> String? {
        val app = context.applicationContext
        val filesDir = app.filesDir
        val seed = runCatching { android.os.Build.SERIAL.orEmpty() }.getOrDefault("")
        val forgeEngine = engine?.let { NativeForgeEngine(it) }
        var cached: String? = null
        var resolved = false
        return {
            synchronized(this@VenuePayloadProvider) {
                if (!resolved) {
                    resolved = true
                    cached = runCatching { resolve(filesDir, seed, forgeEngine) }
                        .getOrNull()
                        ?.hex
                }
                cached
            }
        }
    }

    /** Byte array -> hex huruf besar (tanpa pemisah). */
    fun bytesToHex(data: ByteArray): String =
        data.joinToString("") { "%02X".format(it) }
}
