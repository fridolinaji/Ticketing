package id.mdd.ticketing.shared.device

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.ApiResponse
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class DevicePairingTest {

    @Test
    fun `berhasil pairing menghasilkan konfigurasi lengkap termasuk mid`() = runTest {
        val api = FakePairingApi(
            ApiEnvelope(
                data = PairingCredentials(
                    terminalCode = "GATE-001",
                    deviceToken = "T".repeat(40),
                    sharedKeyHex = "A1".repeat(24),
                    sn = "ANDROID-abc123",
                    kodeGate = 12,
                    mid = "taman-kyai-langgeng",
                ),
                response = ApiResponse(code = 200, message = "OK"),
            ),
        )
        val client = DevicePairingClient(PairingApiFactory { api })

        val outcome = client.pair(
            baseUrl = "https://ticketing.example/",
            kodeGate = 12,
            code = "123456",
            sn = "ANDROID-abc123",
        )

        assertTrue(outcome is PairingOutcome.Success)
        val credentials = (outcome as PairingOutcome.Success).credentials
        val configured = credentials.toDeviceSettings(
            baseUrl = "https://ticketing.example/",
            previous = DeviceSettings(deviceId = "device-local-id", bridgePort = 8143),
        )

        assertEquals("https://ticketing.example/", configured.baseUrl)
        assertEquals("taman-kyai-langgeng", configured.mid)
        assertEquals("GATE-001", configured.tid)
        assertEquals("T".repeat(40), configured.deviceToken)
        assertEquals("ANDROID-abc123", configured.sn)
        assertEquals("A1".repeat(24), configured.sharedKeyHex)
        assertEquals("device-local-id", configured.deviceId)
        assertEquals(8143, configured.bridgePort)

        assertEquals("https://ticketing.example/", api.lastRequest?.baseUrl)
        assertEquals(12, api.lastRequest?.kodeGate)
        assertEquals("123456", api.lastRequest?.code)
        assertEquals("ANDROID-abc123", api.lastRequest?.sn)
    }

    @Test
    fun `kode pairing salah menampilkan pesan server`() = runTest {
        val client = DevicePairingClient(
            PairingApiFactory {
                FakePairingApi(
                    ApiEnvelope(
                        data = null,
                        response = ApiResponse(code = 600, message = "Kode pairing salah atau kedaluwarsa."),
                    ),
                )
            },
        )

        val outcome = client.pair("https://ticketing.example/", 12, "000000", "ANDROID-abc123")

        assertTrue(outcome is PairingOutcome.Failure)
        assertTrue((outcome as PairingOutcome.Failure).message.contains("salah atau kedaluwarsa"))
    }

    @Test
    fun `base url tanpa slash ditolak sebelum request`() = runTest {
        var apiCreated = false
        val client = DevicePairingClient(
            PairingApiFactory {
                apiCreated = true
                FakePairingApi(ApiEnvelope(response = ApiResponse(code = 200)))
            },
        )

        val outcome = client.pair("https://ticketing.example", 12, "123456", "ANDROID-abc123")

        assertFalse(apiCreated)
        assertTrue(outcome is PairingOutcome.Failure)
        assertTrue((outcome as PairingOutcome.Failure).message.contains("diakhiri dengan '/'") )
    }

    @Test
    fun `server tidak terjangkau menampilkan pesan jelas`() = runTest {
        val client = DevicePairingClient(
            PairingApiFactory {
                object : DevicePairingApi {
                    override suspend fun pair(body: PairingRequest): ApiEnvelope<PairingCredentials> {
                        throw IOException("connection refused")
                    }
                }
            },
        )

        val outcome = client.pair("http://192.0.2.1:8010/", 12, "123456", "ANDROID-abc123")

        assertTrue(outcome is PairingOutcome.Failure)
        assertTrue((outcome as PairingOutcome.Failure).message.contains("Tidak bisa menghubungi server"))
    }

    @Test
    fun `response gate tidak cocok ditolak`() = runTest {
        val client = DevicePairingClient(
            PairingApiFactory {
                FakePairingApi(
                    ApiEnvelope(
                        data = PairingCredentials(
                            terminalCode = "GATE-001",
                            deviceToken = "T".repeat(40),
                            sharedKeyHex = "A1".repeat(24),
                            sn = "ANDROID-abc123",
                            kodeGate = 13,
                            mid = "taman-kyai-langgeng",
                        ),
                        response = ApiResponse(code = 200, message = "OK"),
                    ),
                )
            },
        )

        val outcome = client.pair("https://ticketing.example/", 12, "123456", "ANDROID-abc123")

        assertTrue(outcome is PairingOutcome.Failure)
        assertTrue((outcome as PairingOutcome.Failure).message.contains("tidak cocok"))
    }

    private class FakePairingApi(
        private val envelope: ApiEnvelope<PairingCredentials>,
    ) : DevicePairingApi {
        var lastRequest: PairingRequest? = null

        override suspend fun pair(body: PairingRequest): ApiEnvelope<PairingCredentials> {
            lastRequest = body
            return envelope
        }
    }
}
