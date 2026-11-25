package id.mdd.ticketing.shared.api

import id.mdd.ticketing.shared.card.CardException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ⭐ Regression test T-7 — kode error device HARUS sama dengan vendor & server.
 *
 * Temuan (25 Nov 2026): `TicketingCode.kt` (Kotlin) memakai
 * `ERROR_HOST_VALIDATION_FAILED = 2049` & `ERROR_INSUFFICIENT_FUND = 4106`,
 * sedangkan:
 *  - vendor `id.mdd.mifare_mdd_lib.model.TicketingCode` → `1025` & `4099`
 *  - server PHP `App\Support\Prepaid\TicketingCode` → `1025` & `4099`
 *
 * ⚠️ `2049` = `InputDeviceCompat.SOURCE_GAMEPAD`
 * ⚠️ `4106` = `FragmentTransaction.TRANSIT_FRAGMENT_FADE`
 * ⇒ keduanya **konstanta Android**, bukan kode ticketing.
 *
 * 💥 Akibat: device mengirim `4106` → server tidak mengenali `ERROR_INSUFFICIENT_FUND`
 * → operator melihat **"Unknown error"**, bukan "saldo tidak cukup".
 * ⇒ WAJIB patched sebelum trial hardware.
 */
class TicketingCodeRegressionTest {

    @Test
    fun `T-7 host validation failed matches vendor code 1025`() {
        assertEquals(
            "ERROR_HOST_VALIDATION_FAILED harus 1025 (vendor + PHP), bukan 2049",
            1025,
            TicketingCode.ERROR_HOST_VALIDATION_FAILED,
        )
    }

    @Test
    fun `T-7 insufficient fund matches vendor code 4099`() {
        assertEquals(
            "ERROR_INSUFFICIENT_FUND harus 4099 (vendor + PHP), bukan 4106",
            4099,
            TicketingCode.ERROR_INSUFFICIENT_FUND,
        )
    }

    /**
     * CardException harus memakai kode yang SAMA dengan `TicketingCode` —
     * kalau tidak, error "saldo kurang" yang dikirim ke server jadi tak dikenali.
     */
    @Test
    fun `T-7 CardException insufficient fund uses the same code as TicketingCode`() {
        val ex = CardException.insufficientFund("Saldo 1000 tidak cukup untuk 5000")

        assertEquals(
            "CardException.INSUFFICIENT_FUND harus sama dengan TicketingCode.ERROR_INSUFFICIENT_FUND",
            TicketingCode.ERROR_INSUFFICIENT_FUND,
            ex.ticketingCode,
        )
    }

    /**
     * ⭐ Guard: kode error TIDAK boleh sama dengan konstanta Android
     * (`SOURCE_GAMEPAD` = 2049, `TRANSIT_FRAGMENT_FADE` = 4106).
     *
     * Guard ini membaca KODE (bukan komentar) supaya regresi tidak bisa
     * "lolos" hanya karena dokumentasinya sudah benar.
     */
    @Test
    fun `T-7 no ticketing code collides with android constants`() {
        val androidConstants = setOf(
            2049, // InputDeviceCompat.SOURCE_GAMEPAD
            4106, // FragmentTransaction.TRANSIT_FRAGMENT_FADE
        )

        val source = File("src/main/java/id/mdd/ticketing/shared/api/TicketingCode.kt")
        assertTrue("File TicketingCode.kt harus ada: ${source.absolutePath}", source.exists())

        val codeLines = source.readLines()
            .map { it.substringBefore("//") }
            .filter { it.contains("const val") }

        val collisions = codeLines.filter { line ->
            androidConstants.any { android ->
                Regex("""=\s*$android\b""").containsMatchIn(line)
            }
        }

        assertTrue(
            "Kode ticketing tidak boleh memakai konstanta Android (2049/4106): ${collisions}",
            collisions.isEmpty(),
        )
    }

    /**
     * Kode yang dipakai device harus **dikenali server**. Server memetakan
     * `response.code` ke kode ticketing — kode yang tak dikenal menjadi
     * "Unknown error" untuk operator.
     */
    @Test
    fun `T-7 device codes are covered by the message map`() {
        val known = setOf(
            TicketingCode.ERROR_INVALID_CARD,
            TicketingCode.ERROR_CARD_INFO,
            TicketingCode.ERROR_GET_TICKET_LIST,
            TicketingCode.ERROR_GET_TICKET_QUOTA,
            TicketingCode.ERROR_GET_REG_DB,
            TicketingCode.ERROR_POST_PERSO,
            TicketingCode.ERROR_GET_CARD_TYPE,
            TicketingCode.ERROR_TOPUP_TICKET,
            TicketingCode.ERROR_TOPUP_BALANCE,
            TicketingCode.ERROR_REDEEM_TICKET,
            TicketingCode.ERROR_DEDUCT_BALANCE,
            TicketingCode.ERROR_REFUND_CARD,
            TicketingCode.ERROR_REFUND_DEPOSIT_BALANCE_CARD,
            TicketingCode.ERROR_MULTIBINDING,
            TicketingCode.ERROR_VOID_BALANCE,
            TicketingCode.ERROR_HOST_VALIDATION_FAILED,
            TicketingCode.ERROR_CARD_NOT_FOUND,
            TicketingCode.ERROR_UNKNOWN,
            TicketingCode.ERROR_INSUFFICIENT_FUND,
            TicketingCode.ERROR_INSUFFICIENT_FUND1,
            TicketingCode.ERROR_CARD_EXPIRED,
            TicketingCode.ERROR_TICKET_NOT_FOUND,
            TicketingCode.ERROR_TICKET_EXPIRED,
            TicketingCode.ERROR_HOST_VALIDATION,
            TicketingCode.ERROR_DAILY_VALIDATION,
            TicketingCode.ERROR_CRC_ERROR,
        )

        // Kode baru yang device kirim harus punya pesan (bukan "Unknown error").
        listOf(
            TicketingCode.ERROR_HOST_VALIDATION_FAILED,
            TicketingCode.ERROR_INSUFFICIENT_FUND,
        ).forEach { code ->
            assertNotEquals(
                "Kode $code harus punya pesan khusus, bukan Unknown error",
                TicketingCode.ERROR_UNKNOWN,
                code,
            )
            assertTrue(
                "Kode $code harus punya pesan di map",
                TicketingCode.message(code) != "Unknown error",
            )
        }

        assertTrue("Harus ada kode yang dicek", known.isNotEmpty())
    }
}
