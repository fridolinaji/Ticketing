package id.mdd.ticketing.cardreadervendor

import android.content.Context
import id.mdd.ticketing.shared.card.CardKeys
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/**
 * ⭐ Sumber kunci sektor literal — dibaca dari `libloket-lib.so` saat runtime.
 *
 * ⭐⭐⭐ KENAPA BACA DARI `.so`, BUKAN FILE KUNCI TERPISAH
 * -------------------------------------------------------
 * `libloket-lib.so` **sudah** ikut ter-install di APK (lewat modul
 * `:card-reader-vendor`) dan isinya **sudah** memuat kedua kunci sebagai
 * literal di `.data`. Bila kita membuat file kunci terpisah, kita berarti
 * menduplikasi rahasia ke tempat kedua — dan memunculkan pertanyaan
 * "mana yang benar kalau berbeda?".
 *
 * Dengan membaca dari `.so` yang sama:
 *  - **satu sumber kebenaran** — mustahil basi antara APK & file kunci,
 *  - **tidak ada materi kunci baru** di repo (`.so` sudah tracked),
 *  - **nilai kunci tidak pernah** masuk ke log, dokumen, atau resource JSON.
 *
 * 🗺️ PETA SEKTOR (dari `Recon-Kartu-MIFARE-Format.md` + disasm `loketIsMyCard`)
 * ```
 * sektor 0  → blok 1,2            identitas kartu   → static_key1
 * sektor 1  → blok 4,5,6          produk/kuota      → static_key2
 * sektor 2  → blok 8,9,10         produk/kuota      → static_key2
 * sektor 3  → blok 12,13,14       SALDO + ATC + MAC → static_key2
 * sektor 5  → blok 20,21,22       data gate 1       → static_key2
 * sektor 6  → blok 24,25,26       data gate 2       → static_key2
 * sektor 7  → blok 28,29,30       produk/kuota C    → static_key2
 * sektor 8  → blok 32,33,34       produk/kuota D    → static_key2
 * ```
 * ⚠️ Sektor 4 **tidak dipakai** venue ⇒ tidak ada di peta; fallback memakai key2.
 */
object SectorKeyProvider {

    /** Panjang kunci MIFARE Classic. */
    const val KEY_LENGTH = 6

    /** vaddr simbol `static_key1` di `libloket-lib.so` (sektor 0). */
    private const val STATIC_KEY1_VADDR = 0x6000

    /** vaddr simbol `static_key2` di `libloket-lib.so` (sektor 1,2,3,5,6,7,8). */
    private const val STATIC_KEY2_VADDR = 0x6006

    /** Nama file `.so` di dalam APK. */
    private const val LIB_NAME = "libloket-lib.so"

    /** Library native tempat `.so` di-install saat runtime. */
    private const val NATIVE_LIB_DIR = "lib"

    /** Entry `.so` di dalam APK (path relatif di zip). */
    private const val APK_LIB_ENTRY = "lib/armeabi-v7a/$LIB_NAME"

    /** Sector yang memakai `static_key1`. */
    private val SECTORS_KEY1 = intArrayOf(0)

    /** Sector yang memakai `static_key2`. */
    private val SECTORS_KEY2 = intArrayOf(1, 2, 3, 5, 6, 7, 8)

