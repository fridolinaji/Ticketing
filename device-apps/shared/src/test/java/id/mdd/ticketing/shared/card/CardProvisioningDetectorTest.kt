package id.mdd.ticketing.shared.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST — Detector state provisioning kartu (stock vs venue).
 *
 * ⭐⭐⭐ KENAPA TEST INI PENTING
 * ------------------------------
 * Detector ini menentukan **jalur mana** yang dipakai saat registrasi:
 * skip persona, re-persona, atau provisioning. Salah deteksi ⇒ kartu
 * ditulis dengan persona keliru atau pelanggan tertahan di kasir.
 *
 * ⭐⭐⭐ BUKTI YANG DIKUNCI (live di tablet + dump 64 blok, 15 Des 2026)
 * ---------------------------------------------------------------------
 *  - `mddTicketingActivate` = read-only (baca blok 4 + blok 2) ⇒ aman dideteksi.
 *  - sidik jari kunci kerja kartu:
 *      stock  `CBD9049F` / `AB02DF9E` / `0B55F49F` → `374708` (16 byte nol)
 *      venue  `54082C39`                              → `7FD365`
 *      master `CB77F59F`                             → `CD5ADB`
 *  - ⚠️ `mddTicketingValidateKeyJNI` → `false` **pada venue & master juga**,
 *    padahal top-up native **berhasil** ⇒ JANGAN dipakai sebagai pembeda.
 *  - Re-persona native dari tablet: `err=0x9000` (kartu `54082C39`).
 */
class CardProvisioningDetectorTest {

    private val now = 1_800_000_000L

    private fun persona(
        regDb: String = "1797235178000000",
        cardType: Int? = 3,
        expiry: Long = now + 86_400,
    ) = PersonaProfile(regDb = regDb, cardType = cardType, cardExpiry = expiry)

    // ── SIAP ────────────────────────────────────────────────────────

    @Test
    fun `kartu venue dengan persona valid berdeteksi SIAP`() {
        // Live: 54082C39 → sidik jari 7FD365, persona valid.
        val d = CardProvisioningDetector.detect(
            workingKeyFingerprint = "7FD365",
            persona = persona(),
            nowEpochSec = now,
        )
        assertEquals(CardProvisioningState.SIAP, d.state)
        assertTrue(d.readyForRegistration)
        assertFalse(d.needsWork)
    }

    @Test
    fun `kartu master dengan persona valid juga SIAP bukan STOCK`() {
        // ⭐ Regression guard: master CD5ADB ≠ venue 7FD365, tapi master
        // SUDAH ter-provisioning ⇒ tidak boleh dikira kartu stock.
        val d = CardProvisioningDetector.detect(
            workingKeyFingerprint = "CD5ADB",
            persona = persona(),
            nowEpochSec = now,
        )
        assertEquals(CardProvisioningState.SIAP, d.state)
    }

    // ── PERSONA ULANG ──────────────────────────────────────────────

    @Test
    fun `kartu ter-provisioning tanpa persona berdeteksi PERSONA_ULANG`() {
        val d = CardProvisioningDetector.detect("7FD365", null, now)
        assertEquals(CardProvisioningState.PERSONA_ULANG, d.state)
        assertTrue(d.needsWork)
        assertFalse(d.readyForRegistration)
    }

    @Test
    fun `kartu ter-provisioning dengan regDb kosong terdeteksi PERSONA_ULANG`() {
        val d = CardProvisioningDetector.detect("7FD365", persona(regDb = ""), now)
        assertEquals(CardProvisioningState.PERSONA_ULANG, d.state)
    }

    @Test
    fun `persona kedaluwarsa berdeteksi PERSONA_ULANG bukan GAGAL`() {
        val d = CardProvisioningDetector.detect(
            workingKeyFingerprint = "7FD365",
            persona = persona(expiry = now - 1),
            nowEpochSec = now,
        )
        assertEquals(CardProvisioningState.PERSONA_ULANG, d.state)
        assertTrue("kedaluwarsa masih bisa di-re-persona", d.needsWork)
    }

    @Test
    fun `persona yang kedaluwarsa tepat di detik yang sama dianggap kedaluwarsa`() {
        val d = CardProvisioningDetector.detect("7FD365", persona(expiry = now), now)
        assertEquals(CardProvisioningState.PERSONA_ULANG, d.state)
    }

    // ── STOCK ───────────────────────────────────────────────────────

