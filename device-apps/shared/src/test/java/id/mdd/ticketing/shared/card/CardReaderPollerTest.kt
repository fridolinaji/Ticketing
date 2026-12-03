package id.mdd.ticketing.shared.card

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ Test untuk [CardReaderPoller] — loop pembaca kartu dari reader hardware.
 *
 * Kontrak yang dikunci:
 *  1. Kartu yang ditap ⇒ `onCard` dipanggil dengan uid hex ✅
 *  2. Kartu yang sama **tidak** memicu aksi berulang ✅
 *  3. `isReady() == false` ⇒ **tidak ada** pembacaan kartu (fail-closed) ✅
 *  4. Status reader dilaporkan ke UI ✅
 *
 * ⭐ Test memakai **waktu nyata** (`Dispatchers.Unconfined` + `delay`) supaya
 * tidak bergantung pada virtual-time scheduler.
 */
class CardReaderPollerTest {

    /** Reader palsu: bisa "memegang" satu kartu pada satu waktu. */
    private class FakeReader : CardReader {
        var present: CardHandle? = null
        var findCalls = 0

        override fun findCard(timeoutMs: Int): CardHandle? {
            findCalls++
            return present
        }

        override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean = true
        override fun readBlock(handle: CardHandle, block: Int): ByteArray = ByteArray(16)
        override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean = true
        override fun isPresent(handle: CardHandle): Boolean = present != null
    }

    private fun handle(uid: String): CardHandle =
        CardHandle(
            uid = uid.chunked(2).map { it.toInt(16).toByte() }.toByteArray(),
            tech = CardTech.MIFARE_CLASSIC,
        )

    @Test
    fun `kartu yang ditap menghasilkan satu callback dengan uid hex`() = runBlocking {
        val reader = FakeReader()
        reader.present = handle("A1B2C3D4")
        val seen = mutableListOf<Pair<String, String>>()
        val poller = CardReaderPoller(
            reader = reader,
            isReady = { true },
            onCard = { n, u -> seen += n to u },
            pollIntervalMs = 50,
            readTimeoutMs = 10,
            dispatcher = Dispatchers.Unconfined,
        )
        poller.start(this)
        delay(200)
        poller.stop()

        assertEquals(1, seen.size)
        assertEquals("A1B2C3D4", seen[0].first)
        assertEquals("A1B2C3D4", seen[0].second)
    }

    @Test
    fun `kartu yang sama tidak memicu callback berulang`() = runBlocking {
        val reader = FakeReader()
        reader.present = handle("A1B2C3D4")
        var calls = 0
        val poller = CardReaderPoller(
            reader = reader,
            isReady = { true },
            onCard = { _, _ -> calls++ },
            pollIntervalMs = 50,
            readTimeoutMs = 10,
            dispatcher = Dispatchers.Unconfined,
        )
        poller.start(this)
        delay(500)
        poller.stop()

        assertEquals(1, calls)
    }

    @Test
    fun `kartu dicabut lalu ditarik lagi menghasilkan callback baru`() = runBlocking {
        val reader = FakeReader()
        reader.present = handle("A1B2C3D4")
        var calls = 0
        val poller = CardReaderPoller(
            reader = reader,
            isReady = { true },
            onCard = { _, _ -> calls++ },
            pollIntervalMs = 50,
            readTimeoutMs = 10,
            dispatcher = Dispatchers.Unconfined,
        )
        poller.start(this)
        delay(150)
        assertEquals(1, calls)

        reader.present = null
        delay(150)
        reader.present = handle("A1B2C3D4")
        delay(150)
        poller.stop()

        assertEquals(2, calls)
    }

    @Test
    fun `belum ready tidak menyentuh kartu dan melaporkan reader belum siap`() = runBlocking {
        val reader = FakeReader()
        reader.present = handle("A1B2C3D4")
        var calls = 0
        // ⭐ Gerbang fail-closed (masuk) dan status reader (keluar) DIPISAH —
        //   kalau digabung, status akanMENIMPA gerbang dan test jadi tidak bermakna.
        var gateOpen = false
        var reportedReady = true
        val poller = CardReaderPoller(
            reader = reader,
            isReady = { gateOpen },
            onCard = { _, _ -> calls++ },
            onReaderState = { reportedReady = it },
            pollIntervalMs = 50,
            readTimeoutMs = 10,
            dispatcher = Dispatchers.Unconfined,
        )
        poller.start(this)
        delay(200)

        assertEquals(0, calls)
        assertEquals(0, reader.findCalls)
        assertFalse(reportedReady)

        // ⭐ Setelah siap ⇒ boleh baca lagi.
        gateOpen = true
        delay(200)
        poller.stop()

        assertEquals(1, calls)
        assertTrue(reader.findCalls > 0)
    }
}
