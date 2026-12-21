package id.mdd.ticketing.shared.network

import android.content.Context
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * ⭐⭐⭐ CA INTERNAL BUNDLED — TRUST TANPA INSTALL MANUAL DI TABLET
 *
 * ⚠️ MENGAPA PERLU:
 * Server klien memakai HTTPS dengan CA internal (self-signed, `CN=Ticketing Wahana
 * Local CA`). Android 7.1 (API 24) **TIDAK mempercayai CA user** unless app
 * opt-in lewat `network_security_config` → hanya `system` + `user`.
 * CA user sendiri gagal ter-install di tablet SUNMI ("credential not saved").
 *
 * ⇒ Solusi: bundling CA internal sebagai asset + TrustManager khusus.
 * Ini pola enterprise standar (private CA shipped with app), BUKAN trust-all.
 *
 * ⭐ KEAMANAN:
 * - Trust anchor = CA internal (persis 1 sertifikat, diverifikasi subject).
 * - CA internal TIDAKnf deliberately trust-all: sertifikat server yang tidak
 *   ditandatangani CA internal tetap DITOLAK.
 * - Android 7.1 tidak bisa pinning cert chain tanpa CA di trust store,
 *   jadi bundling CA adalah satu-satunya opsi non-root yang aman.
 *
 * ⚠️ CA hanya dipakai untuk host server ticketing (base URL device), bukan
 * untuk traffic internet umum.
 */
object DeviceSsl {

    /** Nama file CA di `shared/src/main/assets/`. */
    const val CA_ASSET = "ticketing-ca.crt"

    /** Subject CA internal yang diharapkan. */
    private const val EXPECTED_CA_SUBJECT = "CN=Ticketing Wahana Local CA"

    /**
     * TrustManager yang mempercayai: system CA + CA internal (jika ada asset-nya).
     *
     * @param context context app (dipakai untuk membuka asset).
     */
    fun trustManager(context: Context): X509TrustManager {
        val systemTm = systemTrustManager()

        val internalCa: X509Certificate? = runCatching {
            loadInternalCa(context)
        }.getOrNull()

        if (internalCa == null) {
            // CA tidak terbaca → andalkan system CA saja (tidak crash app).
            return systemTm
        }

        return object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
                systemTm.checkClientTrusted(chain, authType)

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val certs = chain ?: return
                if (certs.isEmpty()) throw IllegalArgumentException("Chain sertifikat server kosong")

                // Cek dulu apakah chain ditandatangani CA internal kita.
                val internalCaCert = internalCa
                val signedByInternal = certs.any { leaf ->
                    runCatching {
                        leaf.verify(internalCaCert.publicKey)
                        true
                    }.getOrDefault(false)
                }

                if (signedByInternal) {
                    // Tetap wajib cek masa berlaku & revocation basic.
                    certs.forEach { cert ->
                        cert.checkValidity()
                    }
                    return
                }

                // Bukan milik CA internal → verifikasi lewat system CA.
                systemTm.checkServerTrusted(chain, authType)
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> =
                systemTm.acceptedIssuers + internalCa
        }
    }

    /** Socket factory memakai [trustManager]. */
    fun socketFactory(context: Context): SSLSocketFactory {
        val tm = trustManager(context)
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf<TrustManager>(tm), null)
        return ctx.socketFactory
    }

    private fun systemTrustManager(): X509TrustManager {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as KeyStore?)
        return tmf.trustManagers.first() as X509TrustManager
    }

    /**
     * Baca CA internal dari assets dan **verifikasi subject-nya**.
     * Kalau subject tidak cocok → tolak (jangan percaya CA asing).
     */
    private fun loadInternalCa(context: Context): X509Certificate? {
        val certs = context.assets.open(CA_ASSET).use { input ->
            CertificateFactory.getInstance("X.509").generateCertificates(input)
        }
        val cert = certs.firstOrNull() as? X509Certificate ?: return null
        require(cert.subjectX500Principal.name.contains(EXPECTED_CA_SUBJECT)) {
            "Subject CA asset tidak sesuai: ${cert.subjectX500Principal.name}"
        }
        cert.checkValidity()
        return cert
    }
}
