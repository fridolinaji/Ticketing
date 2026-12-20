<?php

/**
 * ⭐ Konfigurasi lisensi (F5 + F8.3).
 *
 * `issuer_private_key_path` → HANYA diisi di mesin PENERBIT (kita).
 *   Server klien TIDAK BOLEH punya private key — kalau ada, klien bisa
 *   menerbitkan lisensi sendiri dan nilai komersial lisensi hilang.
 *
 * ⭐⭐ F8.3 — PERAN PENGAMAN untuk model "server lokal milik klien":
 *   - `trusted_keys_path` → lokasi FILE public key penerbit, milik root,
 *     di luar web root. **Sumber kebenaran** verifikasi tanda tangan.
 *     Kalau path ini diset ⇒ tabel `license_trusted_keys` DIABAIKAN
 *     sepenuhnya ⇒ klien tidak bisa mengganti public key lewat SQL.
 *   - `require_signed_grant` → apakah status lisensi WAJIB berasal dari
 *     payload bertanda tangan (bukan dari kolom DB).
 */
return [

    // ── Sisi penerbit (kita) — private key TIDAK boleh ada di server klien ──
    /** Path file private key RSA (mode 600) — mesin penerbit saja. */
    'issuer_private_key_path' => env('LICENSE_ISSUER_PRIVATE_KEY_PATH'),

    /** Id kunci yang dipakai penerbit saat menandatangani (mis. 'k2026a'). */
    'issuer_key_id' => env('LICENSE_ISSUER_KEY_ID'),

    // ── Sisi server klien ────────────────────────────────────────────────────
    /**
     * ⭐ File trusted key (JSON) berisi PUBLIC key saja.
     *
     * Format:
     *   { "keys": [ { "key_id": "k202601",
     *                   "pem": "-----BEGIN PUBLIC KEY-----\n...",
     *                   "valid_from": "2026-01-01T00:00:00+07:00",
     *                   "valid_to": null } ] }
     *
     * Kosongkan ⇒ fallback ke tabel `license_trusted_keys` (khusus dev/test).
     * Di production path ini WAJIB diisi (dicek `06-verify-deployment.sh`).
     */
    'trusted_keys_path' => env('LICENSE_TRUSTED_KEYS_PATH'),

    /**
     * ⭐ Wajibkah lisensi punya GRANT bertanda tangan?
     *
     * Di production → **selalu true**, tidak bisa dimatikan lewat `.env`.
     * Mengubahnya butuh mengedit `APP_ENV` (yang juga mengubah perilaku lain)
     * ⇒ hambatan nyata, bukan sekadar sakelar.
     *
     * Di luar production → default false supaya test lama yang memanipulasi
     * baris DB secara langsung tetap valid.
     */
    'require_signed_grant' => env('APP_ENV', 'production') === 'production'
        ? true
        : (filter_var(env('LICENSE_REQUIRE_SIGNED_GRANT', false), FILTER_VALIDATE_BOOL, FILTER_NULL_ON_FAILURE) ?? false),

    // ── Sinkronisasi opsional ke cloud vendor ───────────────────────────────
    /** URL license API cloud (opsional — F5.2). Kosong = mode offline/kode manual. */
    'cloud_api_url' => env('LICENSE_CLOUD_API_URL'),

    /** Kunci API cloud (opsional). */
    'cloud_api_key' => env('LICENSE_CLOUD_API_KEY'),

    /** Timeout polling cloud (detik) — pendek supaya UI tidak menggantung. */
    'cloud_timeout' => (int) env('LICENSE_CLOUD_TIMEOUT', 5),

];
