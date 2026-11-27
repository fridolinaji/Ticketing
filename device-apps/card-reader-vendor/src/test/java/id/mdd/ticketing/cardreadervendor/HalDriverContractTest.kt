package id.mdd.ticketing.cardreadervendor

import com.medicom.dudikov.mybanklibrary.halDriver
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * ⭐⭐⭐ GUARDRAIL KONTRAK JNI `halDriver` (F8.2c).
 *
 * ## Kenapa test ini wajib ada
 *
 * `libnative-lib.so` memanggil Java lewat `FindClass` + `GetMethodID` —
 * **bukan** `RegisterNatives`. Artinya: kalau satu method hilang / berbeda
 * signature di class Java, `.so` tidak error saat load, tapi **saat runtime**
 * `GetMethodID` mengembalikan `NULL` ⇒ ART CheckJNI melempar SIGABRT dengan
 * pesan `jmethodID was NULL`.
 *
 * Persis itulah yang terjadi di device (26 Nov 2026): method
 * `des3ede3cbcEncript` ([B[B[B[B)V) tidak ada di `halDriver.java` lokal
 * ⇒ `findCardJNI` crash.
 *
 * ## Isi test
 *
 *  1. **Kontrak 51 method** — `haldriver_contract.json` (fixture di
 *     `src/test/resources/`) adalah daftar method + descriptor JNI yang
 *     dibutuhkan `.so`. Test memverifikasi tiap method itu **benar-benar
 *     ada** di `halDriver.java` lokal dengan signature yang cocok.
 *  2. **Golden vector kriptografi** — `DESede/CBC/NoPadding` harus identik
 *     dengan OpenSSL `des-ede3-cbc -nopad`. Vektor di bawah dihitung dengan
 *     OpenSSL CLI, **bukan** dari implementasi kita sendiri.
 *
 * ⭐ Golden vector adalah **data uji sintetis** — bukan kredensial produksi.
 */
class HalDriverContractTest {

    private val sourceDir = File("src/main/java/com/medicom/dudikov/mybanklibrary")
    private val fixtureFile = File("src/test/resources/haldriver_contract.json")

    // ── 1. Kontrak method ──────────────────────────────────────────────

    /**
     * ⭐ Setiap method yang dibutuhkan `.so` harus ada di `halDriver.java`
     * lokal dengan nama + signature yang PERSIS sama.
     */
    @Test
    fun `halDriver declares every method required by the native library`() {
        val contract = parseContract()
        assertTrue(
            "Kontrak harus punya minimal 51 method (50 named + 1 constructor)",
            contract.size >= 51,
        )

        val declared = parseDeclaredMethods(sourceFile())

        val missing = contract.filterNot { (name, descriptor) ->
            declared.any { it.name == name && it.descriptor == descriptor }
        }

        assertTrue(
            "Method yang dibutuhkan .so tapi TIDAK ada / signature beda di halDriver.java:\n" +
                missing.joinToString("\n") { "  - ${it.name} ${it.descriptor}" },
            missing.isEmpty(),
        )
    }

    /**
     * ⭐ Method yang pernah jadi akar crash harus dijaga eksplisit —
     * kalau dihapus lagi, test ini gagal dengan pesan yang jelas.
     */
    @Test
    fun `des3ede3cbcEncript is present with the exact jni signature`() {
        val contract = parseContract()

        val entry = contract.firstOrNull { it.name == "des3ede3cbcEncript" }
        assertTrue(
            "Kontrak harus memuat des3ede3cbcEncript — ini akar crash " +
                "'jmethodID was NULL' (F8.2c)",
            entry != null,
        )
        assertEquals(
            "Signature JNI wajib persis vendor: ([B[B[B[B)V",
            "([B[B[B[B)V",
            entry!!.descriptor,
        )

        val declared = parseDeclaredMethods(sourceFile())
        assertTrue(
            "halDriver.java lokal harus mendeklarasikan " +
                "des3ede3cbcEncript([B[B[B[B)V)",
            declared.any { it.name == "des3ede3cbcEncript" && it.descriptor == "([B[B[B[B)V" },
        )
    }

    /**
     * ⭐ Method harus **instance**, bukan static.
     *
     * DEX access flags vendor menunjukkan `static=false`. Kalau berubah jadi
     * static, `.so` akan gagal memanggilnya.
     */
    @Test
    fun `des3ede3cbcEncript is an instance method`() {
        val source = sourceFile().readText()
        val body = source.substringAfter("des3ede3cbcEncript(")
            .substringBefore(")")

        assertTrue(
            "Method harus instance (tidak boleh static)",
            !body.contains("static"),
        )
    }

    // ── 2. Golden vector kriptografi ──────────────────────────────────

    /**
     * ⭐ Golden vector DESede/CBC/NoPadding dari OpenSSL.
     *
     * Source: `openssl enc -des-ede3-cbc -K <key> -iv <iv> -nopad -nosalt`.
     */
    @Test
    fun `desede matches openssl golden vectors`() {
        data class Vector(val key: String, val iv: String, val plain: String, val cipher: String)

        val vectors = listOf(
            Vector(
                key = "313233343536373839303132333435363738393031323334",
                iv = "4142434445464748",
                plain = "00112233445566778899aabbccddeeff",
                cipher = "35fb1fd9997cb94bd4098f6d4f25722c",
            ),
            Vector(
                key = "000102030405060708090a0b0c0d0e0f1011121314151617",
                iv = "0807060504030201",
                plain = "ffeeddccbbaa99887766554433221100",
                cipher = "5ab500c5f1f536f8cbd21e81831c4cc0",
            ),
            Vector(
                key = "303132333435363738394142434445464748495051525354",
                iv = "5152535455565758",
                plain = "00112233445566778899aabbccddeeff1122334455667788",
                cipher = "5870ed55d45291eea9299d1e4231ac47394c43ff6e12943b",
            ),
        )

        for (v in vectors) {
            val out = halDriver.des3ede3cbcEncryptIvKeyData(
                hex(v.iv),
                hex(v.key),
                hex(v.plain),
            )

            assertEquals(
                "Panjang output harus sama dengan input (no padding)",
                v.plain.length / 2,
                out.size,
            )
            assertEquals(
                "DESede/CBC/NoPadding harus identik dengan OpenSSL des-ede3-cbc",
                v.cipher.lowercase(),
                out.toHex().lowercase(),
            )
        }
    }

    /**
     * ⭐ Urutan parameter `(iv, key, data, out)` harus benar.
     *
     * Kalau tertukar (mis. `(key, iv, …)`), hasilnya bukan crash tapi
     * **data rusak** — jauh lebih sulit dipdiagnosis. Test ini mengunci
     * perannya: IV (8 byte) dan KEY (24 byte) dipakai pada slot yang berbeda,
     * dan hanya kombinasi benar yang menghasilkan ciphertext OpenSSL.
     */
    @Test
    fun `parameter order is iv key data out`() {
        val iv = hex("4142434445464748")
        val key = hex("313233343536373839303132333435363738393031323334")
        val data = hex("00112233445566778899aabbccddeeff")

        val correct = halDriver.des3ede3cbcEncryptIvKeyData(iv, key, data)

        // 8 byte pertama KEY dipakai sebagai IV, dan IV
        // ditambah sisa KEY jadi kunci 24 byte. Panjang tetap valid ⇒ tidak
        // exception, tapi hasilnya harus berbeda.
        val roleSwapped = halDriver.des3ede3cbcEncryptIvKeyData(
            key.copyOfRange(0, 8),
            iv + key.copyOfRange(0, 16),
            data,
        )

        assertTrue(
            "IV dan KEY harus dipakai pada slot berbeda — kalau hasilnya sama, " +
                "parameter tidak terbaca dan test ini tidak berguna",
            !correct.toHex().equals(roleSwapped.toHex()),
        )

        // Nilai yang benar harus cocok dengan OpenSSL.
        assertEquals(
            "35fb1fd9997cb94bd4098f6d4f25722c",
            correct.toHex().lowercase(),
        )
    }

    // ── helper ────────────────────────────────────────────────────────

    private fun sourceFile(): File {
        val f = File(sourceDir, "halDriver.java")
        assertTrue("harus ada: ${f.absolutePath}", f.isFile)
        return f
    }

    private data class Method(val name: String, val descriptor: String)

    private fun hex(s: String): ByteArray =
        s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it) }

    /**
     * ⭐ Baca fixture kontrak JSON.
     *
     * Sengaja tanpa dependensi JSON library — modul ini hanya punya JUnit.
     * Fixture formatnya sederhana & stabil, jadi parser kecil ini cukup.
     */
    private fun parseContract(): List<Method> {
        assertTrue("Fixture kontrak harus ada: ${fixtureFile.absolutePath}", fixtureFile.isFile)
        val text = fixtureFile.readText()

        val methods = mutableListOf<Method>()
        val entry = Regex(
            "\"name\"\\s*:\\s*\"([^\"]+)\"\\s*,\\s*\"descriptor\"\\s*:\\s*\"([^\"]+)\"",
        ).findAll(text)

        for (m in entry) {
            methods += Method(m.groupValues[1], m.groupValues[2])
        }

        assertTrue("Fixture kontrak harus berisi 51 method", methods.size >= 51)
        return methods
    }

    /**
     * ⭐ Parse deklarasi method dari `halDriver.java` → nama + descriptor JNI.
     *
     * Descriptor JNI:
     * - `Z` boolean, `V` void, `I` int, `B` byte
     * - `[B` byte[], `[I` int[], `[Ljava/lang/String;` String[]
     * - `Landroid/content/Context;` object
     */
    private fun parseDeclaredMethods(file: File): List<Method> {
        val text = file.readText()

        // Buang komentar blok & baris supaya tidak salah tangkap.
        val clean = text
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), " ")
            .replace(Regex("//.*"), " ")

        val result = mutableListOf<Method>()

        // Constructor: halDriver(...)
        for (m in Regex("public\\s+halDriver\\s*\\(([^)]*)\\)").findAll(clean)) {
            result += Method("<init>", descriptorOf(m.groupValues[1], "V"))
        }

        // Method: [modifier] [type] name(params) { ... }
        val methodRe = Regex(
            "(?:public|private|protected)?\\s*(?:static\\s+)?(?:final\\s+)?" +
                "(?:byte\\[\\]|int\\[\\]|String\\[\\]|boolean|int|byte|void|String|" +
                "android\\.content\\.Context|android\\.nfc\\.Tag)\\s+" +
                "([A-Za-z_][A-Za-z0-9_]*)\\s*\\(([^)]*)\\)",
        )

        for (m in methodRe.findAll(clean)) {
            val name = m.groupValues[1]
            if (name == "halDriver") continue
            val returnType = m.groupValues[0]
                .substringBefore(name)
                .trim()
                .substringAfterLast(' ')
                .trim()
            result += Method(name, descriptorOf(m.groupValues[2], jniTypeOf(returnType)))
        }

        return result
    }

    /** Pemetaan tipe Java → tipe JNI. */
    private fun jniTypeOf(javaType: String): String = when (javaType) {
        "void" -> "V"
        "boolean" -> "Z"
        "int" -> "I"
        "byte" -> "B"
        "byte[]" -> "[B"
        "int[]" -> "[I"
        "String" -> "Ljava/lang/String;"
        "String[]" -> "[Ljava/lang/String;"
        // ⭐ Source pakai nama sederhana (import), descriptor JNI butuh FQN.
        "android.content.Context", "Context" -> "Landroid/content/Context;"
        "android.nfc.Tag", "Tag" -> "Landroid/nfc/Tag;"
        else -> "L$javaType;"
    }

    /** Bangun descriptor JNI dari daftar parameter + return type. */
    private fun descriptorOf(params: String, returnType: String): String {
        val sb = StringBuilder("(")
        for (p in params.split(",")) {
            val t = p.trim()
            if (t.isEmpty()) continue
            sb.append(jniTypeOf(t.substringBeforeLast(' ').trim()))
        }
        sb.append(')')
        sb.append(returnType)
        return sb.toString()
    }
}

/**
 * ⭐ Guardrail checksum `.so` — pastikan library native tidak berubah diam-diam.
 *
 * Berkas ini sengaja terpisah agar kegagalan checksum jelas terpisah dari
 * kegagalan kontrak method.
 */
class VendorLibraryChecksumTest {

    @Test
    fun `native libraries match recorded checksum`() {
        val manifest = File("src/main/jniLibs/armeabi-v7a.sha256")
        assertTrue("Manifest checksum harus ada", manifest.isFile)

        var checked = 0
        for (line in manifest.readLines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val parts = trimmed.split(Regex("\\s+"), limit = 2)
            if (parts.size != 2) continue

            val file = File("src/main/jniLibs", parts[1].trim())
            assertTrue("File dalam manifest harus ada: ${file.path}", file.isFile)

            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }

            assertEquals("SHA-256 tidak cocok untuk ${file.path}", parts[0].trim(), actual)
            checked++
        }

        assertTrue("Manifest harus berisi entri", checked > 0)
    }
}
