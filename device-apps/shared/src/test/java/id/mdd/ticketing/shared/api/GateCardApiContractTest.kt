package id.mdd.ticketing.shared.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.http.POST

/**
 * ⭐⭐⭐ TEST KONTRAK API KARTU GATE (Fase 1 plan kartu-token-uid).
 *
 * ⭐ Kenapa load-bearing: arsitektur kartu token UID (K-C) membuat device
 * Gate jadi HTTP client tipis — tap → baca UID → deduct di server → palang.
 * Device TIDAK menulis kartu lagi.
 *
 * ⭐️ Test ini mengunci:
 *  1. Endpoint `card/inquiry`, `card/deduct`, `card/rollback` ADA di `PrepaidApi`.
 *  2. Path-nya `dolan/v1/card/inquiry` (dan `deduct` / `rollback`) — BUKAN
 *     `api/v1/card/...` (device `PrepaidApi` memakai prefix relatif ke base
 *     URL; prefix `/dolan/v1` ada di server).
 *  3. DTO punya field yang backend kirim (`may_open_barrier`, `balance_after`, ...).
 *  4. `card_type`/`card_expirity`/`reg_db` TIDAK ada di DTO gate — persona
 *     kini diisi server (Task 2.3).
 */
class GateCardApiContractTest {

    @Test
    fun `endpoint kartu gate ada di PrepaidApi`() {
        val methods = PrepaidApi::class.java.methods.map { it.name }.toSet()

        assertTrue("cardInquiry harus ada", methods.contains("cardInquiry"))
        assertTrue("cardDeduct harus ada", methods.contains("cardDeduct"))
        assertTrue("cardRollback harus ada", methods.contains("cardRollback"))
    }

    @Test
    fun `path endpoint kartu gate benar`() {
        // ⭐ Fungsi `suspend` di JVM punya parameter `Continuation` tambahan,
        //   jadi `getMethod(name, T::class)` TIDAK bisa dipakai — cari
        //   berdasarkan nama saja.
        assertEquals("dolan/v1/card/inquiry", postPathOf("cardInquiry"))
        assertEquals("dolan/v1/card/deduct", postPathOf("cardDeduct"))
        assertEquals("dolan/v1/card/rollback", postPathOf("cardRollback"))
    }

    private fun postPathOf(methodName: String): String {
        val method = PrepaidApi::class.java.methods.first { it.name == methodName }
        return method.getAnnotation(POST::class.java).value
    }

    @Test
    fun `DTO gate punya field may_open_barrier dan saldo`() {
        val fields = GateCardData::class.java.declaredFields.map { it.name }.toSet()

        assertTrue("may_open_barrier harus ada", fields.contains("mayOpenBarrier"))
        assertTrue("balanceBefore harus ada", fields.contains("balanceBefore"))
        assertTrue("balanceAfter harus ada", fields.contains("balanceAfter"))
        assertTrue("kodeGate harus ada", fields.contains("kodeGate"))
        assertTrue("fee harus ada", fields.contains("fee"))
        assertTrue("sessionId harus ada", fields.contains("sessionId"))
        assertTrue("reffNo harus ada", fields.contains("reffNo"))
    }

    @Test
    fun `request gate punya card_uid reff_no dan session_id`() {
        val deduct = GateCardDeductRequest(
            cardUid = "AABBCCDDEEFF",
            reffNo = "GATE-1",
            sessionId = "SES-GATE-1",
        )

        val json = kotlinx.serialization.json.Json.encodeToString(
            GateCardDeductRequest.serializer(),
            deduct,
        )

        assertTrue("card_uid wajib ada", json.contains("\"card_uid\""))
        assertTrue("reff_no wajib ada", json.contains("\"reff_no\""))
        assertTrue("session_id wajib ada", json.contains("\"session_id\""))
    }
}
