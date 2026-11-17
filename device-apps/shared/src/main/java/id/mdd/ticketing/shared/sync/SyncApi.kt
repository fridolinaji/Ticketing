package id.mdd.ticketing.shared.sync

import id.mdd.ticketing.shared.api.ApiEnvelope
import retrofit2.http.Body
import retrofit2.http.POST

/**
 * ⭐ API sinkronisasi device (F3) — padanan persis endpoint server.
 *
 * Server: `backend/routes/sync.php`
 */
interface SyncApi {

    /** Master data untuk device offline (gate, produk, terminal). */
    @POST("api/v1/sync/master")
    suspend fun master(@Body body: SyncMasterRequest): ApiEnvelope<MasterDataResponse>

    /**
     * Kirim antrean offline.
     *
     * ⭐ Idempoten di server: `batch_ref` sama tidak diproses dua kali,
     * dan `reff_no` sama (bahkan di batch berbeda) tidak recounted.
     */
    @POST("api/v1/sync/batch")
    suspend fun batch(@Body body: SyncBatchRequest): ApiEnvelope<SyncBatchResponse>

    /** Status sinkron terakhir sebuah device. */
    @POST("api/v1/sync/status")
    suspend fun status(@Body body: SyncStatusRequest): ApiEnvelope<SyncStatusResponse>
}
