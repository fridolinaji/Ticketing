package id.mdd.ticketing.shared.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * ⭐ Envelope respons prepaid/loket.
 *
 * Bentuk: `{ "data": T, "response": {...}, "errors": [...] }`
 *
 * ⚠️ Client HANYA mem-parse body bila HTTP == 200. Karena itu error bisnis
 * (kartu tidak ditemukan / expired / dana kurang) TIDAK boleh jadi 4xx/5xx —
 * server mengirim HTTP 200 + `response.code`.
 */
@Serializable
data class ApiEnvelope<T>(
    @SerialName("data") val data: T? = null,
    @SerialName("response") val response: ApiResponse? = null,
    @SerialName("errors") val errors: List<ApiError> = emptyList(),
)

@Serializable
data class ApiResponse(
    @SerialName("code") val code: Int = 0,
    @SerialName("message") val message: String = "",
    @SerialName("host_timestamp") val hostTimestamp: String = "",
    @SerialName("ip") val ip: String = "",
    @SerialName("latency") val latency: Double = 0.0,
)

@Serializable
data class ApiError(
    @SerialName("source") val source: ApiErrorSource? = null,
    @SerialName("details") val details: List<String> = emptyList(),
)

@Serializable
data class ApiErrorSource(
    @SerialName("parameter") val parameter: String = "",
)
