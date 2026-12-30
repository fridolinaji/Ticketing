package id.mdd.ticketing.shared.gate

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.crypto.TripleDes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ⭐ Uji key ceremony client.
 *
 * ⭐ Golden vector DIHASILKAN oleh implementasi PHP
 * (`DebugCertificate::deriveIv` + `TripleDes::cbcEncrypt`) — jadi parity
 * server <-> device dijamin, bukan asumsi.
 */
class KeyCeremonyClientTest {

    private val client = KeyCeremonyClient(
        api = object : GateApi {
            override suspend fun inquiry(body: TicketRequest) = throw UnsupportedOperationException()
            override suspend fun redeem(body: TicketRequest) = throw UnsupportedOperationException()
            override suspend fun exit(body: TicketRequest) = throw UnsupportedOperationException()
            override suspend fun sync(body: GateSyncRequest) = throw UnsupportedOperationException()
            override suspend fun keyCeremony(body: KeyCeremonyRequest) = throw UnsupportedOperationException()
            override suspend fun transaction(body: GateTransactionRequest) = throw UnsupportedOperationException()
            override suspend fun barrierEvent(
                body: id.mdd.ticketing.shared.gate.GateBarrierEventRequest,
            ): ApiEnvelope<id.mdd.ticketing.shared.gate.GateBarrierEventData> =
                throw UnsupportedOperationException()
            override suspend fun diagnostics(
                body: id.mdd.ticketing.shared.gate.GateDiagnosticsRequest,
            ): ApiEnvelope<id.mdd.ticketing.shared.gate.GateDiagnosticsData> =
                throw UnsupportedOperationException()
        }
    )

    private fun ascii(s: String) = s.toByteArray(Charsets.US_ASCII)

    @Test
    fun `deriveIv matches php golden vector`() {
        // ⭐ PHP: DebugCertificate::deriveIv("0123456789AB0123456789AB")
        val key = ascii("0123456789AB0123456789AB")

        val iv = client.deriveIv(key)

        assertEquals("6EF4066A994A686D", Hex.encode(iv))
    }

    @Test
    fun `decrypts php generated debug response`() {
        // ⭐ Golden vector PHP:
        //   key    = "0123456789AB0123456789AB"
        //   iv     = 6EF4066A994A686D
        //   cipher = 74AA5001C5697285CEBD6DDBF8D3B4B8A522E216010ED348
        val key = ascii("0123456789AB0123456789AB")

        val plain = client.decryptDebugResponse(
            "74AA5001C5697285CEBD6DDBF8D3B4B8A522E216010ED348",
            key,
        )

        assertEquals("0123456789ABCDEF01234567", String(plain, Charsets.US_ASCII))
    }

    @Test
    fun `encrypt with derived iv reproduces php ciphertext`() {
        val key = ascii("0123456789AB0123456789AB")
        val iv = client.deriveIv(key)
        val plain = ascii("0123456789ABCDEF01234567")

        val cipher = TripleDes.cbcEncrypt(plain, key, iv)

        assertEquals("74AA5001C5697285CEBD6DDBF8D3B4B8A522E216010ED348", Hex.encode(cipher))
    }

    @Test
    fun `hex round trip`() {
        val data = ByteArray(32) { (it * 7).toByte() }

        assertArrayEquals(data, Hex.decode(Hex.encode(data)))
    }

    @Test
    fun `hex decode rejects invalid input`() {
        try {
            Hex.decode("ZZ")
            throw AssertionError("Harus melempar exception")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }
}
