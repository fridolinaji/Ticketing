<?php

return [

    /*
    |--------------------------------------------------------------------------
    | TLS Produksi (F6.6)
    |--------------------------------------------------------------------------
    |
    | Server lokal onsite klien diakses dari tablet gate/loket lewat jaringan
    | LAN. Wajib HTTPS karena:
    |   - scan QR butuh `getUserMedia` → hanya jalan di "secure context"
    |     (https:// atau localhost) → tanpa TLS, PWA + kamera MATI;
    |   - token/kredensial device tidak boleh lewat plaintext;
    |   - cookie sesi wajib `Secure`.
    |
    | Catatan jujur: konfigurasi ini tidak "mematikan" TLS — HTTPS
    | termination dilakukan reverse proxy (nginx/Apache) di depan app.
    | Yang dikontrol app: memaksa redirect HTTP→HTTPS, header keamanan,
    | cookie sesi `secure`, dan certificate pinning CA internal.
    |
    */

    // ⭐ Master switch. `false` hanya untuk development lokal (http://localhost).
    'enabled' => filter_var(env('TLS_ENABLED', false), FILTER_VALIDATE_BOOL, FILTER_NULL_ON_FAILURE) ?? false,

    // Paksa redirect http→https untuk semua request (kecuali health check).
    'force_https' => filter_var(env('TLS_FORCE_HTTPS', true), FILTER_VALIDATE_BOOL, FILTER_NULL_ON_FAILURE) ?? true,

    // Health check tidak boleh di-redirect (monitoring|http://localhost).
    'exempt_paths' => [
        'health',
        'api/health',
        'up',
        'sanctum/csrf-cookie',
    ],

    // Host yang boleh diakses tanpa redirect (untuk dev lokal).
    'exempt_hosts' => array_filter(array_map(
        'trim',
        explode(',', (string) env('TLS_EXEMPT_HOSTS', 'localhost,127.0.0.1'))
    )),

    // ⭐ HSTS (Strict-Transport-Security). Hanya bermakna di produksi & via HTTPS.
    'hsts_max_age' => (int) env('TLS_HSTS_MAXAGE', 31536000),

    'hsts_subdomains' => filter_var(env('TLS_HSTS_SUBDOMAINS', false), FILTER_VALIDATE_BOOL, FILTER_NULL_ON_FAILURE) ?? false,

    // Header keamanan lain (HSTS + friends).
    'headers' => [
        'X-Content-Type-Options' => 'nosniff',
        'X-Frame-Options'        => 'SAMEORIGIN',
        'Referrer-Policy'        => 'same-origin',
        // ⭐ P0-6 — Permissions-Policy WAJIB: tanpa `camera=(self)`,
        //   getUserMedia (scan QR) diblokir browser ⇒ PWA gate mati.
        'Permissions-Policy'     => 'camera=(self), microphone=(), geolocation=(), payment=(), usb=(), interest-cohort=()',
        // ⭐ P0-6 — Content-Security-Policy: tanpa `script-src 'self'`
        //   halaman bisa disisipkan skrip pihak ketiga. `unsafe-inline'
        //   untuk style dipakai Alpine (CSS inject) ✓.
        //
        // ⭐ WAJIB ada `'unsafe-eval'` di script-src — JANGAN dihapus saat
        //   audit keamanan. Alpine.js v3 mengevaluasi setiap ekspresi
        //   (x-data, x-show, x-model, @submit) memakai `new Function()`.
        //   Tanpa 'unsafe-eval' → EvalError "unsafe-eval is not an allowed
        //   source of script" → Alpine tidak init → @submit tidak terpasang →
        //   tombol "Redeem kode" mati (tidak ada request terkirim) dan
        //   seluruh interaktivitas panel admin mati.
        //   Bukti: Temuan-Redeem-Lisensi-Gagal-2026-12-30.md (server klien).
        //
        // ⭐ WAJIB ada `'nonce-{nonce}'` — `{nonce}` diganti nonce acak
        //   per-request oleh middleware ForceHttps. Tanpa nonce, CSP
        //   `script-src 'self'` memblokir SELURUH <script> inline ⇒ helper
        //   Alpine (licensePanel, formatDate) tidak pernah terdefinisi ⇒
        //   `x-data` gagal ⇒ panel admin mati total.
        //   Nonce dipakai, bukan 'unsafe-inline', supaya skrip inline tetap
        //   terkunci sumbernya dan CSP tetap ketat.
        'Content-Security-Policy' => "default-src 'self'; script-src 'self' 'nonce-{nonce}' 'unsafe-eval'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self' http://127.0.0.1:8* http://localhost:8* https:; worker-src 'self' blob:; frame-ancestors 'self'; base-uri 'self'; form-action 'self'; object-src 'none'",
    ],

    /*
    |--------------------------------------------------------------------------
    | Certificate Authority internal (CA onsite)
    |--------------------------------------------------------------------------
    |
    | Tablet harus **trust** CA ini agar:
    |   - tidak ada warning sertifikat di browser,
    |   - `getUserMedia` (kamera scan QR) boleh jalan,
    |   - PWA bisa di-install.
    |
    | Path ke certificate CA (bundle) di server. Dipakai `TrustSiteCertificate`
    | untuk memeriksa sertifikat yang disajikan device (kedaluwarsa / tidak dipercaya).
    |
    */

    'trusted_ca_path' => env('TLS_TRUSTED_CA_PATH'),

    // Verifikasi sertifikat client (mutual TLS) untuk device gate? default nonaktif.
    'verify_client_certificate' => filter_var(env('TLS_VERIFY_CLIENT_CERT', false), FILTER_VALIDATE_BOOL, FILTER_NULL_ON_FAILURE) ?? false,

];
