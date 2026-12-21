package id.mdd.ticketing.shared.network

import android.content.Context
import id.mdd.ticketing.shared.api.ApiEnvelope
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import okhttp3.MediaType.Companion.toMediaType
import java.util.concurrent.TimeUnit

/**
 * ⭐ Pabrik Retrofit untuk device.
 *
 * ⚠️ `baseUrl` WAJIB berakhir dengan `/` (konvensi Retrofit).
 */
object ApiClientFactory {

    /**
     * Header device. ⭐ Device token dikirim sebagai header **dan** body
     * (device existing mengirim kredensial di body `debug_token`).
     */
    class DeviceHeaderInterceptor(
        private val tokenProvider: () -> String,
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
            val token = tokenProvider()
            val request = if (token.isBlank()) {
                chain.request()
            } else {
                chain.request().newBuilder()
                    .addHeader("X-Device-Token", token)
                    .build()
            }
            return chain.proceed(request)
        }
    }

    val json: Json = Json {
        ignoreUnknownKeys = true      // server boleh menambah field baru
        explicitNulls = false
        coerceInputValues = true
        encodeDefaults = true
    }

    fun okHttp(
        tokenProvider: () -> String = { "" },
        debug: Boolean = false,
        context: Context? = null,
    ): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .addInterceptor(DeviceHeaderInterceptor(tokenProvider))
        .apply {
            // ⭐ Trust CA internal (bundled) + system CA. Tanpa ini HTTPS ke
            // server klien gagal di tablet (CA user tidak bisa di-install).
            if (context != null) {
                val tm = DeviceSsl.trustManager(context)
                sslSocketFactory(DeviceSsl.socketFactory(context), tm)
            }
            if (debug) {
                addInterceptor(
                    HttpLoggingInterceptor().apply {
                        level = HttpLoggingInterceptor.Level.BASIC
                    }
                )
            }
        }
        .build()

    fun retrofit(
        baseUrl: String,
        client: OkHttpClient,
    ): Retrofit {
        require(baseUrl.isNotBlank()) { "baseUrl belum diisi" }
        require(baseUrl.endsWith("/")) { "baseUrl WAJIB berakhir dengan '/': $baseUrl" }

        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
    }
}
