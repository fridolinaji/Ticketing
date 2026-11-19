<?php

/**
 * ⭐ Konfigurasi lisensi (F5).
 *
 * `issuer_private_key_path` → HANYA diisi di mesin PENERBIT (kita).
 *   Server klien TIDAK BOLEH punya private key — kalau ada, klien bisa
 *   menerbitkan lisensi sendiri dan nilai komersial lisensi hilang.
 *   Public key disimpan di tabel `license_trusted_keys`.
 */
return [

    /** Path file private key RSA (mode 600) — mesin penerbit saja. */
    'issuer_private_key_path' => env('LICENSE_ISSUER_PRIVATE_KEY_PATH'),

    /** Id kunci yang dipakai penerbit saat menandatangani (mis. 'k2026a'). */
    'issuer_key_id' => env('LICENSE_ISSUER_KEY_ID'),

    /** URL license API cloud (opsional — F5.2). Kosong = mode offline/kode manual. */
    'cloud_api_url' => env('LICENSE_CLOUD_API_URL'),

    /** Kunci API cloud (opsional). */
    'cloud_api_key' => env('LICENSE_CLOUD_API_KEY'),

    /** Timeout polling cloud (detik) — pendek supaya UI tidak menggantung. */
    'cloud_timeout' => (int) env('LICENSE_CLOUD_TIMEOUT', 5),

];
