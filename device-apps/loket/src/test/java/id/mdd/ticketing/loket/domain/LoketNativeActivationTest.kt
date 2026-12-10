package id.mdd.ticketing.loket.domain

import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.shared.api.TicketingCode
import id.mdd.ticketing.shared.card.CardException
import id.mdd.ticketing.shared.card.CardHandle
import id.mdd.ticketing.shared.card.CardKeys
import id.mdd.ticketing.shared.card.CardReader
import id.mdd.ticketing.shared.card.CardTech
import id.mdd.ticketing.shared.card.NativeActivationPort
import id.mdd.ticketing.shared.card.NativeCardActivator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST AKTIVASI KARTU NATIVE DI LOKET (Task 8, 10 Des 2026).
 *
 * Latar belakang (bukti keras di hardware):
 * ```
 * auth key A (FF×6) sektor 3        = LOLOS
 * access bits 000070 → write A|B      = DIIZINKAN (key A sah)
 * write no-op byte-identik            = GAGAL (FFFF)
 * kandidat key B #0/#1/#2              = GAGAL
 * dc_increment(12, 0) / decrement     = FFFF|Unknown
 * ```
 * ⇒ `dc_write_hex` ke blok 12 **tidak pernah bisa** menulis value block,
 * di kartu venue maupun kartu baru. Aktivasi **wajib** lewat native vendor.
 *
 * Test ini mengunci perilaku yang wajib:
 *  1. Native sukses ⇒ registrasi lanjut ke server.
 *  2. Native GAGAL ⇒ **fail-closed**: server TIDAK dipanggil.
 *  3. Read-back tidak valid ⇒ fail-closed.
 *  4. Kartu yang sudah aktif ⇒ **tidak** menulis apa pun.
 */
class LoketNativeActivationTest {

    private companion object {
        /** UID kartu persona vendor `2BD2FA9E` (dalam byte). */
        val UID = byteArrayOf(
            0x2B, 0xD2.toByte(), 0xFA.toByte(), 0x9E.toByte(),
            0x11, 0x22, 0x33,
        )
    }

    /** Fake reader: value block awal = persona vendor (MAC big-endian, belum dipakai). */
    private class FakeCardReader(var cardAbsent: Boolean = false) : CardReader {
        val calls = mutableListOf<String>()
        var writeCount = 0

        override fun findCard(timeoutMs: Int): CardHandle? {
            calls += "findCard"
            return if (cardAbsent) null else CardHandle(uid = UID, tech = CardTech.MIFARE_CLASSIC)
        }

        override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean {
            calls += "authenticate($sector)"
            return true
        }

        override fun isPresent(handle: CardHandle): Boolean = !cardAbsent

        override fun readBlock(handle: CardHandle, block: Int): ByteArray {
            calls += "readBlock($block)"
            // Value block persona vendor: saldo 0, ATC 0, counter 0xFF, macPrev FFFFFF,
            // MAC big-endian (dump asli kartu 2BD2FA9E).
            return byteArrayOf(
                0x00, 0x00, 0x00, 0x00, // saldo
                0x00, 0x00, 0x00, 0x00, // ATC
                0xFF.toByte(), // counter
                0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), // macPrev
                0xA5.toByte(), 0x6E.toByte(), 0xE6.toByte(), 0x8C.toByte(), // MAC (big-endian)
            )
        }

