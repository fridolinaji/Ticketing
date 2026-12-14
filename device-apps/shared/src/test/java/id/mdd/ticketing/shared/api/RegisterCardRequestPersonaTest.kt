package id.mdd.ticketing.shared.api

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST KONTRAK DTO REGISTRASI KARTU (T3.5, 14 Des 2026).
 *
 * ⭐ Kenapa load-bearing: backend `CardRegistrationService::register()` menyimpan
 * `reg_db` / `card_type` / `card_expirity`, dan `TopupService::assertUsable()`
 * **hanya** memproteksi expiry kalau `card_expirity` terisi. Kalau field ini
 * tidak terkirim, proteksi expiry di server **tidak aktif** ⇒ kartu kedaluwarsa
 * masih bisa di-top-up.
 *
 * ⭐️ Test ini mengunci:
 *  1. ketiga field persona **benar-benar** ada di JSON (nama field server),
 *  2. request lama (tanpa persona) **tetap kompatibel** (default kosong),
 *  3. `card_type` boleh null ⇒ tidak dikirim ⇒ server tidak mengarang tipe.
 */
class RegisterCardRequestPersonaTest {

    private val json = Json { encodeDefaults = false; explicitNulls = false }

    @Test
    fun `request registrasi mengirim reg_db card_type dan card_expirity`() {
        val req = RegisterCardRequest(
            tid = "TID-1",
            cardUid = "54082C39",
            cardNumber = "54082C39",
            regDb = "1797235178000000",
            cardType = 3,
            cardExpirity = "2027-12-14",
        )

        val body = json.encodeToString(RegisterCardRequest.serializer(), req)

        // ⭐ Nama field HARUS sama dengan yang dibaca backend
        //    (`CardRegistrationService::register` → self::field($p, 'reg_db') …).
        assertTrue("body harus memuat reg_db: $body", body.contains("\"reg_db\""))
        assertTrue("body harus memuat card_type: $body", body.contains("\"card_type\""))
        assertTrue("body harus memuat card_expirity: $body", body.contains("\"card_expirity\""))

        assertTrue("nilai reg_db harus terkirim", body.contains("1797235178000000"))
        assertTrue("nilai card_type harus terkirim", body.contains("3"))
        assertTrue("nilai card_expirity harus terkirim (format Y-m-d)", body.contains("2027-12-14"))
    }

    @Test
    fun `request lama tanpa persona tetap kompatibel`() {
        val req = RegisterCardRequest(tid = "TID-1", cardUid = "54082C39")

        val body = json.encodeToString(RegisterCardRequest.serializer(), req)

        // ⭐ Field persona default kosong ⇒ TIDAK boleh muncul sebagai null/"" —
        //    supaya request lama tidak berubah bentuknya.
        assertFalse("reg_db kosong tidak boleh dikirim", body.contains("\"reg_db\""))
        assertFalse("card_type null tidak boleh dikirim", body.contains("\"card_type\""))
        assertFalse("card_expirity kosong tidak boleh dikirim", body.contains("\"card_expirity\""))

        // Field lama tetap ada.
        assertTrue(body.contains("\"card_uid\""))
        assertTrue(body.contains("\"tid\""))
    }

    @Test
    fun `card_type null berarti server tidak diberi tipe - bukan nilai tebakan`() {
        val req = RegisterCardRequest(
            tid = "TID-1",
            cardUid = "54082C39",
            regDb = "1797235178000000",
            cardType = null,
            cardExpirity = "2027-12-14",
        )

        val body = json.encodeToString(RegisterCardRequest.serializer(), req)

        assertFalse("card_type null tidak boleh dikirim", body.contains("\"card_type\""))
        assertTrue("field persona lain tetap terkirim", body.contains("\"reg_db\""))
        assertTrue(body.contains("\"card_expirity\""))
    }
}
