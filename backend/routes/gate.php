<?php

use App\Http\Controllers\Api\Device\DeviceClaimController;
use App\Http\Controllers\Api\Device\DevicePairingController;
use App\Http\Controllers\Api\Gate\GateBarrierController;
use App\Http\Controllers\Api\Gate\GateCardController;
use App\Http\Controllers\Api\Gate\GateController;
use App\Http\Controllers\Api\Gate\GateDiagnosticsController;
use App\Http\Controllers\Api\Gate\TicketController;
use Illuminate\Support\Facades\Route;

/*
|--------------------------------------------------------------------------
| Route device gate (dari decompile APK gate)
|--------------------------------------------------------------------------
| ⭐ Path TIDAK memakai prefix /api. Device Retrofit memakai baseUrl
|   http://IP:PORT/ lalu path relatif "dolan/v1/ticket/inquiry".
|
|   POST dolan/v1/ticket/inquiry   body { ticket_no, terminal }
|   POST dolan/v1/ticket/redeem    body { ticket_no, terminal }
|   POST dolan/v1/ticket/exit      body { ticket_no, terminal }
|   POST dolan/v1/gate/sync        body { terminal }
|   POST dolan/v1/key-ceremony     body { debug_token, sn, enable_mdd_card }
|   POST gate/transaction          body { CardTransaction }
*/

// ⭐⭐⭐ PAIRING (Opsi A — provisioning gerbang sederhana).
//   TERPISAH dari group `device.auth` di bawah: device BELUM punya token
//   saat pairing ⇒ kalau lewat device.auth akan 401 dan pairing mustahil.
//
//   `throttle:pairing` = 5 percobaan/menit per IP. Kode pairing cuma 6 digit
//   ⇒ tanpa limiter, kodenya bisa ditebak. JANGAN reuse `throttle:device`
//   (120/menit per terminal) — terlalu longgar untuk endpoint ini.
Route::post('/dolan/v1/device/pairing', [DevicePairingController::class, 'pair'])
    ->middleware('throttle:pairing');

// ⭐⭐⭐ CLAIM (P-A) — design doc 22 Des 2026, Task 1.3.
//
// Device cukup mengirim KODE TERMINAL + KODE PAIRING; `kode_gate`
// ditentukan server dari mapping `gate_sectors` (fail-closed kalau ambigu).
// Endpoint `pairing` di atas TETAP ADA untuk device lapangan.
//
// `throttle:claim` = 5 percobaan/menit per (terminal_code + IP) ⇒ satu
// terminal tak bisa dikunci dari IP lain.
Route::post('/dolan/v1/device/claim', [DeviceClaimController::class, 'claim'])
    ->middleware('throttle:claim');

Route::middleware(['device.auth', 'throttle:device'])->group(function () {
    Route::post('/dolan/v1/ticket/inquiry', [TicketController::class, 'inquiry']);
    Route::post('/dolan/v1/ticket/redeem',  [TicketController::class, 'redeem']);
    Route::post('/dolan/v1/ticket/exit',    [TicketController::class, 'exit']);

    Route::post('/dolan/v1/gate/sync',      [GateController::class, 'sync']);
    Route::post('/dolan/v1/key-ceremony',   [GateController::class, 'keyCeremony']);
    Route::post('/gate/transaction',        [GateController::class, 'transaction']);

    // ⭐⭐⭐ KARTU UNTUK DEVICE GATE — server-authoritative.
    //
    // ⭐ Device TIDAK menulis kartu lagi (arsitektur kartu token UID):
    //   tap → baca UID → deduct di server → palang.
    // ⭐ `kode_gate` selalu dari mapping `gate_sectors` (server), bukan payload.
    // ⭐ Prefix `dolan/v1` ⇒ envelope `DolanResponse`.
    Route::post('/dolan/v1/card/inquiry',   [GateCardController::class, 'inquiry']);
    Route::post('/dolan/v1/card/deduct',    [GateCardController::class, 'deduct']);
    Route::post('/dolan/v1/card/rollback',  [GateCardController::class, 'rollback']);

    // ⭐⭐⭐ JEJAK AUDIT PALANG (P3.4 — 28 Des 2026).
    //
    // Endpoint ini **HANYA mencatat** (buka manual / tes palang).
    // TIDAK memberi izin buka palang — itu tetap dari `card/deduct`
    // (`may_open_barrier`). Middleware `device.auth` ⇒ tenant & terminal
    // dari kredensial device (anti cross-tenant).
    Route::post('/dolan/v1/gate/barrier-event', [GateBarrierController::class, 'event']);

    // ⭐⭐⭐ LAPORAN DIAGNOSIS PERANGKAT (30 Des 2026).
    //
    // Gate asli Decard P18Q tidak bisa dipakai ADB lewat USB (port tertutup)
    // => app gate mendiagnosis dirinya sendiri lalu mengirim laporannya ke
    // sini lewat kanal WiFi yang sudah dipakai device. Endpoint ini hanya
    // MENCATAT (tidak memberi izin apa pun, tidak membuka palang).
    Route::post('/dolan/v1/gate/diagnostics', [GateDiagnosticsController::class, 'store']);
    });
