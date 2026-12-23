package id.mdd.ticketing.licenseissuer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.util.Base64

/**
 * Bentuk kode lisensi.
 *
 * ⭐ HARUS SAMA dengan `backend/app/Services/License/LicenseSigner.php`:
 *   - format  : LIC1.<base64url(payload)>.<base64url(signature)>
 *   - base64url: tanpa padding, karakter +/ diganti -_
 *   - payload : JSON compact dengan urutan key TETAP
 *   - tanda tangan: RSA-SHA256 atas BYTE PAYLOAD MENTAH (bukan atas string hex)
 */
class LicenseTokenBuilderTest {

    private fun pasanganKunci(): Pair<String, String> {
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(2048)
        val kp = gen.generateKeyPair()
        val priv = "-----BEGIN PRIVATE KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(kp.private.encoded) +
            "\n-----END PRIVATE KEY-----\n"
        val pub = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(kp.public.encoded) +
            "\n-----END PUBLIC KEY-----\n"
        return priv to pub
    }

    private fun payload() = LicensePayload(
        merchantId = 1,
        period = "2026-12",
        startsAt = "2026-12-23T00:00:00+07:00",
        notAfter = "2027-01-23T23:59:59+07:00",
        issuedAt = "2026-12-23T10:00:00+07:00",
        codeId = "abc123def456",
        keyId = "k202601",
    )

    @Test
    fun `payload json compact dengan urutan key tetap`() {
        val json = payload().toJson()
        assertEquals(
            "{\"v\":1,\"merchant_id\":1,\"period\":\"2026-12\"," +
                "\"starts_at\":\"2026-12-23T00:00:00+07:00\"," +
                "\"not_after\":\"2027-01-23T23:59:59+07:00\"," +
                "\"issued_at\":\"2026-12-23T10:00:00+07:00\"," +
                "\"code_id\":\"abc123def456\"," +
                "\"key_id\":\"k202601\"}",
            json,
        )
    }

    @Test
    fun `payload json valid dan punya semua field wajib server klien`() {
        val json = payload().toJson()
        for (wajib in listOf("\"v\"", "\"merchant_id\"", "\"period\"", "\"starts_at\"", "\"not_after\"", "\"key_id\"")) {
            assertTrue("field wajib hilang: $wajib", json.contains(wajib))
        }
    }

    @Test
    fun `kode berbentuk LIC1 dan dua bagian base64url tanpa padding`() {
        val (priv, _) = pasanganKunci()
        val kode = LicenseTokenBuilder(priv).build(payload())
        val bagian = kode.split(".")
        assertEquals(3, bagian.size)
        assertEquals("LIC1", bagian[0])
        assertTrue(bagian[1].isNotEmpty())
        assertTrue(bagian[2].isNotEmpty())
        for (b in bagian.drop(1)) {
            assertTrue("karakter bukan base64url: $b", b.matches(Regex("^[A-Za-z0-9_-]+$")))
            assertFalse("base64url tidak boleh punya padding", b.contains("="))
        }
    }

    @Test
    fun `bagian pertama decode ke payload mentah yang ditandatangani`() {
        val (priv, _) = pasanganKunci()
        val kode = LicenseTokenBuilder(priv).build(payload())
        val raw = Base64.getUrlDecoder().decode(kode.split(".")[1])
        assertEquals(payload().toJson(), String(raw, Charsets.UTF_8))
    }

    @Test
    fun `tanda tangan panjangnya 256 byte untuk RSA 2048`() {
        val (priv, _) = pasanganKunci()
        val kode = LicenseTokenBuilder(priv).build(payload())
        val sig = Base64.getUrlDecoder().decode(kode.split(".")[2])
        assertEquals(256, sig.size)
    }

    @Test
    fun `berkas private key tidak valid ditolak dengan pesan jelas`() {
        val e = runCatching { LicenseTokenBuilder("bukan pem").build(payload()) }.exceptionOrNull()
        assertTrue("harus gagal", e != null)
    }

    @Test
    fun `kode berbeda untuk payload berbeda`() {
        val (priv, _) = pasanganKunci()
        val b = LicenseTokenBuilder(priv)
        val lain = payload().copy(period = "2027-01")
        assertTrue(b.build(payload()) != b.build(lain))
    }
}
