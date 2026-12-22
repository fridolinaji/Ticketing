package id.mdd.ticketing.shared.device

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.ApiResponse
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ Endpoint claim (P-A) — design doc 22 Des 2026.
 *
 * Device cukup mengirim KODE TERMINAL + KODE PAIRING.
 * `kode_gate` ditentukan server dari mapping — device tak perlu mengetahuinya.
 */
class DeviceClaimTest {

    @Test
    fun `claim memakai kode terminal dan pairing code tanpa kode gate`() = runTest {
        val api = FakeClaimApi(
            ApiEnvelope(
                data = ClaimCredentials(
                    terminalCode = "GTE-01",
                    deviceToken = "T".repeat(40),
                    sharedKeyHex = "A1".repeat(24),
                    sn = "ANDROID-abc",
                    kodeGate = 3,
                    mid = "taman-kyai-langgeng",
                ),
                response = ApiResponse(code = 200, message = "OK"),
            ),
        )
        val client = DeviceClaimClient(ClaimApiFactory { api })

        val outcome = client.claim(
            baseUrl = "https://ticketing.example/",
            terminalCode = "GTE-01",
            code = "7K2M9XQP",
            sn = "ANDROID-abc",
        )

        assertTrue(outcome is ClaimOutcome.Success)
        val credentials = (outcome as ClaimOutcome.Success).credentials
        assertEquals("GTE-01", credentials.terminalCode)
        assertEquals(3, credentials.kodeGate)
        assertEquals("taman-kyai-langgeng", credentials.mid)
    }

    @Test
    fun `claim gagal memberi pesan yang terbaca`() = runTest {
        val api = FakeClaimApi(
            ApiEnvelope(
                data = null,
                response = ApiResponse(code = 600, message = "Kode pairing salah."),
            ),
        )
        val client = DeviceClaimClient(ClaimApiFactory { api })

        val outcome = client.claim("https://ticketing.example/", "GTE-01", "SALAH123", "ANDROID-abc")

        assertTrue(outcome is ClaimOutcome.Failure)
        assertEquals("Kode pairing salah.", (outcome as ClaimOutcome.Failure).message)
    }

    // ═══════════════════════════════════════════════════════════════════
    // ⭐ Validasi input — fail-closed di client (Fase 3, Task 3.1)
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `claim menolak base url tanpa garis miring akhir`() = runTest {
        val client = DeviceClaimClient(ClaimApiFactory { FakeClaimApi(okEnvelope()) })

        val outcome = client.claim("https://ticketing.example", "GTE-01", "7K2M9XQP", "ANDROID-abc")

        assertTrue(outcome is ClaimOutcome.Failure)
        assertEquals("Base URL harus diakhiri dengan '/'.", (outcome as ClaimOutcome.Failure).message)
    }

    @Test
    fun `claim menolak base url tanpa scheme`() = runTest {
        val client = DeviceClaimClient(ClaimApiFactory { FakeClaimApi(okEnvelope()) })

        val outcome = client.claim("ticketing.example/", "GTE-01", "7K2M9XQP", "ANDROID-abc")

        assertTrue(outcome is ClaimOutcome.Failure)
        assertEquals(
            "Base URL harus memakai http:// atau https://.",
            (outcome as ClaimOutcome.Failure).message,
        )
    }

    @Test
    fun `claim menolak kode terminal kosong`() = runTest {
        val client = DeviceClaimClient(ClaimApiFactory { FakeClaimApi(okEnvelope()) })

        val outcome = client.claim("https://ticketing.example/", "  ", "7K2M9XQP", "ANDROID-abc")

        assertTrue(outcome is ClaimOutcome.Failure)
        assertEquals(
            "Kode terminal wajib diisi.",
            (outcome as ClaimOutcome.Failure).message,
        )
    }

    @Test
    fun `claim menolak pairing code yang bukan 6 digit atau 8 karakter`() = runTest {
        val client = DeviceClaimClient(ClaimApiFactory { FakeClaimApi(okEnvelope()) })

        val outcome = client.claim("https://ticketing.example/", "GTE-01", "ABC", "ANDROID-abc")

        assertTrue(outcome is ClaimOutcome.Failure)
        assertEquals(
            "Kode pairing harus 6 digit atau 8 karakter.",
            (outcome as ClaimOutcome.Failure).message,
        )
    }

    @Test
    fun `claim menolak identitas device kosong`() = runTest {
        val client = DeviceClaimClient(ClaimApiFactory { FakeClaimApi(okEnvelope()) })

        val outcome = client.claim("https://ticketing.example/", "GTE-01", "7K2M9XQP", "")

        assertTrue(outcome is ClaimOutcome.Failure)
        assertEquals(
            "Identitas device tidak tersedia. Coba mulai ulang aplikasi.",
            (outcome as ClaimOutcome.Failure).message,
        )
    }

