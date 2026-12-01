package id.mdd.ticketing.gate.domain

import android.content.Context
import android.util.Log
import id.mdd.ticketing.bridge.gate.BarrierService
import id.mdd.ticketing.gate.hardware.GateBarrierProtocol

/**
 * ⭐⭐⭐ PEMBUKA PALANG — adapter untuk [GateCardCoordinator].
 *
 * ⭐ **Protokol gerbang dipakai ulang byte-per-byte**
 * (`gate/hardware/GateBarrierProtocol.kt`) lewat [BarrierService] — file ini
 * **tidak** menulis ulang format perintah/respons.
 *
 * ⭐⭐⭐ Aturan penting (lihat `GateCardCoordinator`):
 * - Palang **hanya** dibuka setelah potong saldo di kartu sukses.
 * - Kalau palang gagal ⇒ coordinator melakukan **refund ke kartu**.
 * - Palang **tidak boleh** menunggu server.
 *
 * ⭐ Channel default = 1 (relay pertama). `GateBarrierProtocol` mendukung
 * channel 1..4 (`CHANNEL_COUNT`).
 */
object GateBarrierController {

    private const val TAG = "GateBarrier"

    /** Channel relay yang dipakai untuk buka palang. */
    const val DEFAULT_CHANNEL = 1

    /**
     * ⭐ Transport serial ke papan relay gerbang.
     *
     * Default = **tidak ada** (null) ⇒ `open()` mengembalikan false.
     *
     * ⚠️ Fail-closed: kalau transport tidak terpasang, `open()` = false ⇒
     * coordinator akan **refund ke kartu**. Itu perilaku yang AMAN
     * (tidak ada saldo hilang tanpa palang terbuka).
     *
     * Cara memasang: dipanggil dari setup/installer gerbang saat
     * mendeteksi port serial/SDK papan relay.
     */
    @Volatile
    var transport: BarrierService.Transport? = null

    /**
     * ⭐ Buka palang.
     *
     * @return true kalau palang **terbuka** (respons gerbang sukses).
     */
    fun open(context: Context, channel: Int = DEFAULT_CHANNEL): Boolean {
        val tr = transport
        if (tr == null) {
            Log.w(TAG, "transport palang belum dipasang — palang TIDAK dibuka")
            return false
        }
        return try {
            val service = BarrierService(tr)
            val ok = service.open(channel)
            Log.i(TAG, "buka palang channel=$channel -> $ok")
            ok
        } catch (t: Throwable) {
            Log.e(TAG, "gagal buka palang: ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    /**
     * ⭐ Tutup palang (untuk siklus berikutnya).
     */
    fun close(context: Context, channel: Int = DEFAULT_CHANNEL): Boolean {
        val tr = transport ?: return false
        return try {
            BarrierService(tr).close(channel)
        } catch (t: Throwable) {
            Log.e(TAG, "gagal tutup palang: ${t.message}")
            false
        }
    }
}
