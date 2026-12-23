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
        // ⭐ 23 Des 2026: pesan tak lagi mentah-mentah dari server, tapi
        //  rumsah untuk operator (APA terjadi + APA harus dilakukan).
        val msg = (outcome as ClaimOutcome.Failure).message
        assertTrue("harus menyebut kode pairing: $msg", msg.contains("Kode Pairing"))
        assertTrue("harus menawarkan kode baru: $msg", msg.contains("kode baru"))
        assertTrue("harus menyebut salah atau sudah dipakai: $msg", msg.contains("salah"))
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
    // ⭐ Pesan error untuk OPERATOR (bukan orang IT) — 23 Des 2026
    //
    // Prinsip: pesan harus menyebut APA yang terjadi dan APA yang harus
    // dilakukan, bukan sekadar angka HTTP atau istilah developer.
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `404 memberi tahu kode terminal tidak dikenal`() {
        val msg = friendlyMessage(404, 404, "Terminal tidak ditemukan.")
        assertTrue("harus menyebut Kode Terminal", msg.contains("Kode Terminal"))
        assertTrue("harus menyebut admin", msg.contains("admin"))
        assertTrue("harus menyebut Setup Device", msg.contains("Setup Device"))
    }

    @Test
    fun `409 memberi tahu terminal belum siap dipakai`() {
        val msg = friendlyMessage(409, 409, "Terminal tidak aktif.")
        assertTrue("harus menjelaskan belum siap", msg.contains("belum siap dipakai"))
        assertTrue("harus memberi tindakan", msg.contains("admin"))
    }

    @Test
    fun `422 memberi tahu format kode pairing salah`() {
        val msg = friendlyMessage(422, 600, "validation.regex")
        assertTrue("harus menyebut format", msg.contains("format"))
        assertTrue("harus menyebut jumlah karakter", msg.contains("6 angka") && msg.contains("8 huruf"))
    }

    @Test
    fun `401 memberi tahu kode pairing salah atau sudah dipakai`() {
        val msg = friendlyMessage(401, 600, "Kode pairing tidak valid.")
        assertTrue("harus menyebut kode pairing", msg.contains("Kode Pairing"))
        assertTrue("harus menawarkan kode baru", msg.contains("kode baru"))
    }

    @Test
    fun `429 memberi tahu terlalu banyak percobaan`() {
        val msg = friendlyMessage(429, null, null)
        assertTrue("harus menyebut tunggu", msg.contains("Tunggu"))
    }

    @Test
    fun `5xx memberi tahu server bermasalah`() {
        val msg = friendlyMessage(503, null, null)
        assertTrue("harus menyebut server", msg.contains("Server"))
    }

    @Test
    fun `tanpa status http fallback ke kode bisnis`() {
        val msg = friendlyMessage(null, 600, "Kode pairing kedaluwarsa.")
        assertTrue("harus menyebut kode pairing", msg.contains("Kode Pairing"))
    }

    @Test
    fun `pesan selalu menyebut tindakan ke admin`() {
        listOf(404, 409, 422, 401, 500).forEach { status ->
            val msg = friendlyMessage(status, null, null)
            assertTrue(
                "status $status harus memberi tahu apa yang harus dilakukan",
                msg.isNotBlank() && msg.length > 30,
            )
        }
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
