package id.mdd.ticketing.gate.hardware

/**
 * ⭐⭐⭐ FASE 6 — **pemegang transport palang yang dipakai bersama**.
 *
 * Kenapa perlu holder (bukan variabel biasa):
 * · APK **Gate** memasang transport palang (Fase 5) — transport itu hidup di
 *   proses aplikasi yang sama dengan bridge.
 * · **Bridge** (server lokal untuk web app) harus memakai **transport yang
 *   sama** ⇒ kalau tidak, ada dua jalur buka palang yang berbeda
 *   fail-closed-nya ⇒ rawan celah.
 * · Transport boleh **berubah kapan saja** (kabel dicabut, port diganti,
 *   pengaturan diubah, app di-reinstall) ⇒ bridge harus **mencari transport
 *   saat request**, bukan memegang instance mati.
 *
 * ⚠️ Fail-closed: `transport == null` ⇒ palang tidak bisa dibuka sama sekali
 * ⇒ bridge menjawab `503 barrier_unavailable`.
 *
 * ⭐ Tipe `BarrierTransport` & `AutoBarrierTransport` **tetap di modul
 * `:shared`** ⇒ modul `:gate` dan `:bridge` memakai tipe yang sama tanpa
 * ketergantungan bolak-balik (circular dependency).
 */
object BarrierTransportHolder {

    /**
     * Transport palang yang sedang aktif.
     *
     * Diisi oleh Gate (Fase 5 `GateBarrierInstaller.apply`) dan dibaca
     * bridge (Fase 6) — satu sumber kebenaran untuk keduanya.
     */
    @Volatile
    var transport: BarrierTransport? = null

    /**
     * Channel relay aktif (1..4).
     *
     * Diset dari pengaturan perangkat (Fase 5) ⇒ bridge memakai channel yang
     * sama dengan APK Gate.
     */
    @Volatile
    var channel: Int = 1

    /** Lepas transport (mis. palang dilepas / app berhenti). */
    fun clear() {
        transport = null
    }
}
