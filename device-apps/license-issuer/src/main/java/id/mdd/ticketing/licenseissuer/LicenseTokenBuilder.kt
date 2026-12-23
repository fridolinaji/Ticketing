package id.mdd.ticketing.licenseissuer

import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/**
 * Membangun kode aktivasi lisensi.
 *
 * ⭐ Format WAJIB sama dengan `LicenseSigner` di backend:
 *   `LIC1.<base64url(payload)>.<base64url(signature)>`
 *
 * Tanda tangan = RSA-SHA256 atas BYTE PAYLOAD MENTAH.
 * `SHA256withRSA` di Java memakai PKCS#1 v1.5 - sama seperti `openssl_sign(...,'sha256')`
 * di PHP, dan keduanya deterministik untuk data + key yang sama.
 */
class LicenseTokenBuilder(privateKeyPem: String) {

    private val privateKey: PrivateKey = parsePrivateKey(privateKeyPem)

    /** Kode lengkap siap tempel di panel admin server klien. */
    fun build(payload: LicensePayload): String {
        val raw = payload.toJson().toByteArray(Charsets.UTF_8)
        val signature = sign(raw)
        return "$PREFIX.${b64u(raw)}.${b64u(signature)}"
    }

    private fun sign(data: ByteArray): ByteArray {
        val signer = Signature.getInstance(SIGNATURE_ALGORITHM)
        signer.initSign(privateKey)
        signer.update(data)
        return signer.sign()
    }

    companion object {
        const val PREFIX = "LIC1"
        private const val SIGNATURE_ALGORITHM = "SHA256withRSA"
        private const val PEM_HEADER = "-----BEGIN PRIVATE KEY-----"
        private const val PEM_FOOTER = "-----END PRIVATE KEY-----"

        /**
         * base64url tanpa padding - identik dengan PHP:
         * `rtrim(strtr(base64_encode($r, '+/', '-_'), '=')`
         */
        fun b64u(data: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(data)

        /** Parser PEM PKCS#8 (format private key penerbit). */
        fun parsePrivateKey(pem: String): PrivateKey {
            if (!pem.contains(PEM_HEADER) || !pem.contains(PEM_FOOTER)) {
                throw InvalidKeyFileException(
                    "Berkas ini bukan private key PEM yang valid. Pastikan format PKCS#8 (-----BEGIN PRIVATE KEY-----)."
                )
            }
            val body = pem.substringAfter(PEM_HEADER).substringBefore(PEM_FOOTER).filterNot { it.isWhitespace() }
            val der = try {
                Base64.getDecoder().decode(body)
            } catch (e: IllegalArgumentException) {
                throw InvalidKeyFileException("Isi private key rusak - tidak bisa dibaca.")
            }
            return try {
                KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(der))
            } catch (e: Exception) {
                throw InvalidKeyFileException("Private key tidak bisa dipakai. Pastikan format PKCS#8.")
            }
        }
    }
}
