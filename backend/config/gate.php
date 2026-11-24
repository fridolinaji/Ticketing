<?php

return [
    /*
    |--------------------------------------------------------------------------
    | Autentikasi device (gerbang)
    |--------------------------------------------------------------------------
    | Device gate (APK) mengirim kredensial di BODY (`debug_token`), bukan header.
    | Token per-terminal disimpan hash di tabel `device_credentials`.
    |
    | require_device_token = true  -> WAJIB token cocok (produksi).
    | require_device_token = false -> cukup terminal terdaftar & aktif (dev).
    */
    // ⭐ P0-6 — JANGAN pakai (bool) env(): di PHP, (bool) "false" === TRUE,
    //   jadi env "false" TETAP aktif ⇒ flag tidak bisa dimatikan.
    //   filter_var + FILTER_VALIDATE_BOOL menghormati "true"/"false"/"1"/"0".
    'require_device_token' => filter_var(
        env('GATE_REQUIRE_DEVICE_TOKEN', true),
        FILTER_VALIDATE_BOOL,
        FILTER_NULL_ON_FAILURE
    ) ?? true,

    // Header alternatif (device baru / reverse proxy).
    'token_header' => env('GATE_TOKEN_HEADER', 'X-Device-Token'),

    // Format datetime WAJIB sama dengan SimpleDateFormat di APK gate:
    //   new SimpleDateFormat("yyyy-MM-dd HH:mm:ss")
    'datetime_format' => 'Y-m-d H:i:s',

    /*
    |--------------------------------------------------------------------------
    | Material kunci card engine (3DES)
    |--------------------------------------------------------------------------
    | File RAHASIA di luar version control. Dibuat oleh:
    |   python3 tools/gate/card_engine.py extract --out <path> --data <hex>
    | File WAJIB mode 600. Kalau kosong -> key ceremony mengembalikan
    | state=PENDING dan debug_response kosong (tidak berpura-pura sukses).
    */
    'key_material_file' => env('GATE_KEY_MATERIAL_FILE', storage_path('app/private/gate_material.json')),

    // Kode bisnis (dari decompile APK gate, co.id.mdd.p18qlib.api.dolan.DolanService)
    'rc_general_error'     => 600,
    'rc_ticket_expired'    => 601,
    'rc_ticket_already_used'=> 602,
    'rc_ticket_not_found'  => 404,

    /*
    |--------------------------------------------------------------------------
    | Bridge native (F6.9) — HTTP lokal di tablet
    |--------------------------------------------------------------------------
    | Web app (PWA) memanggil bridge di `127.0.0.1:8xxx` untuk operasi
    | hardware (buka gerbang, baca kartu, cetak struk). Bridge hanya bind
    | loopback & WAJIB token (bridge-client.js mengirim header X-Bridge-Token).
    */
    'bridge_url' => env('BRIDGE_URL', 'http://127.0.0.1:8143'),

    // Token bridge (wajib diisi di produksi; null = auth bridge dimatikan).
    'bridge_token' => env('BRIDGE_TOKEN'),
];
