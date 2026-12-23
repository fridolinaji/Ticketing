package id.mdd.ticketing.licenseissuer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.RSAPublicKeySpec
import java.util.Base64

/**
 * Ekspor fixture token untuk cross-check dengan PHP.
 *
 * Tujuan: membuktikan bahwa tanda tangan yang dibuat KOTLIN (APK) **sama
 * persis** dengan tanda tangan `openssl_sign()` PHP untuk payload + key yang
 * sama. Metode RSASSA-PKCS1-v1_5 bersifat deterministik, jadi hasilnya
 * harus identik byte per byte.
 *
 * Env:
 *   LICENSE_FIXTURE_OUT   - lokasi file JSON fixture (default build/fixtures/...)
 *   LICENSE_ISSUER_KEY_PATH - private key penerbit asli. Kalau diisi, dipakai
 *                             untuk uji end-to-end; private key TIDAK ditulis ke disk.
 *                             Kalau kosong, dipakai key sekali pakai.
 */
class LicenseTokenFixtureExportTest {

    private fun pasanganKunci(): Pair<String, String> {
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(2048)
        val kp = gen.generateKeyPair()
        return pemPrivate(kp.private.encoded) to pemPublic(kp.public.encoded)
    }

    private fun pemPrivate(der: ByteArray): String =
        "-----BEGIN PRIVATE KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der) +
            "\n-----END PRIVATE KEY-----\n"

    private fun pemPublic(der: ByteArray): String =
        "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der) +
            "\n-----END PUBLIC KEY-----\n"

    /** Public key diturunkan dari private key (RSA CRT) supaya tidak perlu file terpisah. */
    private fun publicPemDariPrivate(pem: String): String {
        val crt = LicenseTokenBuilder.parsePrivateKey(pem) as RSAPrivateCrtKey
        val spec = RSAPublicKeySpec(crt.modulus, crt.publicExponent)
        val pub = KeyFactory.getInstance("RSA").generatePublic(spec)
        return pemPublic(pub.encoded)
    }

    @Test
    fun `ekspor fixture token untuk cross-check PHP`() {
        val keyPath = System.getenv("LICENSE_ISSUER_KEY_PATH")
        val realKey = keyPath != null && File(keyPath).isFile

        val (privatePem, publicPem) = if (realKey) {
            val pem = File(keyPath!!).readText()
            pem to publicPemDariPrivate(pem)
        } else {
            pasanganKunci()
        }

        val payload = LicensePayload(
            merchantId = 1,
            period = "2026-12",
            startsAt = "2026-12-23T00:00:00+07:00",
            notAfter = "2027-01-23T23:59:59+07:00",
            issuedAt = "2026-12-23T10:00:00+07:00",
            codeId = "fixcrosscheck01",
            keyId = "k202601",
        )

        val builder = LicenseTokenBuilder(privatePem)
        val kode = builder.build(payload)
        val bagian = kode.split(".")
        val payloadJson = payload.toJson()
        val signature = String(Base64.getUrlDecoder().decode(bagian[2]), Charsets.ISO_8859_1)

        // sanity: payload yang ditandatangani = byte payload yang di-decode dari kode
        assertEquals(payloadJson, String(Base64.getUrlDecoder().decode(bagian[1]), Charsets.UTF_8))

        val out = File(System.getenv("LICENSE_FIXTURE_OUT") ?: "build/fixtures/license-token-fixture.json")
        out.parentFile?.mkdirs()

        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"payload_json\": \"").append(jsonEscape(payloadJson)).append("\",\n")
        sb.append("  \"signature_b64url\": \"").append(jsonEscape(bagian[2])).append("\",\n")
        sb.append("  \"signature_raw_b64\": \"").append(jsonEscape(Base64.getEncoder().encodeToString(signature.toByteArray(Charsets.ISO_8859_1)))).append("\",\n")
        sb.append("  \"code\": \"").append(jsonEscape(kode)).append("\",\n")
        sb.append("  \"public_key_pem\": \"").append(jsonEscape(publicPem)).append("\",\n")
        if (!realKey) {
            // Key sekali pakai boleh ikut ditulis di fixture - tidak rahasia.
            sb.append("  \"private_key_pem\": \"").append(jsonEscape(privatePem)).append("\",\n")
        }
        sb.append("  \"used_real_issuer_key\": ").append(if (realKey) "true" else "false").append("\n")
        sb.append("}\n")
        out.writeText(sb.toString())

        assertTrue("fixture harus ditulis", out.isFile && out.length() > 0)
        println("FIXTURE|" + out.absolutePath + "|real_key=" + realKey)
    }

    private fun jsonEscape(v: String): String {
        val sb = StringBuilder()
        for (ch in v) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch < ' ') sb.append(String.format("\\u%04x", ch.code)) else sb.append(ch)
            }
        }
        return sb.toString()
    }
}
