package id.mdd.ticketing.bridge

/**
 * ⭐ F6.11 — Konfigurasi runtime bridge.
 *
 * Diisi setelah key ceremony (F6.7): server memberikan device secret &
 * bridge token. Disimpan di memori (tidak di hardcode).
 */
interface BridgeConfig {
    /** ID perangkat (dari server). */
    val deviceId: String

    /** Secret perangkat untuk heartbeat (header `X-License-Device-Token`). */
    val deviceSecret: String

    /** Token bridge untuk autentikasi request lokal. */
    val bridgeToken: String

    /** URL dasar server (https). */
    val serverBaseUrl: String

    /** Mode operasi: `gate` atau `loket`. */
    val mode: String

    /** Port lokal bridge. */
    val port: Int
}

/** Implementasi in-memory (untuk boot awal sebelum key ceremony). */
data class InMemoryBridgeConfig(
    override val deviceId: String = "",
    override val deviceSecret: String = "",
    override val bridgeToken: String = "",
    override val serverBaseUrl: String = "",
    override val mode: String = "gate",
    override val port: Int = 8143,
) : BridgeConfig
