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
    'require_device_token' => (bool) env('GATE_REQUIRE_DEVICE_TOKEN', true),

    // Header alternatif (device baru / reverse proxy).
    'token_header' => env('GATE_TOKEN_HEADER', 'X-Device-Token'),

    // Format datetime WAJIB sama dengan SimpleDateFormat di APK gate:
    //   new SimpleDateFormat("yyyy-MM-dd HH:mm:ss")
    'datetime_format' => 'Y-m-d H:i:s',

    // Kode bisnis (dari decompile APK gate, co.id.mdd.p18qlib.api.dolan.DolanService)
    'rc_general_error'     => 600,
    'rc_ticket_expired'    => 601,
    'rc_ticket_already_used'=> 602,
    'rc_ticket_not_found'  => 404,
];