    /**
     * Dua kunci literal hasil ekstraksi.
     *
     * @param key1 kunci untuk sektor 0
     * @param key2 kunci untuk sektor 1,2,3,5,6,7,8
     */
    data class ExtractedKeys(
        val key1: ByteArray,
        val key2: ByteArray,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ExtractedKeys) return false
            return key1.contentEquals(other.key1) && key2.contentEquals(other.key2)
        }

        override fun hashCode(): Int = 31 * key1.contentHashCode() + key2.contentHashCode()
    }

    /**
     * Bangun [CardKeys] untuk kartu venue dari kunci yang sudah diekstrak.
     *
     * Mengembalikan peta sektor + fallback `key2`.
     */
    fun venueKeys(keys: ExtractedKeys): CardKeys {
        val map = HashMap<Int, ByteArray>()
        SECTORS_KEY1.forEach { map[it] = keys.key1 }
        SECTORS_KEY2.forEach { map[it] = keys.key2 }
        return CardKeys(sectorKeys = map, defaultKey = keys.key2)
    }

    /**
     * ⭐⭐ Baca kunci dari `libloket-lib.so` milik APK ini.
     *
     * ⚠️⚠️ **Dua sumber, urutannya penting** (bukti tablet T2mini, 30 Nov 2026):
     *
     *  1. **Langsung dari APK (ZipFile)** — sumber utama.
     *     Android 7.1 (API 25) dapat berjalan dengan `extractNativeLibs=false`,
     *     artinya `.so` **tidak pernah diekstrak ke disk**; direktori
     *     `/data/app/<pkg>/lib/arm/` pun **kosong**. Membaca dari APK
     *     selalu berhasil dan tidak bergantung setting OEM.
     *  2. **Dari `nativeLibraryDir`** — fallback untuk perangkat yang
     *     memang mengekstrak `.so` ke disk.
     *
     * @param context konteks aplikasi
     * @throws IOException bila `.so` tidak ditemukan di kedua sumber
     */
    @Throws(IOException::class)
    fun loadFromApk(context: Context): ExtractedKeys {
        // ── Sumber 1: dari dalam APK ─────────────────────────────
        val apkPath = context.applicationInfo.sourceDir
        if (apkPath.isNotEmpty() && File(apkPath).isFile) {
            try {
                ZipFile(apkPath).use { zip ->
                    // ⚠️ `zip.entries()` mengembalikan `Enumeration`, bukan
                    //   `Sequence` ⇒ harus dikonversi dulu sebelum `firstOrNull`.
                    val entry = zip.getEntry(APK_LIB_ENTRY)
                        ?: zip.entries().asSequence().firstOrNull { it.name.endsWith("/$LIB_NAME") }
                    if (entry != null) {
                        zip.getInputStream(entry).use { input ->
                            return extractFromElf(input.readBytes())
                        }
                    }
                }
            } catch (e: IOException) {
                // Lanjut ke fallback disk — jangan gagalkan di sini.
                lastApkError = e.message
            }
        }

        // ── Sumber 2: dari nativeLibraryDir ──────────────────────
        val nativeDir = File(context.applicationInfo.nativeLibraryDir, NATIVE_LIB_DIR)
        val candidates = listOf(
            File(nativeDir, LIB_NAME),
            File(context.applicationInfo.nativeLibraryDir, LIB_NAME),
        )
        val so = candidates.firstOrNull { it.isFile && it.canRead() }
        if (so != null) {
            return extractFromElf(so.readBytes())
        }

        throw IOException(
            "$LIB_NAME tidak ditemukan di APK ($apkPath) maupun di " +
                candidates.joinToString { it.path },
        )
    }

    /** Pesan error terakhir saat baca dari APK gagal (untuk diagnosis). */
    @Volatile
    var lastApkError: String? = null
        private set

    /**
     * Ekstrak `static_key1`/`static_key2` dari isi ELF `libloket-lib.so`.
     *
     * ⚠️ Mapping vaddr → file offset **dihitung dari program header ELF**,
     * bukan asumsi. Untuk `libloket-lib.so` segment LOAD RW punya
     * `file_off 0x4e04` dan `vaddr 0x5e04`, sehingga `vaddr 0x6000`
     * → `file offset 0x5000`.
     */
    fun extractFromElf(elf: ByteArray): ExtractedKeys {
        val segments = readLoadSegments(elf)
        val key1 = readAtVaddr(elf, segments, STATIC_KEY1_VADDR, "static_key1")
        val key2 = readAtVaddr(elf, segments, STATIC_KEY2_VADDR, "static_key2")
        return ExtractedKeys(key1, key2)
    }

    /**
     * Baca daftar segment PT_LOAD sebagai (vaddr, fileOffset, fileSize).
     */
    private fun readLoadSegments(elf: ByteArray): List<Triple<Int, Int, Int>> {
        require(elf.size >= 52) { "ELF terlalu pendek" }
        require(elf[0] == 0x7f.toByte() && elf[1] == 'E'.code.toByte()) { "bukan file ELF" }
        require(elf[4] == 1.toByte()) { "hanya ELF 32-bit yang didukung" }
        require(elf[5] == 1.toByte()) { "hanya little-endian yang didukung" }

        val ePhoff = readU32(elf, 28)
        val ePhentsize = readU16(elf, 42)
        val ePhnum = readU16(elf, 44)

        val segments = mutableListOf<Triple<Int, Int, Int>>()
        for (i in 0 until ePhnum) {
            val off = ePhoff + i * ePhentsize
            if (off + 32 > elf.size) break
            if (readU32(elf, off) != PT_LOAD) continue
            val pOffset = readU32(elf, off + 4)
            val pVaddr = readU32(elf, off + 8)
            val pFilesz = readU32(elf, off + 16)
            segments.add(Triple(pVaddr, pOffset, pFilesz))
        }
        require(segments.isNotEmpty()) { "tidak ada segment PT_LOAD" }
        return segments
    }

    private fun readAtVaddr(
        elf: ByteArray,
        segments: List<Triple<Int, Int, Int>>,
        vaddr: Int,
        label: String,
    ): ByteArray {
        val hit = segments.firstOrNull { (va, _, size) -> vaddr >= va && vaddr < va + size }
            ?: throw IllegalArgumentException(
                "vaddr 0x${vaddr.toString(16)} ($label) tidak di segment PT_LOAD"
            )
        val (_, fileOffset, _) = hit
        val offset = fileOffset + (vaddr - hit.first)
        require(offset + KEY_LENGTH <= elf.size) {
            "vaddr 0x${vaddr.toString(16)} ($label) melewati akhir file"
        }
        return elf.copyOfRange(offset, offset + KEY_LENGTH)
    }

    private fun readU16(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)

    private fun readU32(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)

    private const val PT_LOAD = 1
}
