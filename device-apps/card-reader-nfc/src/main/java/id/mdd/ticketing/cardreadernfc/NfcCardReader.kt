package id.mdd.ticketing.cardreadernfc

import id.mdd.ticketing.cardreadervendor.SectorKeyProvider
import id.mdd.ticketing.shared.card.CardException
import id.mdd.ticketing.shared.card.CardHandle
import id.mdd.ticketing.shared.card.CardReader
import id.mdd.ticketing.shared.card.ProbeableCardReader
import id.mdd.ticketing.shared.card.CardTech
import id.mdd.ticketing.shared.card.MifareLayout

/**
 * ⭐ Adapter NFC built-in — implementasi [CardReader] milik kita di atas
 * `android.nfc.tech.MifareClassic`.
 *
 * ⭐⭐ MENGAPA INI SOLUSI, BUKAN PENEJELASAN
 * -------------------------------------------
 * Tablet LOKET (SUNMI T2mini) punya NFC controller NXP built-in
 * (`feature:com.nxp.mifare`). Crypto1 MIFARE dikerjakan **firmware NFC
 * controller** — sama seperti yang dikerjakan firmware reader DECARD, tapi
 * **tanpa kabel, tanpa dialog permission USB, tanpa re-enumerate tiap ~74
 * detik**. Vendor sendiri punya engine `USE_NFC_NATIVE = 0`
 * (`isodepDriver`) yang persis memakai `MifareClassic`.
 *
 * Modul ini **tidak menyentuh** `.so` vendor sama sekali ⇒ crash
 * `jmethodID was NULL` (engine USB) otomatis tidak relevan, dan tidak ada
 * dialog "allow" perangkat yang muncul berulang.
 *
 * ⭐⭐⭐ TANGGUNG JAWAB (dari Aji, Sesi 54) TETAP DIPERTAHANKAN
 * - **Adapter** (modul ini + `:card-reader-vendor`) = satu-satunya modul
 *   terikat hardware.
 * - **Seluruh logika kartu** — value block, counter, MAC/CRC, state machine
 *   gate/loket — tetap kode KITA di `:shared` dan **tidak diubah** oleh
 *   perpindahan transport ini.
 */
class NfcCardReader(
    private val gateway: MifareGateway,
) : ProbeableCardReader {

    /** ⭐ ID transport — dipakai rantai `CompositeCardReader` & diagnostik. */
    override val id: String = "NFC_BUILTIN"

    /**
     * ⭐ NFC bisa dipakai di perangkat ini?
     *
     * ⭐ T2mini ⇒ **false** (`isReaderOptionSupported = false`) ⇒ rantai
     * transport otomatis **melewati** jalur ini tanpa buang waktu.
     */
    override fun isAvailable(): Boolean = gateway.isAvailable()

    /** ⭐ Deskripsi singkat untuk diagnostik. */
    override fun describe(): String =
        "NFC_BUILTIN (readerModeSupported=" + gateway.isAvailable() + ")"


    /** Sector yang sudah terautentikasi pada sesi ini. */
    private val authenticatedSectors = mutableSetOf<Int>()

    /** Tag yang sedang terhubung. */
    private var connectedTag: TagHandle? = null

    override fun findCard(timeoutMs: Int): CardHandle? {
        val tag = try {
            gateway.awaitTag(timeoutMs)
        } catch (e: Exception) {
            throw CardException.notFound("Gagal mencari kartu: ${e.message}")
        } ?: return null

        if (tag.tech != CardTechKind.MIFARE_CLASSIC) {
            throw CardException(
                CardException.WRONG_CARD_TYPE,
                "Kartu bukan MIFARE Classic (ditemukan: ${tag.tech})",
            )
        }

        try {
            gateway.connect(tag)
        } catch (e: Exception) {
            throw CardException.notFound("Kartu tidak bisa dibuka: ${e.message}")
        }

        connectedTag = tag
        authenticatedSectors.clear()

        return CardHandle(uid = tag.uid, tech = CardTech.MIFARE_CLASSIC)
    }

    override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean {
        require(key.size == SectorKeyProvider.KEY_LENGTH) {
            "Kunci sektor harus ${SectorKeyProvider.KEY_LENGTH} byte, dapat ${key.size}"
        }

        val tag = requireTag(handle)
        if (sector in authenticatedSectors) return true

        // ⭐ Key A dulu; kalau ditolak, coba Key B (seperti `loketIsMyCard`
        //   vendor yang fallback key1 → key2, dan Android MIFARE Classic
        //   mengizinkan autentikasi dengan kedua kunci).
        val ok = try {
            gateway.authenticateSector(tag, sector, key, keyTypeA = true)
        } catch (e: Exception) {
            false
        } ?: try {
            gateway.authenticateSector(tag, sector, key, keyTypeA = false)
        } catch (e: Exception) {
            false
        }

        if (ok) {
            authenticatedSectors.add(sector)
        }
        return ok
    }

    override fun readBlock(handle: CardHandle, block: Int): ByteArray {
        val tag = requireTag(handle)
        return try {
            gateway.readBlock(tag, block)
        } catch (e: Exception) {
            throw CardException.readFailed("Gagal membaca blok $block: ${e.message}")
        }
    }

    override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
        require(data.size == BLOCK_SIZE) {
            "Blok harus $BLOCK_SIZE byte, dapat ${data.size}"
        }

        // ⭐ TRAILER TIDAK BOLEH DITULIS — menimpa trailer = menghapus
        //   kunci sektor & access bits secara permanen.
        if (MifareLayout.isTrailer(block)) {
            throw CardException.writeFailed("Blok $block adalah trailer — tidak boleh ditulis")
        }

        val tag = requireTag(handle)
        return try {
            gateway.writeBlock(tag, block, data)
        } catch (e: Exception) {
            throw CardException.writeFailed("Gagal menulis blok $block: ${e.message}")
        }
    }

    override fun isPresent(handle: CardHandle): Boolean {
        val tag = connectedTag ?: return false
        if (!tag.uid.contentEquals(handle.uid)) return false
        return gateway.isConnected(tag)
    }

    /** Putuskan koneksi & bersihkan state auth. */
    fun release() {
        connectedTag?.let { runCatching { gateway.disconnect(it) } }
        connectedTag = null
        authenticatedSectors.clear()
    }

    private fun requireTag(handle: CardHandle): TagHandle {
        val tag = connectedTag
            ?: throw CardException.notFound("Tidak ada kartu yang terhubung")
        if (!tag.uid.contentEquals(handle.uid)) {
            throw CardException.notFound("Handle kartu tidak cocok dengan kartu terhubung")
        }
        return tag
    }

    companion object {
        /** Ukuran 1 blok MIFARE Classic. */
        const val BLOCK_SIZE = 16
    }
}