package id.mdd.ticketing.cardreadervendor

import id.mdd.ticketing.shared.card.CardHandle
import id.mdd.ticketing.shared.card.CardTech

/**
 * ⭐⭐⭐ SEAM — satu-satunya titik yang boleh menyentuh SDK reader vendor.
 *
 * ⭐ **Aturan keras (keputusan Aji, Sesi 54):**
 * **Hardware reader tidak diganti, hanya software-nya yang dibangun ulang.**
 * Auth Crypto1 MIFARE dikerjakan **firmware reader**, sehingga SDK reader yang
 * kompatibel dengan hardware itu WAJIB dipakai. Karena itu:
 *
 *  - Semua kode di modul ini **TIDAK BOLEH** dipakai di luar modul ini.
 *  - Modul lain (gate, loket, shared) **HANYA** boleh bicara ke
 *    [id.mdd.ticketing.shared.card.CardReader] — interface milik kita.
 *  - Bila lisensi atau versi SDK berubah, **hanya modul ini** yang diganti;
 *    seluruh logika kartu, alur gate/loket, dan kontrak API tetap utuh.
 *
 * ⭐ Implementasi konkret [VendorReaderBridge] butuh **file SDK reader**
 * (jar/aar + `.so`) dari pemasok hardware. Modul ini sengaja dikompilasi
 * **tanpa** SDK tersebut: implementasinya memakai reflection, sehingga
 * modul tetap build di environment yang belum menerima SDK.
 */
interface VendorReaderBridge {

    /** Aktifkan reader & muat kunci kartu. [debugResponse] dari key ceremony server. */
    fun activate(debugResponse: String): Boolean

    /** Cari kartu. Null kalau tidak ada. */
    fun findCard(timeoutMs: Int): CardHandle?

    /** Autentikasi sektor dengan kunci 6 byte. */
    fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean

    /** Baca blok 16 byte. */
    fun readBlock(handle: CardHandle, block: Int): ByteArray

    /** Tulis blok 16 byte. */
    fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean

    /** Kartu masih di posisi? */
    fun isPresent(handle: CardHandle): Boolean

    /** Releases resources reader. */
    fun close()
}

/**-mapping dari kelas vendor ke model kita. */
internal object VendorTechMapper {
    fun fromVendorName(name: String?): CardTech = when {
        name == null -> CardTech.UNKNOWN
        name.contains("MifareClassic", ignoreCase = true) -> CardTech.MIFARE_CLASSIC
        name.contains("Desfire", ignoreCase = true) -> CardTech.DESFIRE
        else -> CardTech.UNKNOWN
    }
}
