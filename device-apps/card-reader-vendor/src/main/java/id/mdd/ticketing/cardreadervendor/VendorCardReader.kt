package id.mdd.ticketing.cardreadervendor

import id.mdd.ticketing.shared.card.CardException
import id.mdd.ticketing.shared.card.CardHandle
import id.mdd.ticketing.shared.card.CardReader

/**
 * ⭐ Adapter SDK reader vendor → [CardReader] milik kita.
 *
 * Seluruh **[CardReader]** di aplikasi TIDAK PERNAH menyentuh kelas vendor
 * secara langsung — hanya lewat kelas ini.
 */
class VendorCardReader(
    private val bridge: VendorReaderBridge,
) : CardReader {

    override fun findCard(timeoutMs: Int): CardHandle? = bridge.findCard(timeoutMs)

    override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean =
        bridge.authenticate(handle, sector, key)

    override fun readBlock(handle: CardHandle, block: Int): ByteArray = try {
        bridge.readBlock(handle, block)
    } catch (e: Exception) {
        throw CardException(CardException.MIFARE_READ, "Reader gagal membaca blok $block: ${e.message}", e)
    }

    override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean = try {
        bridge.writeBlock(handle, block, data)
    } catch (e: Exception) {
        throw CardException(CardException.MIFARE_WRITE, "Reader gagal menulis blok $block: ${e.message}", e)
    }

    override fun isPresent(handle: CardHandle): Boolean = bridge.isPresent(handle)
}
