package id.mdd.ticketing.cardreadervendor

/**
 * ⭐ **Abstraksi koneksi USB** — supaya logika transport bisa diuji tanpa
 * hardware dan tanpa Android framework.
 *
 * Implementasi produksi: [AndroidUsbConnection] (membungkus
 * `android.hardware.usb.UsbDeviceConnection`).
 * Implementasi test: fake di `UsbHostTransportTest`.
 *
 * ⭐ **Semua method boleh melempar exception** — pemanggil wajib
 * memakai `try/catch` dan **tidak boleh** mengabaikan; reader bisa wedged.
 */
interface UsbConnection {

    /**
     * Klaim interface reader. `force = true` melepas klaim owner lain dulu.
     *
     * @return true kalau interface berhasil diklaim.
     */
    fun claimInterface(iface: Int, force: Boolean): Boolean

    /** Lepas interface. Aman dipanggil walau belum diklaim. */
    fun releaseInterface(iface: Int)

    /**
     * Bulk transfer ke endpoint **OUT** (menulis ke device).
     *
     * @return jumlah byte yang benar-benar dikirim, atau nilai negatif
     *         kalau gagal.
     */
    fun bulkTransfer(
        endpoint: Int,
        buffer: ByteArray,
        length: Int,
        offset: Int,
        timeoutMillis: Int,
        outEndpoint: Boolean,
    ): Int

    /**
     * Bulk transfer dari endpoint **IN** (membaca dari device).
     *
     * @return jumlah byte yang dibaca, 0 kalau tidak ada data, atau nilai
     *         negatif kalau gagal.
     */
    fun bulkTransfer(
        endpoint: Int,
        buffer: ByteArray,
        length: Int,
        offset: Int,
        timeoutMillis: Int,
    ): Int

    /**
     * Transfer pada endpoint **interrupt**.
     *
     * @return jumlah byte yang dibaca, atau nilai negatif kalau gagal.
     */
    fun interruptTransfer(
        endpoint: Int,
        buffer: ByteArray,
        length: Int,
        timeoutMillis: Int,
    ): Int

    /** Tutup koneksi. */
    fun close()
}
