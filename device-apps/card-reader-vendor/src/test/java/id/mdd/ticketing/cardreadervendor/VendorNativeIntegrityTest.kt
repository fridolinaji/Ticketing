package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * ⭐ Guardrail integritas pustaka native vendor (Opsi B1).
 *
 * ⭐ `.so` vendor berasal dari APK loket TKL Ecopark (`com.mdd.dolan_tablet`).
 * Karena `System.loadLibrary` **tidak** gagal dengan pesan yang berguna saat
 * `.so` salah versi / rusak, guardrail ini memverifikasi:
 *
 *  1. Kehadiran `.so` yang **wajib** untuk jalur ticketing
 *  2. SHA-256 tiap file cocok dengan manifest `armeabi-v7a.sha256`
 *  3. Symbol JNI yang dibutuhkan benar-benar ada di `.so`
 *
 * ⇒ Tanpa guardrail, kegagalan muncul sebagai `UnsatisfiedLinkError` saat
 * operator tap kartu — jauh dari Causes, dan sulit didiagnosis.
 */
class VendorNativeIntegrityTest {

    private val jniLibs = File("src/main/jniLibs")
    private val manifest = File(jniLibs, "armeabi-v7a.sha256")

    /** `.so` yang WAJIB ada — tanpa salah satunya jalur ticketing tidak jalan. */
    private val required = listOf(
        "libnative-lib.so",   // findCardJNI, getDataJNI, getMKey, mifareAuth/Read/Write
        "libreader-lib.so",   // JNI shim → readerLib
        "libmdd-lib.so",      // mddTicketingTopup/Deduct/GenerateCrc
    )

    @Test
    fun `required native libraries are present`() {
        assertTrue(
            "Direktori jniLibs harus ada: ${jniLibs.absolutePath}",
            jniLibs.isDirectory,
        )

        for (name in required) {
            val f = File(jniLibs, "armeabi-v7a/$name")
            assertTrue(
                "WAJIB ada: armeabi-v7a/$name (pustaka native vendor)",
                f.isFile,
            )
            assertTrue(
                "armeabi-v7a/$name tidak boleh kosong",
                f.length() > 0,
            )
        }
    }

    @Test
    fun `checksum manifest exists and covers required libraries`() {
        assertTrue(
            "Manifest checksum harus ada: ${manifest.absolutePath}",
            manifest.isFile,
        )

        val text = manifest.readText()

        for (name in required) {
            assertTrue(
                "Manifest harus memuat $name",
                text.contains(name),
            )
        }
    }

    @Test
    fun `every native library matches its recorded checksum`() {
        assertTrue("Manifest checksum harus ada", manifest.isFile)

        var checked = 0

        for (line in manifest.readLines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            val parts = trimmed.split(Regex("\\s+"), limit = 2)
            if (parts.size != 2) continue

            val expected = parts[0].trim()
            val path = parts[1].trim()

            val file = File(jniLibs, path)
            assertTrue("File dalam manifest harus ada: $path", file.isFile)

            val actual = sha256(file)

            assertEquals(
                "SHA-256 tidak cocok untuk $path — file .so berubah/korup",
                expected,
                actual,
            )

            checked++
        }

        assertTrue("Manifest harus berisi minimal ${required.size} entri", checked >= required.size)
    }

    /**
     * ⭐ Verifikasi symbol JNI benar-benar ada di `.so`.
     *
     * Memakai `nm` eksternal — kalau tidak tersedia, test di-skip (bukan
     * gagal), karena guardrail ini soal integritas, bukan soal runtime.
     */
    @Test
    fun `native libraries export the jni symbols we bind to`() {
        val nativeLib = File(jniLibs, "armeabi-v7a/libnative-lib.so")
        assertTrue("libnative-lib.so harus ada", nativeLib.isFile)

        val nmOutput = runCatching {
            val process = ProcessBuilder(
                "nm", "-D", "--defined-only", nativeLib.absolutePath,
            ).redirectErrorStream(true).start()

            process.inputStream.bufferedReader().readText()
        }.getOrElse { "" }

        if (nmOutput.isBlank()) {
            // `nm` tidak tersedia di environment ini — lewati, jangan gagalkan build.
            return
        }

        val requiredSymbols = listOf(
            "Java_com_medicom_dudikov_mybanklibrary_nativeLib_findCardJNI",
            "Java_com_medicom_dudikov_mybanklibrary_nativeLib_getDataJNI",
            "Java_com_medicom_dudikov_mybanklibrary_nativeLib_getMKey",
            "Java_com_medicom_dudikov_mybanklibrary_nativeLib_mifareAuthJNI",
            "Java_com_medicom_dudikov_mybanklibrary_nativeLib_mifareReadBlockJNI",
            "Java_com_medicom_dudikov_mybanklibrary_nativeLib_mifareWriteBlockJNI",
        )

        for (symbol in requiredSymbols) {
            assertTrue(
                "Symbol JNI tidak ditemukan di libnative-lib.so: $symbol",
                nmOutput.contains(symbol),
            )
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
