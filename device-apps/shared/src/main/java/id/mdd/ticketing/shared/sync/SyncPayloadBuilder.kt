package id.mdd.ticketing.shared.sync

/**
 * ⭐ Pembentuk payload batch — logika MURNI (tanpa Android/Room) supaya
 * bisa diuji tanpa perangkat.
 *
 * Aturan batching (harus sama dengan server):
 *  - satu `batch_ref` = satu batch yang dikirim utuh
 *  - `reff_no` unik per item; kalau item dengan `reff_no` sama muncul lagi
 *    di batch berbeda, server TIDAK menghitungnya dua kali (idempotensi
 *    level item). Device tetap boleh mengirimnya — server yang mengabaikan.
 */
object SyncPayloadBuilder {

    /**
     * Build request batch dari daftar item.
     *
     * @param items item antrean, sudah terurut
     */
    fun buildBatch(
        mid: String,
        tid: String,
        deviceId: String,
        batchRef: String,
        items: List<SyncBatchItem>,
    ): SyncBatchRequest = SyncBatchRequest(
        mid = mid,
        tid = tid,
        deviceId = deviceId,
        batchRef = batchRef,
        items = items,
    )

    /**
     * Kelompokkan item menjadi beberapa batch berdasarkan `batchRef`.
     *
     * ⭐ Dipakai device yang menyimpan antrean dalam satu tabel dan mengirim
     *   bertahap (mis. 50 item per request) untuk_payload tidak terlalu besar.
     *
     * @param maxItemsPerBatch batas item per batch
     */
    fun chunk(
        items: List<SyncBatchItem>,
        batchRef: String,
        maxItemsPerBatch: Int = 50,
    ): List<Pair<String, List<SyncBatchItem>>> {
        require(maxItemsPerBatch > 0) { "maxItemsPerBatch harus > 0" }
        if (items.isEmpty()) return emptyList()

        return items.chunked(maxItemsPerBatch).mapIndexed { index, chunk ->
            // ⭐ batch_ref harus UNIK per request. suffix dipakai supaya
            //   pecahan batch tidak bentrok dengan batch_ref aslinya.
            val ref = if (items.size <= maxItemsPerBatch) {
                batchRef
            } else {
                "$batchRef-$index"
            }
            ref to chunk
        }
    }
}
