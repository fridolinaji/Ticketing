package id.mdd.ticketing.cardreadernfc

import java.io.IOException

/**
 * ⭐ Gateway ke lapisan NFC Android — interface kecil yang bisa di-fake.
 *
 * Tujuannya: [NfcCardReader] (adapter `CardReader` milik kita) bisa diuji
 * penuh **tanpa perangkat**, karena seluruh detail Android
 * (`MifareClassic`, `Tag`, `NfcAdapter`) tersembunyi di balik interface ini.
 *
 * Implementasi produksi: [AndroidMifareGateway].
 */
interface MifareGateway {

    /**
     * Tunggu tag kartu.
     *
     * @param timeoutMs batas tunggu
     * @return tag yang ditemukan, atau `null` bila tidak ada
     */
    /**
     * ⭐⭐⭐ DYNAMIC READER (28 Des 2026) — apakah NFC bisa dipakai di
     * perangkat ini?
     *
     * ⚠️ Tablet SUNMI T2mini: `NfcAdapter.isReaderOptionSupported()` =
     * **false** (controller ROM dikonfigurasi untuk SIM/eSE) ⇒ NFC **tidak**
     * bisa membaca MIFARE Classic di sana, walau adapter-nya ada.
     *
     * Default `true` supaya fake gateway di test tidak perlu adaptasi.
     */
    fun isAvailable(): Boolean = true

    @Throws(IOException::class)
    fun awaitTag(timeoutMs: Int): TagHandle?

    /** Hubungkan ke kartu. */
    @Throws(IOException::class)
    fun connect(tag: TagHandle)

    /** Putuskan koneksi. */
    fun disconnect(tag: TagHandle)

    /**
     * Autentikasi Crypto1 satu sektor.
     *
     * @param keyTypeA `true` = Key A, `false` = Key B
     * @return `true` bila autentikasi sukses
     */
    @Throws(IOException::class)
    fun authenticateSector(tag: TagHandle, sector: Int, key: ByteArray, keyTypeA: Boolean): Boolean

    /** Baca 1 blok (16 byte). */
    @Throws(IOException::class)
    fun readBlock(tag: TagHandle, block: Int): ByteArray

    /** Tulis 1 blok (16 byte). */
    @Throws(IOException::class)
    fun writeBlock(tag: TagHandle, block: Int, data: ByteArray): Boolean

    /** Kartu masih terhubung & terbaca? */
    fun isConnected(tag: TagHandle): Boolean
}

/**
 * ⭐ Tag kartu — representasi minimal dari `android.nfc.Tag`.
 *
 * Menyimpan UID + tagTek dan objek tag Android asli (nullable agar bisa
 * dipakai di unit test tanpa perangkat).
 */
data class TagHandle(
    val uid: ByteArray,
    val tech: CardTechKind,
    val raw: Any? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TagHandle) return false
        return tech == other.tech && uid.contentEquals(other.uid)
    }

    override fun hashCode(): Int = 31 * uid.contentHashCode() + tech.hashCode()
}

/** Teknologi kartu yang kita dukung. */
enum class CardTechKind {
    MIFARE_CLASSIC,
    DESFIRE,
    UNKNOWN,
}
