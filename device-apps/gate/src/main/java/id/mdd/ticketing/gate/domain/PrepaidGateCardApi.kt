package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.GateCardData
import id.mdd.ticketing.shared.api.GateCardDeductRequest
import id.mdd.ticketing.shared.api.GateCardInquiryRequest
import id.mdd.ticketing.shared.api.GateCardRollbackRequest
import id.mdd.ticketing.shared.api.PrepaidApi

/**
 * ⭐⭐⭐ ADAPTER API KARTU — Retrofit `PrepaidApi` → [GateCardApi].
 *
 * ⭐ Endpoint `dolan/v1/card/inquiry`, `.../deduct`, `.../rollback` (prefix
 * relatif ke base URL device),
 * middleware `device.auth` ⇒ merchant & `kode_gate` ditentukan server.
 */
class PrepaidGateCardApi(
    private val api: PrepaidApi,
) : GateCardApi {

    override suspend fun cardInquiry(
        body: GateCardInquiryRequest,
    ): ApiEnvelope<GateCardData> = api.cardInquiry(body)

    override suspend fun cardDeduct(
        body: GateCardDeductRequest,
    ): ApiEnvelope<GateCardData> = api.cardDeduct(body)

    override suspend fun cardRollback(
        body: GateCardRollbackRequest,
    ): ApiEnvelope<GateCardData> = api.cardRollback(body)
}