    // ═══════════════════════════════════════════════════════════════════
    // ⭐ Validasi kredensial dari server — fail-closed
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `claim menolak token device yang panjangnya bukan 40`() = runTest {
        val api = FakeClaimApi(
            ApiEnvelope(
                data = ClaimCredentials(
                    terminalCode = "GTE-01",
                    deviceToken = "TOO-SHORT",
                    sharedKeyHex = "A1".repeat(24),
                    sn = "ANDROID-abc",
                    kodeGate = 3,
                    mid = "taman-kyai-langgeng",
                ),
                response = ApiResponse(code = 200, message = "OK"),
            ),
        )
        val client = DeviceClaimClient(ClaimApiFactory { api })

        val outcome = client.claim("https://ticketing.example/", "GTE-01", "7K2M9XQP", "ANDROID-abc")

        assertTrue(outcome is ClaimOutcome.Failure)
        assertEquals(
            "Token device dari server tidak valid.",
            (outcome as ClaimOutcome.Failure).message,
        )
    }

    @Test
    fun `claim menolak shared key yang bukan 48 hex`() = runTest {
        val api = FakeClaimApi(
            ApiEnvelope(
                data = ClaimCredentials(
                    terminalCode = "GTE-01",
                    deviceToken = "T".repeat(40),
                    sharedKeyHex = "NOTHEX",
                    sn = "ANDROID-abc",
                    kodeGate = 3,
                    mid = "taman-kyai-langgeng",
                ),
                response = ApiResponse(code = 200, message = "OK"),
            ),
        )
        val client = DeviceClaimClient(ClaimApiFactory { api })

        val outcome = client.claim("https://ticketing.example/", "GTE-01", "7K2M9XQP", "ANDROID-abc")

        assertTrue(outcome is ClaimOutcome.Failure)
        assertEquals(
            "Shared key dari server tidak valid.",
            (outcome as ClaimOutcome.Failure).message,
        )
    }

    @Test
    fun `claim menolak kode gate nol dari server`() = runTest {
        val api = FakeClaimApi(
            ApiEnvelope(
                data = ClaimCredentials(
                    terminalCode = "GTE-01",
                    deviceToken = "T".repeat(40),
                    sharedKeyHex = "A1".repeat(24),
                    sn = "ANDROID-abc",
                    kodeGate = 0,
                    mid = "taman-kyai-langgeng",
                ),
                response = ApiResponse(code = 200, message = "OK"),
            ),
        )
        val client = DeviceClaimClient(ClaimApiFactory { api })

        val outcome = client.claim("https://ticketing.example/", "GTE-01", "7K2M9XQP", "ANDROID-abc")

        assertTrue(outcome is ClaimOutcome.Failure)
        assertEquals(
            "Server tidak mengirim kode gate yang valid.",
            (outcome as ClaimOutcome.Failure).message,
        )
    }

    // ═══════════════════════════════════════════════════════════════════
    // ⭐ Request yang dikirim benar (regresi kontrak)
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `request claim hanya mengirim terminal code kode dan sn`() = runTest {
        val api = FakeClaimApi(okEnvelope())
        val client = DeviceClaimClient(ClaimApiFactory { api })

        client.claim("https://ticketing.example/", " GTE-01 ", " 7K2M9XQP ", " ANDROID-abc ")

        val body = api.lastRequest
        assertEquals("GTE-01", body?.terminalCode)
        assertEquals("7K2M9XQP", body?.code)
        assertEquals("ANDROID-abc", body?.sn)
    }

    // ═══════════════════════════════════════════════════════════════════
    // Helpers
    // ═══════════════════════════════════════════════════════════════════

    private fun okEnvelope(): ApiEnvelope<ClaimCredentials> = ApiEnvelope(
        data = ClaimCredentials(
            terminalCode = "GTE-01",
            deviceToken = "T".repeat(40),
            sharedKeyHex = "A1".repeat(24),
            sn = "ANDROID-abc",
            kodeGate = 3,
            mid = "taman-kyai-langgeng",
        ),
        response = ApiResponse(code = 200, message = "OK"),
    )
}

/** Fake API untuk test — mengikuti pola `FakePairingApi` di DevicePairingTest.kt. */
private class FakeClaimApi(
    private val response: ApiEnvelope<ClaimCredentials>,
) : DeviceClaimApi {
    var lastRequest: ClaimRequest? = null

    override suspend fun claim(body: ClaimRequest): ApiEnvelope<ClaimCredentials> {
        lastRequest = body
        return response
    }
}
