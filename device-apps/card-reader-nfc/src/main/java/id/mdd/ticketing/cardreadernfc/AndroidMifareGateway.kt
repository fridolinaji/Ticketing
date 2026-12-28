package id.mdd.ticketing.cardreadernfc

import android.nfc.Tag
import android.nfc.tech.MifareClassic
import android.os.Handler
import android.os.Looper
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * ⭐ Implementasi produksi [MifareGateway] di atas `android.nfc.tech.MifareClassic`.
 *
 * Ini adalah **satu-satunya** kelas di modul ini yang menyentuh API Android
 * NFC. Semua logika lain ([NfcCardReader], [SectorKeyProvider])depends pada
 * interface, sehingga bisa diuji tanpa perangkat.
 *
 * ⚠️ `MifareClassic` hanya tersedia bila perangkat punya NFC controller
 *    yang mendukung MIFARE Classic — di tablet SUNMI T2mini inizulal TRUE
 *    (`feature:com.nxp.mifare`).
 */
class AndroidMifareGateway(
    private val tagProvider: TagProvider,
    /**
     * ⭐⭐⭐ DYNAMIC READER (28 Des 2026) — apakah NFC bisa dipakai di
     * perangkat ini? (default `true` supaya fake di test tetap jalan).
     */
    private val availability: () -> Boolean = { true },
) : MifareGateway {

    /**
     * ⭐ NFC bisa dibaca MIFARE Classic di perangkat ini?
     *
     * ⭐ T2mini: adapter **ada** tapi `isReaderOptionSupported = false`
     * ⇒ **tidak** ⇒ rantai transport otomatis melewati jalur ini.
     */
    override fun isAvailable(): Boolean = runCatching { availability() }.getOrDefault(false)

    /** Sumber tag — biasanya reader mode yang diaktifkan [NfcReaderFactory]. */
    fun interface TagProvider {
        /** Tunggu tag; `null` bila timeout. */
        fun await(timeoutMs: Int): Tag?
    }

    private val pending = ArrayBlockingQueue<Tag>(1)

    @Volatile
    private var connectedTag: MifareClassic? = null

    @Throws(IOException::class)
    override fun awaitTag(timeoutMs: Int): TagHandle? {
        val tag = tagProvider.await(timeoutMs) ?: return null
        val kind = when {
            MifareClassic.get(tag) != null -> CardTechKind.MIFARE_CLASSIC
            else -> CardTechKind.UNKNOWN
        }
        return TagHandle(
            uid = tag.id ?: ByteArray(0),
            tech = kind,
            raw = tag,
        )
    }

    @Throws(IOException::class)
    override fun connect(tag: TagHandle) {
        val raw = tag.raw as? Tag ?: throw IOException("Tag Android tidak tersedia")
        val classic = MifareClassic.get(raw) ?: throw IOException("Tag bukan MIFARE Classic")
        classic.connect()
        connectedTag = classic
        pending.offer(raw)
    }

    override fun disconnect(tag: TagHandle) {
        runCatching { connectedTag?.close() }
        connectedTag = null
        pending.poll()
    }

    @Throws(IOException::class)
    override fun authenticateSector(
        tag: TagHandle,
        sector: Int,
        key: ByteArray,
        keyTypeA: Boolean,
    ): Boolean {
        val classic = connectedTag ?: return false
        return if (keyTypeA) {
            classic.authenticateSectorWithKeyA(sector, key)
        } else {
            classic.authenticateSectorWithKeyB(sector, key)
        }
    }

    @Throws(IOException::class)
    override fun readBlock(tag: TagHandle, block: Int): ByteArray {
        val classic = connectedTag ?: throw IOException("Kartu tidak terhubung")
        return classic.readBlock(block)
    }

    @Throws(IOException::class)
    override fun writeBlock(tag: TagHandle, block: Int, data: ByteArray): Boolean {
        val classic = connectedTag ?: throw IOException("Kartu tidak terhubung")
        classic.writeBlock(block, data)
        return true
    }

    override fun isConnected(tag: TagHandle): Boolean {
        val classic = connectedTag ?: return false
        return runCatching { classic.isConnected }.getOrDefault(false)
    }

    companion object {
        /**
         * Tag provider yang menunggu tag lewat [NfcReaderFactory].
         */
        fun fromFactory(factory: NfcReaderFactory): AndroidMifareGateway =
            AndroidMifareGateway(
                tagProvider = { timeoutMs -> factory.awaitTag(timeoutMs) },
                availability = { factory.isReaderModeSupported() },
            )
    }
}

