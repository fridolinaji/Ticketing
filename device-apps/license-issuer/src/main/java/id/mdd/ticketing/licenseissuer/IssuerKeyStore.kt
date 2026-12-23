package id.mdd.ticketing.licenseissuer

import java.io.File
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Passphrase salah, atau berkas kunci rusak. */
class InvalidPassphraseException(message: String) : Exception(message)

/** Berkas yang dipilih bukan private key PEM yang bisa dipakai. */
class InvalidKeyFileException(message: String) : Exception(message)

/**
 * Penyimpanan kunci penerbit - terenkripsi di perangkat.
 *
 * ⭐ ATURAN: private key TIDAK BOLEH tersimpan polos, dan TIDAK BOLEH ada di
 * dalam APK. Kunci di-install sekali dari berkas .pem yang dipilih pengguna,
 * lalu disimpan di storage privat app (filesDir) terenkripsi AES-256-GCM.
 *
 * Format blob:
 *   MAGIC(8) | keyIdLen(1) | keyId | salt(16) | iv(12) | ciphertext+tag
 */
class IssuerKeyStore(private val filesDir: File) {

    private val random = SecureRandom()

    private val keyFile: File
        get() = File(filesDir, FILE_NAME)

    fun isInstalled(): Boolean = keyFile.exists()

    /** key_id kunci yang terpasang (contoh: `k202601`), atau null. */
    fun installedKeyId(): String? {
        val blob = readBlob() ?: return null
        return String(blob.keyId, Charsets.UTF_8)
    }

    /**
     * Pasang kunci penerbit.
     *
     * @throws InvalidKeyFileException kalau PEM tidak valid / bukan private key
     */
    fun install(pem: String, passphrase: CharArray, keyId: String) {
        if (!pem.contains("-----BEGIN PRIVATE KEY-----")) {
            throw InvalidKeyFileException(
                "Berkas ini bukan private key PEM yang valid. Pilih berkas issuer-private-*.pem."
            )
        }
        if (passphrase.size < MIN_PASSPHRASE) {
            throw InvalidPassphraseException("Passphrase minimal $MIN_PASSPHRASE karakter.")
        }
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { random.nextBytes(it) }
        val keyBytes = deriveKey(passphrase, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(keyId.toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(pem.toByteArray(Charsets.UTF_8))

        val idBytes = keyId.toByteArray(Charsets.UTF_8)
        val out = java.io.ByteArrayOutputStream()
        out.write(MAGIC)
        out.write(idBytes.size)
        out.write(idBytes)
        out.write(salt)
        out.write(iv)
        out.write(encrypted)

        filesDir.mkdirs()
        keyFile.writeBytes(out.toByteArray())
    }

    /**
     * Baca private key yang terpasang.
     *
     * @throws InvalidPassphraseException kalau passphrase salah / belum terpasang
     */
    fun loadPem(passphrase: CharArray): String {
        val blob = readBlob() ?: throw InvalidPassphraseException(
            "Kunci penerbit belum terpasang. Pilih berkas .pem lalu pasang."
        )
        val keyBytes = deriveKey(passphrase, blob.salt)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(128, blob.iv)
            )
            cipher.updateAAD(blob.keyId)
            String(cipher.doFinal(blob.cipherText), Charsets.UTF_8)
        } catch (e: AEADBadTagException) {
            throw InvalidPassphraseException("Passphrase salah atau berkas kunci rusak.")
        } catch (e: InvalidPassphraseException) {
            throw e
        } catch (e: Exception) {
            throw InvalidPassphraseException("Passphrase salah atau berkas kunci rusak.")
        }
    }

    /** Hapus kunci dari perangkat. */
    fun remove() {
        if (keyFile.exists()) keyFile.delete()
    }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, ITERATIONS, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return factory.generateSecret(spec).encoded
    }

    private fun readBlob(): Blob? {
        if (!keyFile.exists()) return null
        val bytes = keyFile.readBytes()
        if (bytes.size < MAGIC.size + 1) return null
        for (i in MAGIC.indices) {
            if (bytes[i] != MAGIC[i]) return null
        }
        var pos = MAGIC.size
        val idLen = bytes[pos].toInt() and 0xFF
        pos += 1
        if (bytes.size < pos + idLen + SALT_LEN + IV_LEN) return null
        val keyId = bytes.copyOfRange(pos, pos + idLen); pos += idLen
        val salt = bytes.copyOfRange(pos, pos + SALT_LEN); pos += SALT_LEN
        val iv = bytes.copyOfRange(pos, pos + IV_LEN); pos += IV_LEN
        val cipherText = bytes.copyOfRange(pos, bytes.size)
        return Blob(keyId, salt, iv, cipherText)
    }

    private data class Blob(
        val keyId: ByteArray,
        val salt: ByteArray,
        val iv: ByteArray,
        val cipherText: ByteArray,
    )

    companion object {
        const val FILE_NAME = "issuer-key.bin"
        const val MIN_PASSPHRASE = 8
        private const val ITERATIONS = 200_000
        private const val KEY_BITS = 256
        private const val SALT_LEN = 16
        private const val IV_LEN = 12
        private val MAGIC = "LICKEY01".toByteArray(Charsets.US_ASCII)
    }
}
