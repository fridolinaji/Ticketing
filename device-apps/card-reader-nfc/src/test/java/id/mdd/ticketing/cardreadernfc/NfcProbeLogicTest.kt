package id.mdd.ticketing.cardreadernfc

import id.mdd.ticketing.shared.card.CardKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ Logika probe NFC — dipisah dari Android supaya bisa diuji tanpa perangkat.
 *
 * Probe ini adalah **field-work verification** (T3 dari
 * `Rencana-Flow-Kartu-Loket-Gate.md`): membuktikan di tablet SUNMI T2mini
 * bahwa:
 *  1. `enableReaderMode` benar-benar memberi tag (belum pernah diuji di ROM ini),
 *  2. auth sektor 0 dengan `static_key1` berhasil,
 *  3. auth sektor 3 dengan `static_key2` berhasil,
 *  4. blok 12/13/14 terbaca dan MAC-nya valid.
 */
class NfcProbeLogicTest {

    /** Gateway palsu yang mencatat semua panggilan. */
    private class FakeGateway(
        private val tag: TagHandle?,
        private val authResult: Boolean = true,
        private val blocks: Map<Int, ByteArray> = emptyMap(),
    ) : MifareGateway {
        val calls = mutableListOf<String>()
        var connected = false

        override fun awaitTag(timeoutMs: Int): TagHandle? {
            calls += "awaitTag($timeoutMs)"
            return tag
        }

        override fun connect(tag: TagHandle) {
            calls += "connect"
            connected = true
        }

        override fun disconnect(tag: TagHandle) {
            calls += "disconnect"
            connected = false
        }

        override fun authenticateSector(
            tag: TagHandle,
            sector: Int,
            key: ByteArray,
            keyTypeA: Boolean,
        ): Boolean {
            calls += "auth(s=$sector,type=${if (keyTypeA) "A" else "B"})"
            return authResult
        }

        override fun readBlock(tag: TagHandle, block: Int): ByteArray {
            calls += "read($block)"
            return blocks[block] ?: throw java.io.IOException("blok $block tidak ada")
        }

        override fun writeBlock(tag: TagHandle, block: Int, data: ByteArray): Boolean {
            calls += "write($block)"
            return true
        }

        override fun isConnected(tag: TagHandle): Boolean = connected
    }

    private fun handle() = TagHandle(
        uid = byteArrayOf(0x4B.toByte(), 0x05.toByte(), 0x02.toByte(), 0xB9.toByte()),
        tech = CardTechKind.MIFARE_CLASSIC,
    )

    // ─────────────────────────────────────────────────────────────
    // Skenario 1: kartu tidak ada
    // ─────────────────────────────────────────────────────────────
    @Test
    fun `probe melaporkan kartu tidak ditemukan bila tidak ada tag`() {
        val gateway = FakeGateway(tag = null)
        val result = NfcProbeLogic(gateway).run(
            keys = CardKeys(defaultKey = ByteArray(6) { 0x22.toByte() }),
            timeoutMs = 1000,
        )

        assertFalse(result.cardFound)
        assertEquals(0, result.authenticatedSectors.size)
        assertTrue(result.messages.any { it.contains("Tidak ada kartu") })
    }

    // ─────────────────────────────────────────────────────────────
    // Skenario 2: auth sektor 0 + 3 sukses, blok terbaca
    // ─────────────────────────────────────────────────────────────
    @Test
    fun `probe mengautentikasi sektor 0 dan 3 lalu membaca blok 12 13 14`() {
        val blocks = mapOf(
            12 to ByteArray(16) { 0x00.toByte() },
            13 to ByteArray(16) { 0x11.toByte() },
            14 to ByteArray(16) { 0x22.toByte() },
        )
        val gateway = FakeGateway(tag = handle(), authResult = true, blocks = blocks)
        val keys = CardKeys(
            sectorKeys = mapOf(0 to ByteArray(6) { 0x11.toByte() }, 3 to ByteArray(6) { 0x22.toByte() }),
            defaultKey = ByteArray(6) { 0x22.toByte() },
        )

        val result = NfcProbeLogic(gateway).run(keys = keys, timeoutMs = 1000)

        assertTrue(result.cardFound)
        assertEquals(listOf(0, 3), result.authenticatedSectors)
        assertEquals(listOf(12, 13, 14), result.blocksRead)
        assertTrue(result.messages.any { it.contains("sektor 0") })
        assertTrue(result.messages.any { it.contains("sektor 3") })
    }

    // ─────────────────────────────────────────────────────────────
    // Skenario 3: auth ditolak => dilaporkan, bukan crash
    // ─────────────────────────────────────────────────────────────
    @Test
    fun `probe melaporkan auth gagal tanpa melempar exception`() {
        val gateway = FakeGateway(tag = handle(), authResult = false)
        val keys = CardKeys(
            sectorKeys = mapOf(0 to ByteArray(6) { 0x11.toByte() }),
            defaultKey = ByteArray(6) { 0x22.toByte() },
        )

        val result = NfcProbeLogic(gateway).run(keys = keys, timeoutMs = 1000)

        assertTrue(result.cardFound)
        assertTrue(result.authenticatedSectors.isEmpty())
        assertTrue(result.messages.any { it.contains("GAGAL") })
    }

    // ─────────────────────────────────────────────────────────────
    // Skenario 4: kartu bukan MIFARE Classic
    // ─────────────────────────────────────────────────────────────
    @Test
    fun `probe menolak kartu bukan MIFARE Classic`() {
        val wrong = TagHandle(
            uid = byteArrayOf(0x01.toByte(), 0x02.toByte()),
            tech = CardTechKind.UNKNOWN,
        )
        val gateway = FakeGateway(tag = wrong)
        val result = NfcProbeLogic(gateway).run(
            keys = CardKeys(defaultKey = ByteArray(6) { 0x22.toByte() }),
            timeoutMs = 1000,
        )

        assertFalse(result.cardFound)
        assertTrue(result.messages.any { it.contains("bukan MIFARE Classic") })
    }

    // ─────────────────────────────────────────────────────────────
    // Skenario 5: UID kartu dicatat (hex uppercase)
    // ─────────────────────────────────────────────────────────────
    @Test
    fun `probe mencatat UID kartu sebagai hex uppercase`() {
        val gateway = FakeGateway(tag = handle())
        val result = NfcProbeLogic(gateway).run(
            keys = CardKeys(defaultKey = ByteArray(6) { 0x22.toByte() }),
            timeoutMs = 1000,
        )

        assertNotNull(result.uidHex)
        assertEquals("4B0502B9", result.uidHex)
        assertTrue(result.messages.any { it.contains("4B0502B9") })
    }

    // ─────────────────────────────────────────────────────────────
    // Skenario 6: nilai kunci tidak pernah bocor ke pesan
    // ─────────────────────────────────────────────────────────────
    @Test
    fun `probe tidak pernah membocorkan nilai kunci ke pesan`() {
        val secret = ByteArray(6) { 0x7A.toByte() }
        val gateway = FakeGateway(tag = handle())
        val result = NfcProbeLogic(gateway).run(
            keys = CardKeys(
                sectorKeys = mapOf(0 to secret, 3 to secret),
                defaultKey = secret,
            ),
            timeoutMs = 1000,
        )

        val hex = secret.joinToString("") { "%02X".format(it) }
        assertTrue(
            "nilai kunci bocor ke pesan probe",
            result.messages.none { it.contains(hex) },
        )
        assertTrue(
            "nilai kunci bocor ke pesan probe",
            result.messages.none { it.contains("7A7A7A7A7A7A") },
        )
    }
}
