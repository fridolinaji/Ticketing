package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.GateCardData
import id.mdd.ticketing.shared.api.GateCardDeductRequest
import id.mdd.ticketing.shared.api.GateCardInquiryRequest
import id.mdd.ticketing.shared.api.GateCardRollbackRequest

/**
 * ⭐⭐⭐ API KARTU UNTUK DEVICE GATE — server-authoritative.
 *
 * ⭐ Antarmuka kecil supaya bisa di-fake di unit test (tidak perlu HTTP
 * server sungguhan). Implementasi produksi: adapter ke `PrepaidApi`
 * (Retrofit) — lihat `PrepaidGateCardApi`.
 *
 * ⭐ Semua endpoint memakai prefix `dolan/v1` dan `device.auth` ⇒ server
 * yang menentukan `kode_gate` (mapping terminal), bukan payload device.
 */
interface GateCardApi {
    /** ⭐ Baca saldo bucket gate — tidak mengubah apa pun. */
    suspend fun cardInquiry(body: GateCardInquiryRequest): ApiEnvelope<GateCardData>

    /**
     * ⭐ Potong saldo SERVER.
     *
     * ⭐ `data.may_open_barrier == true` ⇒ palang BOLEH dibuka.
     * `false` (atau exception) ⇒ palang TIDAK boleh dibuka.
     */
    suspend fun cardDeduct(body: GateCardDeductRequest): ApiEnvelope<GateCardData>

    /** ⭐ Rollback — palang gagal dibuka ⇒ kembalikan saldo ke bucket yang sama. */
    suspend fun cardRollback(body: GateCardRollbackRequest): ApiEnvelope<GateCardData>
}
