package id.mdd.ticketing.shared.sync

import id.mdd.ticketing.shared.api.TicketingCode
import id.mdd.ticketing.shared.sync.db.MasterGateEntity
import id.mdd.ticketing.shared.sync.db.MasterProductEntity
import id.mdd.ticketing.shared.sync.db.MasterTerminalEntity
import id.mdd.ticketing.shared.sync.db.OfflineQueueItem
import id.mdd.ticketing.shared.sync.db.SyncDao

/**
 * ⭐ Orkestrator sinkronisasi device.
 *
 * TIGA responsibility:
 *  1. **Antrean offline** — catat operasi yang sudah dilakukan di kartu
 *     supaya ledger server bisa direkonsiliasi saat online lagi.
 *  2. **Cache master data** — gate 100% offline ⇒ semua data master
 *     (gate, produk, terminal) harus ada di device sebelum melayani pelanggan.
 *  3. **Flush** — kirim antrean ke server, tandai yang berhasil.
 *
 * ⭐ Aturan penting:
 *  - Device yang offline **sudah menulis kartunya**. Antrean ini tidak
 *    mengulang operasi pada kartu, hanya merekonsiliasi ledger server.
 *  - Kalau jaringan gagal, item **tetap pending** (tidak ditandai failed)
 *    supaya dicoba lagi di kesempatan berikutnya.
 *  - Server-side idempotensi (batch_ref + reff_no) membuat pengiriman ulang
 *    aman.
 */
class SyncManager(
    private val dao: SyncDao,
    private val api: SyncApi,
) {

    // ── 1. antrean offline ────────────────────────────────────────────────

    /**
     * Masukkan item ke antrean offline.
     *
     * @param batchRef kelompok batch; item dengan reff_no sama tidak boleh
     *        masuk dua kali.
     */
    suspend fun enqueue(
        type: String,
        cardNumber: String,
        amount: Int,
        reffNo: String,
        batchRef: String,
    ): Long = dao.insert(
        OfflineQueueItem(
            batchRef = batchRef,
            type = type,
            cardNumber = cardNumber,
            amount = amount,
            reffNo = reffNo,
            createdAt = System.currentTimeMillis(),
        )
    )

    /** Jumlah item yang belum terkirim. */
    suspend fun pendingCount(): Int = dao.countByState(OfflineQueueItem.STATE_PENDING)

    // ── 2. cache master data ─────────────────────────────────────────────

    /**
     * Tarik master data dari server dan ganti cache lokal.
     *
     * @return jumlah gate yang tersimpan
     */
    suspend fun syncMaster(mid: String, tid: String = ""): Int {
        val envelope = api.master(SyncMasterRequest(mid = mid, tid = tid))
        val data = envelope.data ?: return 0

        dao.replaceMasterData(
            gates = data.gates.map {
                MasterGateEntity(
                    kodeGate = it.kodeGate,
                    nameGate = it.nameGate,
                    quantity = it.quantity,
                    price = it.price,
                    productCode = it.productCode,
                )
            },
            products = data.products.map {
                MasterProductEntity(
                    code = it.code,
                    name = it.name,
                    price = it.price,
                    deposit = it.deposit,
                    duration = it.duration,
                )
            },
            terminals = data.terminals.map {
                MasterTerminalEntity(
                    terminal = it.terminal,
                    name = it.name,
                    type = it.type,
                    online = it.online,
                )
            },
        )

        return data.gates.size
    }

    // ── 3. flush antrean ──────────────────────────────────────────────────

    /**
     * Kirim antrean pending ke server.
     *
     * @return ringkasan hasil flush
     */
    suspend fun flush(mid: String, tid: String, deviceId: String): FlushResult {
        val pending = dao.pending()
        if (pending.isEmpty()) {
            return FlushResult(sent = 0, rejected = 0, failedItems = 0, hasFailure = false)
        }

        var sent = 0
        var rejected = 0
        var failed = 0

        // ⭐ group per batch_ref — server memproses satu batch_ref sebagai satu unit
        val grouped = pending.groupBy { it.batchRef }

        for ((batchRef, items) in grouped) {
            val request = SyncPayloadBuilder.buildBatch(
                mid = mid,
                tid = tid,
                deviceId = deviceId,
                batchRef = batchRef,
                items = items.map {
                    SyncBatchItem(
                        type = it.type,
                        cardNumber = it.cardNumber,
                        amount = it.amount,
                        reffNo = it.reffNo,
                    )
                },
            )

            val envelope = try {
                api.batch(request)
            } catch (e: Exception) {
                // ⭐ Jaringan/server error → item TETAP pending untuk dicoba lagi.
                failed += items.size
                continue
            }

            val code = envelope.response?.code ?: TicketingCode.ERROR_UNKNOWN
            if (code != TicketingCode.NO_ERROR) {
                // ⭐ Server menolak batch (bukan error jaringan) → tandai failed
                //    supaya tidak mengulang tanpa batas.
                dao.markState(
                    items.map { it.id },
                    OfflineQueueItem.STATE_FAILED,
                    envelope.response?.message ?: "Sync ditolak server",
                )
                failed += items.size
                continue
            }

            val response = envelope.data
            val results = response?.results.orEmpty()
            val okIds = mutableListOf<Long>()
            val failIds = mutableListOf<Long>()

            items.forEachIndexed { index, item ->
                val result = results.getOrNull(index)
                if (result != null && result.code != TicketingCode.NO_ERROR) {
                    failIds += item.id
                    rejected++
                } else {
                    okIds += item.id
                    sent++
                }
            }

            if (okIds.isNotEmpty()) {
                dao.markState(okIds, OfflineQueueItem.STATE_SENT)
            }
            if (failIds.isNotEmpty()) {
                dao.markState(failIds, OfflineQueueItem.STATE_FAILED, "Item ditolak server")
            }
        }

        return FlushResult(
            sent = sent,
            rejected = rejected,
            failedItems = failed,
            hasFailure = failed > 0,
        )
    }

    /** Bersihkan item yang sudah terkirim. */
    suspend fun purgeSent(): Int {
        val before = dao.countByState(OfflineQueueItem.STATE_SENT)
        dao.deleteByState(OfflineQueueItem.STATE_SENT)
        return before
    }
}

/** Ringkasan hasil flush antrean. */
data class FlushResult(
    /** Item yang berhasil dikirim & diterima server. */
    val sent: Int,
    /** Item yang ditolak server (mis. kartu tidak ditemukan). */
    val rejected: Int,
    /** Item yang gagal terkirim (jaringan / server menolak batch). */
    val failedItems: Int,
    /** true bila ada item yang gagal — pemanggil boleh menjadwalkan retry. */
    val hasFailure: Boolean,
)
