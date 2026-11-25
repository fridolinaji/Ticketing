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
            // ⭐ Diperbarui 25 Nov 2026 — T-7: `INSUFFICIENT_FUND` 4106 → 4099
            //   (kode vendor + PHP), supaya server mengenali "saldo tidak cukup".
            "shared/src/main/java/id/mdd/ticketing/shared/card/CardReader.kt" to
                "fdf5ce8d28bc0585dc2cab335eb83af932a20549695445b69a9e9021c0a5677c",
            // ⭐ Diperbarui 25 Nov 2026 — T-4: `block` diteruskan ke
            //   `signedWithCounter()` + parameter `block` di readBalance/topUp/deduct.
            "shared/src/main/java/id/mdd/ticketing/shared/card/MifareCardSession.kt" to
                "d067ce6a1e0e5a7739ce5526276c2fe5104d3af87c7eed6947cf90622c94cd8a",
            "shared/src/main/java/id/mdd/ticketing/shared/card/MifareLayout.kt" to
                "a5a1b31e6e22307531ef1b007382653f4a4fd3c16fc79c3df952bd115db4d27b",
            "shared/src/main/java/id/mdd/ticketing/shared/card/ValueBlock.kt" to
                "e931f38c68272ee2886e3c7afc328aea9691a071873e11ad26c9a0376a317e16",
            // ⭐ Diperbarui 25 Nov 2026 — T-5 (crc32Seeded unsigned/Long) +
            //   T-6 (verify constant-time).
            "shared/src/main/java/id/mdd/ticketing/shared/card/ValueBlockCrc.kt" to
                "f3ca1d531354b96da92bedace89bb8e7093c5edef6cdc8179bcdbf08c812687b",
            "shared/src/main/java/id/mdd/ticketing/shared/crypto/TripleDes.kt" to
                "bd763f570c5bdf1d19e391c2ef42639c8e81a2920b3e85e56a2efe3059277bc1",
            "shared/src/main/java/id/mdd/ticketing/gate/hardware/GateBarrierProtocol.kt" to
                "8f9d9ee37314ba7bd6603297eb09d6a96724773892ac0c5cbd32ba8c46f318d4",
            // ⭐ Ditambahkan 25 Nov 2026 — F8.1. `CardService` memuat cek
            //   UID (`assertUidMatches`) yang mencegah top-up/potong kartu
            //   orang lain saat antrean ⇒ wajib tamper-proof.
            "bridge/src/main/java/id/mdd/ticketing/bridge/card/CardService.kt" to
                "4d72e410cf0bf41eba809f90923f40a0f2c811e7da775aa9526cc3913298f1c6",
            // ⭐ Ditambahkan 25 Nov 2026 — F8.1. `CardGateFlow` memuat aturan
            //   "palang hanya boleh dibuka setelah deduct sukses" ⇒ wajib
            //   tamper-proof.
            "gate/src/main/java/id/mdd/ticketing/gate/domain/CardGateFlow.kt" to
                "3e86d3c7761fce8617cab9d9fe2297a22245369542030e7119ce7c4137f02d28",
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