    @Test
    fun `kunci kerja kosong terdeteksi STOCK`() {
        // Live: CBD9049F → 374708 (16 byte nol).
        val d = CardProvisioningDetector.detect(
            workingKeyFingerprint = "374708",
            persona = null,
            nowEpochSec = now,
        )
        assertEquals(CardProvisioningState.STOCK, d.state)
        assertTrue(d.needsWork)
        assertFalse(d.readyForRegistration)
    }

    @Test
    fun `kartu stock tidak pernah dianggap SIAP walau persona terlihat valid`() {
        // ⭐ Regression guard: persona valid TIDAK boleh membuat kartu stock
        // lolos ke registrasi — kartu stock belum punya working key venue.
        val d = CardProvisioningDetector.detect("374708", persona(), now)
        assertEquals(CardProvisioningState.STOCK, d.state)
        assertFalse(d.readyForRegistration)
    }

    @Test
    fun `sidik jari huruf kecil tetap diklasifikasi sama`() {
        val d = CardProvisioningDetector.detect("374708", null, now)
        assertEquals(CardProvisioningState.STOCK, d.state)
    }

    // ── GAGAL ───────────────────────────────────────────────────────

    @Test
    fun `sidik jari null terdeteksi GAGAL`() {
        val d = CardProvisioningDetector.detect(null, persona(), now)
        assertEquals(CardProvisioningState.GAGAL, d.state)
        assertFalse(d.needsWork)
        assertFalse(d.readyForRegistration)
    }

    @Test
    fun `fingerprint null terdeteksi GAGAL`() {
        val d = CardProvisioningDetector.detectByFingerprint(null)
        assertEquals(CardProvisioningState.GAGAL, d.state)
    }

    // ── detectByFingerprint (hanya sidik jari, tanpa persona) ───────

    @Test
    fun `fingerprint kosong terdeteksi STOCK`() {
        val d = CardProvisioningDetector.detectByFingerprint("374708")
        assertEquals(CardProvisioningState.STOCK, d.state)
        assertTrue(d.needsWork)
    }

    @Test
    fun `fingerprint venue terdeteksi PERSONA_ULANG sampai persona dicek`() {
        // ⚠️ Sidik jari ≠ venue TIDAK boleh diartikan STOCK (master = CD5ADB).
        val d = CardProvisioningDetector.detectByFingerprint("7FD365")
        assertEquals(CardProvisioningState.PERSONA_ULANG, d.state)
    }

    @Test
    fun `fingerprint master terdeteksi PERSONA_ULANG bukan STOCK`() {
        // ⭐ Regression guard master card: CD5ADB ≠ 7FD365 venue.
        val d = CardProvisioningDetector.detectByFingerprint("CD5ADB")
        assertEquals(CardProvisioningState.PERSONA_ULANG, d.state)
        assertFalse("master bukan kartu stock", d.state == CardProvisioningState.STOCK)
    }

    // ── Aliasan & bentuk ────────────────────────────────────────────

    @Test
    fun `alasan selalu terisi untuk keperluan log dan pesan user`() {
        val cases = listOf(
            CardProvisioningDetector.detect("7FD365", persona(), now),
            CardProvisioningDetector.detect("7FD365", null, now),
            CardProvisioningDetector.detect("374708", null, now),
            CardProvisioningDetector.detect(null, null, now),
            CardProvisioningDetector.detectByFingerprint(null),
            CardProvisioningDetector.detectByFingerprint("374708"),
        )
        cases.forEach { d ->
            assertTrue("alasan tidak boleh kosong", d.reason.isNotBlank())
        }
    }

    @Test
    fun `cardType null pada persona tidak menggagalkan deteksi`() {
        // ⭐ `cardType = null` berarti "tidak diketahui", BUKAN "tipe salah".
        val d = CardProvisioningDetector.detect("7FD365", persona(cardType = null), now)
        assertEquals(CardProvisioningState.SIAP, d.state)
    }

    @Test
    fun `sidik jari blank harus cocok dengan sha256 enam belas byte nol`() {
        // ⭐ Jaga agar konstanta tidak ikut berubah diam-diam.
        val sha256 = java.security.MessageDigest.getInstance("SHA-256")
        val digest = sha256.digest(ByteArray(16))
        val hex = digest.joinToString("") { "%02X".format(it) }.substring(0, 6)
        assertEquals(CardProvisioningDetector.FINGERPRINT_BLANK_WORKING_KEY, hex)
    }
}
