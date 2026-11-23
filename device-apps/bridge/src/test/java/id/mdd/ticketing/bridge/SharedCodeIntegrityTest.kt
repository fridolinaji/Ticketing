package id.mdd.ticketing.bridge

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * ⭐ F6.10 — **GUARDRAIL**: kode yang sudah terverifikasi tidak boleh berubah
 * tanpa SADARIAN eksplisit.
 *
 * Berkas berikut **sudah diverifikasi** (teruji & dipakai logika kartu asli):
 *  - `shared/card/…` — logika kartu (value block, MAC/CRC, counter, read-after-write)
 *  - `shared/crypto/TripleDes.kt` — 3DES (kontrak wire ke device)
 *  - `gate/hardware/GateBarrierProtocol.kt` — protokol gerbang
 *
 * ⭐ Bridge **memakai ulang** berkas-berkas itu (tidak menulis ulang). Kalau
 *   salah satunya berubah, test ini gagal → perubahan harus ditinjau &
 *   di consciously diperbarui (checksum ikut diperbarui saat itu).
 */
class SharedCodeIntegrityTest {

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun deviceAppsRoot(): File {
        // Working directory test Gradle = folder modul `bridge`.
        val candidates = listOf(File("../"), File("../../"), File("."))

        return candidates.firstOrNull { File(it, "shared/src/main/java").isDirectory }
            ?: error("Tidak menemukan root device-apps dari ${File(".").absolutePath}")
    }

    @Test
    fun `berkas terverifikasi tidak berubah`() {
        val root = deviceAppsRoot()

        val expected = mapOf(
            "shared/src/main/java/id/mdd/ticketing/shared/card/CardKeys.kt" to
                "522056ac656f6f91c2ccb1e6c49fc77d15be065ac6865e61bc5913297325a59e",
            "shared/src/main/java/id/mdd/ticketing/shared/card/CardReader.kt" to
                "68005b56cba9db18e9dc764d49fb4943ba79aca1199816eed842f045076c7dfa",
            "shared/src/main/java/id/mdd/ticketing/shared/card/MifareCardSession.kt" to
                "b585b0bf0200e0093c5a76e7e4e61ad58d2fac28ee4362b8359a20e2d1183e49",
            "shared/src/main/java/id/mdd/ticketing/shared/card/MifareLayout.kt" to
                "a5a1b31e6e22307531ef1b007382653f4a4fd3c16fc79c3df952bd115db4d27b",
            "shared/src/main/java/id/mdd/ticketing/shared/card/ValueBlock.kt" to
                "e931f38c68272ee2886e3c7afc328aea9691a071873e11ad26c9a0376a317e16",
            "shared/src/main/java/id/mdd/ticketing/shared/card/ValueBlockCrc.kt" to
                "a03462a362d97beed29cba93950b2804fe6cc2c812578113fad98de394bfdb30",
            "shared/src/main/java/id/mdd/ticketing/shared/crypto/TripleDes.kt" to
                "bd763f570c5bdf1d19e391c2ef42639c8e81a2920b3e85e56a2efe3059277bc1",
            "shared/src/main/java/id/mdd/ticketing/gate/hardware/GateBarrierProtocol.kt" to
                "8f9d9ee37314ba7bd6603297eb09d6a96724773892ac0c5cbd32ba8c46f318d4",
        )

        val problems = mutableListOf<String>()

        expected.forEach { (relative, checksum) ->
            val file = File(root, relative)

            if (!file.isFile) {
                problems.add("$relative — berkas hilang")
                return@forEach
            }

            val actual = sha256(file)
            if (actual != checksum) {
                problems.add("$relative — checksum berubah (dulu $checksum, sekarang $actual)")
            }
        }

        assertTrue(
            "Berkas terverifikasi berubah:\n" + problems.joinToString("\n"),
            problems.isEmpty(),
        )
    }
}
