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
 * - ⭐⭐⭐ **Jalur TULIS native TIDAK BOLEH memakai forge.** Payload venue
 *   dipakai apa adanya. Alasannya terverifikasi di lapangan: native
 *   menurunkan Key B per sektor dari triple venue, jadi mengganti
 *   `MDD_WK` dengan kunci kartu membuat Key B turunan ≠ Key B di kartu ⇒
 *   autentikasi tulis ditolak `0x5001`.
 * - Forge tetap tersedia sebagai utilitas eksplisit ([forge]) untuk
 *   keperluan **diagnostik/aktivasi** - bukan untuk top-up.
 * - Kunci dan payload tidak pernah masuk log - hanya sidik jari SHA-256 6 hex.
 *
 * Bentuk API sengaja dipisah dua
 * -----------------------------
 * - [select], [readPayloadFile], [workingKeyOf] : murni file, tanpa native
 *   (bisa diuji penuh di JVM).
 * - [resolve] : memilih payload venue apa adanya (tanpa native, tanpa forge).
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
    fun forge(
        payloadHex: String,
        cardKeyHex: String,
        seed: String,
        masterKeyHex: String? = null,
    ): String? {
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
        var forgedPlain = runCatching {
            VendorPayloadForge.withWorkingKey(plain, cardKeyHex)
        }.getOrNull()
        if (forgedPlain == null) {
            Log.w(TAG, "forge: field MDD_WK tidak bisa diganti")
            return null
        }
        if (masterKeyHex != null) {
            forgedPlain = runCatching {
                VendorPayloadForge.withField(forgedPlain, "MDD_MK", masterKeyHex)
            }.getOrNull()
            if (forgedPlain == null) {
                Log.w(TAG, "forge: field MDD_MK tidak bisa diganti")
                return null
            }
            Log.i(TAG, "forge: MDD_MK diganti (master key override)")
        }
        return runCatching { VendorPayloadForge.encrypt(forgedPlain, key24) }.getOrNull()
    }

    // ── Bagian 3: resolusi lengkap (pakai native untuk forge) ──────

    /**
     * Resolusi payload venue untuk jalur TULIS native.
     *
     * ⭐⭐⭐ PAYLOAD VENUE DIPAKAI **APA ADINYA** - TIDAK BOLEH DI-FORGE
     * -----------------------------------------------------------
     * Bukti lapangan (9 Des 2026, kartu venue `CB77F59F`):
     * ```
     * VendorTopUp: probe: pakai payload venue ASLI (tanpa forge)
     * VendorTopUp: TOPUP cSessionId=1796803837 amount=100 -> ok=true status=0x0000
     * ```
     * Root cause yang sama-sama terverifikasi:
     * - Native menurunkan **Key B per sektor** dari triple venue (MK/MC/WK).
     * - Forge mengganti `MDD_WK` dengan kunci kartu (isi blok 4) ⇒ Key B
     *   turunan jadi **tidak sama** dengan Key B di kartu ⇒ autentikasi tulis
     *   ditolak `0x5001 / ERROR_MIFARE_AUTH`.
     * - Sidik jari Key B native saat tulis persis sama dengan
     *   `generate_sam_key(sector, uid, MK/MC/WK **venue**).
     *
     * ⚠️ Konsekuensi: [resolve] TIDAK lagi membuka sesi native untuk
     *    memancing kunci kartu. Sesi native cukup dibuka **SATU KALI**,
     *    di jalur tulis ([MddNativeEngine.openVendorSession]).
     *
     * @param filesDir storage privat aplikasi.
     * @param seed seed device untuk aturan transport payload.
     * @param engine engine native; **tidak lagi dipakai** untuk forge.
     *   Parameter dipertahankan agar call site lama tidak rusak.
     * @return payload siap pakai, atau null kalau tidak ada payload.
     */
    fun resolve(filesDir: File, seed: String, engine: ForgeEngine?): VenuePayload? {
        val selected = select(filesDir) ?: return null

        // ⭐ Payload venue dipakai apa adanya. Forge **tidak** boleh terjadi
        //   di jalur tulis native (lihat catatan di atas).
        if (!selected.forged) {
            Log.i(TAG, "payload venue dipakai apa adanya (tanpa forge): ${selected.source}")
        }
        return selected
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