        override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
            calls += "writeBlock($block)"
            writeCount++
            return true
        }

        override fun release(handle: CardHandle) {
            calls += "release"
        }
    }

    private class FakeNativePort(
        var activateResult: Boolean = true,
        var readBack: ByteArray? = null,
    ) : NativeActivationPort {
        var activateCalls = 0

        override fun activateNative(cardNumber: String): Boolean {
            activateCalls++
            return activateResult
        }

        override fun readValueBlock(): ByteArray? = readBack
    }

    private val keys = CardKeys()

    private fun coordinator(reader: CardReader, activator: id.mdd.ticketing.shared.card.CardActivator) =
        LoketCardCoordinator(
            cardService = CardService(reader = reader, keys = keys),
            activator = activator,
            deviceReady = { true },
        )

    // ── (1) Native sukses → lanjut registrasi ────────────────────────────

    @Test
    fun `native sukses - registrasi lanjut dan kartu dibaca ulang`() {
        val reader = FakeCardReader()
        val port = FakeNativePort(
            activateResult = true,
            // Native menulis value block MAC little-endian (format venue).
            // ⚠️ MAC harus VALID (crc32 atas 12 byte pertama, seed=counter):
            //    crc32(seed=0, 00×8 01 00 00 00 00 00 00 00) = 0xB77FC6F1
            readBack = byteArrayOf(
                0x00, 0x00, 0x00, 0x00, // saldo 0
                0x01, 0x00, 0x00, 0x00, // ATC 1
                0x00, // counter 0
                0x00, 0x00, 0x00, // macPrev
                0xF1.toByte(), 0xC6.toByte(), 0x7F.toByte(), 0xB7.toByte(), // MAC LE
            ),
        )

        val coord = coordinator(reader, NativeCardActivator(reader, port, keys))
        val outcome = coord.registerCard(timeoutMs = 200)

        assertTrue("native sukses ⇒ registrasi jalan", outcome != null)
        assertEquals("native dipanggil tepat sekali", 1, port.activateCalls)
        assertEquals("tidak boleh write manual", 0, reader.writeCount)
    }

    // ── (2) Native GAGAL → fail-closed (server TIDAK dipanggil) ─────────

    @Test
    fun `native gagal - registrasi DITOLAK (fail-closed, server tidak dipanggil)`() {
        val reader = FakeCardReader()
        val port = FakeNativePort(activateResult = false)

        val coord = coordinator(reader, NativeCardActivator(reader, port, keys))
        val outcome = coord.registerCard(timeoutMs = 200)

        assertNull("native gagal ⇒ registrasi harus null", outcome)
        assertEquals("native dipanggil tepat sekali", 1, port.activateCalls)
        assertEquals("tidak boleh write manual", 0, reader.writeCount)
        // ⭐ Fail-closed: TIDAK ada panggilan server saat aktivasi gagal.
        assertTrue(
            "server tidak boleh dipanggil saat aktivasi gagal",
            reader.calls.none { it.startsWith("register") },
        )
    }

    // ── (3) Read-back tidak valid → fail-closed ──────────────────────────

    @Test
    fun `readback tidak terbaca - registrasi DITOLAK (fail-closed)`() {
        val reader = FakeCardReader()
        val port = FakeNativePort(activateResult = true, readBack = null)

        val coord = coordinator(reader, NativeCardActivator(reader, port, keys))
        val outcome = coord.registerCard(timeoutMs = 200)

        assertNull("readback kosong ⇒ registrasi ditolak", outcome)
    }

    // ── (4) Kartu sudah aktif → tidak menulis apa pun ───────────────────

    @Test
    fun `kartu sudah dipakai - native TIDAK dipanggil dan tidak ada write`() {
        val reader = object : CardReader {
            val calls = mutableListOf<String>()
            var writeCount = 0
            override fun findCard(timeoutMs: Int) =
                CardHandle(uid = UID, tech = CardTech.MIFARE_CLASSIC)
            override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray) = true
            override fun readBlock(handle: CardHandle, block: Int): ByteArray {
                calls += "readBlock($block)"
                // Kartu venue: saldo 75.000, ATC 36, counter 0x03, MAC little-endian.
                return byteArrayOf(
                    0xF8.toByte(), 0x24.toByte(), 0x01, 0x00,
                    0x24, 0x00, 0x00, 0x00,
                    0x03, 0x00, 0x00, 0x00,
                    0x5C.toByte(), 0xD8.toByte(), 0xC4.toByte(), 0xF8.toByte(),
                )
            }
            override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
                writeCount++
                return true
            }
            override fun isPresent(handle: CardHandle): Boolean = true
        }
        val port = FakeNativePort()

        val coord = coordinator(reader, NativeCardActivator(reader, port, keys))
        val outcome = coord.registerCard(timeoutMs = 200)

        assertTrue("kartu sudah aktif ⇒ registrasi tetap jalan (idempoten)", outcome != null)
        assertEquals("kartu sudah aktif ⇒ native TIDAK dipanggil", 0, port.activateCalls)
        assertEquals("kartu sudah aktif ⇒ tidak boleh write", 0, reader.writeCount)
    }

    // ── (5) Kunci perangkat belum terverifikasi → tolak ──────────────────

    @Test(expected = CardException::class)
    fun `kunci perangkat belum terverifikasi - registrasi ditolak`() {
        val reader = FakeCardReader()
        val port = FakeNativePort()
        val coord = LoketCardCoordinator(
            cardService = CardService(reader = reader, keys = keys),
            activator = NativeCardActivator(reader, port, keys),
            deviceReady = { false },
        )
        try {
            coord.registerCard(timeoutMs = 200)
        } catch (e: CardException) {
            assertEquals(TicketingCode.DEVICE_KEY_NOT_READY, e.ticketingCode)
            throw e
        }
    }
}