/**
 * ⭐ Pabrik reader mode — mengaktifkan `NfcAdapter.enableReaderMode` dan
 * meneruskan tag ke antrean.
 *
 * ⚠️ Kenapa `enableReaderMode`, bukan dispatch biasa?
 * `dumpsys nfc` di tablet ini menunjukkan `mEnableReader = false` dan
 * `Default route: secure element` — sehingga dispatch `TAG_DISCOVERED`
 * bisa dialihkan ke secure element dan receiver kita **tidak dipanggil**.
 * Reader mode memaksa controller jadi mode reader dan tag masuk ke app.
 */
class NfcReaderFactory(
    private val adapter: android.nfc.NfcAdapter?,
    private val activity: android.app.Activity?,
    private val handler: Handler = Handler(Looper.getMainLooper()),
) {
    private val queue = ArrayBlockingQueue<Tag>(4)
    private val active = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Aktifkan reader mode.
     *
     * ⚠️ `Activity` **wajib** ada untuk reader mode: API Android
     * `enableReaderMode(Activity, ReaderCallback, int, Bundle)` mengikat
     * reader mode ke siklus hidup activity — hanya aktif selama activity
     * berada di depan. Ini justru yang kita mau: tag harus masuk ke app
     * loket, bukan ke secure element.
     *
     * ⚠️ Tablet T2mini `isReaderOptionSupported = false` ⇒ jalur ini tidak
     *   dipakai; sebagai gantinya dipakai jalur **dispatch**
     *   (`NfcTagSource`), persis seperti vendor `isodepDriver`.
     */
    /**
     * ⭐ Reader mode MIFARE Classic didukung perangkat ini?
     *
     * ⭐ T2mini ⇒ **false** (controller ROM untuk SIM/eSE) ⇒ jalur NFC
     * otomatis dilewati oleh rantai transport.
     */
    fun isReaderModeSupported(): Boolean {
        val a = adapter ?: return false
        return runCatching { a.isReaderOptionSupported }.getOrDefault(false)
    }

    fun enable(): Boolean {
        val nfc = adapter ?: return false
        if (!nfc.isEnabled) return false
        // ⚠️ API Android mengikat reader mode ke activity; tanpa activity
        //   `enableReaderMode` tidak bisa dipakai.
        val act = activity ?: return false
        val flags = android.nfc.NfcAdapter.FLAG_READER_NFC_A or
            android.nfc.NfcAdapter.FLAG_READER_NFC_B or
            android.nfc.NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
        return try {
            nfc.enableReaderMode(
                act,
                { tag ->
                    runCatching { queue.offer(tag) }
                },
                flags,
                null,
            )
            active.set(true)
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Matikan reader mode.
     *
     * ⚠️ `disableReaderMode` juga menerima `Activity` — passing `null` akan
     * melempar `NullPointerException` dari framework.
     */
    fun disable() {
        if (!active.getAndSet(false)) return
        val act = activity
        if (act != null) runCatching { adapter?.disableReaderMode(act) }
    }

    /**
     * Tunggu tag masuk.
     *
     * ⚠️ Cukup `queue.poll(timeout)` langsung — tidak perlu thread +
     * `CountDownLatch` (versi sebelumnya membuat thread baru tiap panggilan
     * sehingga bisa bocor saat kartu dicabut berulang kali).
     */
    fun awaitTag(timeoutMs: Int): Tag? =
        try {
            queue.poll(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
}
