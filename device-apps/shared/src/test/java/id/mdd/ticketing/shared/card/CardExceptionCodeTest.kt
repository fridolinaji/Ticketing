package id.mdd.ticketing.shared.card

import id.mdd.ticketing.shared.api.TicketingCode
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ⭐⭐⭐ TEST — Kode error lapisan reader punya nilai yang stabil & tidak bentrok.
 *
 * 28 Des 2026: Gate menampilkan "Kode 5" padahal pesannya milik 65488
 * ("kartu tidak ditemukan") ⇒ layar menyesatkan. Kode baru dipakai supaya
 * setiap penyebab punya identitas sendiri.
 */
class CardExceptionCodeTest {

    @Test
    fun `kode reader punya nilai yang stabil dan tidak bentrok`() {
        assertEquals(65485, TicketingCode.ERROR_READER_NOT_READY)
        assertEquals(65486, TicketingCode.ERROR_READER_TIMEOUT)
        assertEquals(65487, TicketingCode.ERROR_READER_BUSY)

        // tidak boleh menabrak kode yang sudah dipakai
        assertEquals(65488, TicketingCode.ERROR_CARD_NOT_FOUND)
        assertEquals(20485, TicketingCode.ERROR_MIFARE_READ)
        assertEquals(20486, TicketingCode.ERROR_MIFARE_WRITE)
        assertEquals(5, TicketingCode.ERROR_INVALID_CARD)
    }

    @Test
    fun `factory CardException membawa kode yang benar`() {
        assertEquals(TicketingCode.ERROR_READER_BUSY, CardException.readerBusy().ticketingCode)
        assertEquals(TicketingCode.ERROR_READER_TIMEOUT, CardException.readTimeout().ticketingCode)
        assertEquals(
            TicketingCode.ERROR_READER_NOT_READY,
            CardException.readerNotReady().ticketingCode,
        )
    }

    @Test
    fun `pesan default mengulang penyebabnya`() {
        assertEquals(true, CardException.readerBusy().message!!.contains("dipakai"))
        assertEquals(true, CardException.readTimeout().message!!.contains("batas waktu"))
        assertEquals(true, CardException.readerNotReady().message!!.contains("Reader belum siap"))
    }
}
