package id.mdd.ticketing.cardreadervendor

/**
 * ⭐ Timeout saat transfer USB reader.
 *
 * ⚠️ **Penting (insidensi 26 Nov 2026):** reader DECARD bisa *wedged* —
 *   bulk transfer tidak pernah membalas. Kalau pemanggil tidak punya batas
 *   waktu, thread membeku ⇒ pada device D2 Mini ini memicu **hang `adbd`**
 *   yang membuat ADB mati total dan hanya bisa dipulihkan dengan power-cycle.
 *
 * ⇒ **Setiap transfer WAJIB punya timeout**, dan timeout harus
 *   menghasilkan exception — bukan menunggu selamanya.
 */
class UsbTimeoutException(
    message: String = "Transfer USB reader melebihi batas waktu",
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * ⭐⭐ F8.2b — Transport USB untuk reader DECARD (`257B:A001`).
 *
 * Reader DECARD (vendor DC.Ltd, kode produk `DC4`) Vendor na USB host dengan
 * **3 endpoint** (terverifikasi di D2 Mini, 26 Nov 2026):
 * ```
 * UsbInterface[mId=0, mClass=11]            ← class SmartCard
 *   UsbEndpoint[mAddress=131, mMaxPacketSize=32]  ← bulk IN
 *   UsbEndpoint[mAddress=3,   mMaxPacketSize=32]  ← bulk OUT
 *   UsbEndpoint[mAddress=135, mMaxPacketSize=8]   ← interrupt
 * ```
 *
 * ⭐ **Frame D8 tidak boleh dimodifikasi.** Transport ini murni memindahkan
 *   byte — framing & checksum level protokol D8 menjadi tanggung jawab
 *   `libnative-lib.so` vendor (Opsi B1). Bukti: brute-force XOR/SUM pada
 *   frame yang tertangkap tidak cocok pada 6/6 frame.
 *
 * ⭐ **Semua operasi butuh `open()` lebih dulu**, dan setelah `close()`
 *   operasi ditolak dengan [IllegalStateException] — bukan diam-diam gagal.
 */
class UsbHostTransport(
    private val connection: UsbConnection,
    private val bulkInEndpoint: Int,
    private val bulkOutEndpoint: Int,
    private val interruptEndpoint: Int,
    private val interfaceId: Int = 0,
    private val readTimeoutMs: Int = DEFAULT_TIMEOUT_MS,
) {

    private var opened = false

    /** Reader sudah dibuka? */
    val isOpen: Boolean get() = opened

    /**
     * Klaim interface reader.
     *
     * @return true kalau interface berhasil diklaim.
     */
    fun open(): Boolean {
        if (opened) return true
        val claimed = connection.claimInterface(interfaceId, force = true)
        opened = claimed
        return claimed
    }

    /** Lepas interface & tutup koneksi. Aman dipanggil berulang. */
    fun close() {
        if (opened) {
            runCatching { connection.releaseInterface(interfaceId) }
            opened = false
        }
        runCatching { connection.close() }
    }

    /**
     * Kirim frame ke reader — **persis byte-per-byte**, tanpa modifikasi.
     *
     * @return true kalau seluruh frame terkirim.
     * @throws IllegalStateException kalau transport belum dibuka / sudah ditutup.
     */
    fun write(frame: ByteArray): Boolean {
        requireOpen()

        val sent = connection.bulkTransfer(
            endpoint = bulkOutEndpoint,
            buffer = frame,
            length = frame.size,
            offset = 0,
            timeoutMillis = readTimeoutMs,
            outEndpoint = true,
        )
        return sent == frame.size
    }

    /**
     * Baca balasan dari reader.
     *
     * @param maxBytes ukuran maksimum yang dibaca.
     * @return payload balasan, atau `null` kalau tidak ada data.
     * @throws UsbTimeoutException kalau reader tidak menjawab dalam batas waktu.
     */
    fun read(maxBytes: Int = DEFAULT_BUFFER_SIZE): ByteArray? {
        requireOpen()

        val buffer = ByteArray(maxBytes.coerceAtLeast(1))
        val n = connection.bulkTransfer(
            endpoint = bulkInEndpoint,
            buffer = buffer,
            length = buffer.size,
            offset = 0,
            timeoutMillis = readTimeoutMs,
        )

        if (n < 0) {
            throw UsbTimeoutException(
                "Bulk read dari reader gagal/timeout setelah ${readTimeoutMs}ms",
            )
        }
        if (n == 0) return null
        return buffer.copyOf(n)
    }

    /**
     * Baca lewat endpoint **interrupt** (status event reader).
     *
     * @return payload, atau `null` kalau tidak ada data.
     * @throws UsbTimeoutException kalau reader tidak menjawab dalam batas waktu.
     */
    fun readInterrupt(maxBytes: Int = INTERRUPT_BUFFER_SIZE): ByteArray? {
        requireOpen()

        val buffer = ByteArray(maxBytes.coerceAtLeast(1))
        val n = connection.interruptTransfer(
            endpoint = interruptEndpoint,
            buffer = buffer,
            length = buffer.size,
            timeoutMillis = readTimeoutMs,
        )

        if (n < 0) {
            throw UsbTimeoutException(
                "Interrupt read dari reader gagal/timeout setelah ${readTimeoutMs}ms",
            )
        }
        if (n == 0) return null
        return buffer.copyOf(n)
    }

    private fun requireOpen() {
        if (!opened) {
            throw IllegalStateException(
                "Transport USB reader belum dibuka — panggil open() dulu",
            )
        }
    }

    companion object {
        /** Batas waktu default transfer (ms). */
        const val DEFAULT_TIMEOUT_MS = 5_000

        /** Ukuran buffer baca default. */
        const val DEFAULT_BUFFER_SIZE = 256

        /** Ukuran buffer interrupt default. */
        const val INTERRUPT_BUFFER_SIZE = 8

        /**
         * VID:PID reader DECARD vendor (DC.Ltd).
         * Terverifikasi di D2 Mini: `mVendorId=9595 (0x257B)`,
         * `mProductId=40961 (0xA001)`, `manufacturerName=DC.Ltd`.
         */
        const val READER_VENDOR_ID = 0x257B
        const val READER_PRODUCT_ID = 0xA001
    }
}
