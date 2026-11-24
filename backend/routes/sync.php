<?php

use App\Http\Controllers\Api\Sync\SyncController;
use Illuminate\Support\Facades\Route;

/*
|--------------------------------------------------------------------------
| Route API sinkronisasi device (F3)
|--------------------------------------------------------------------------
| ⭐ Gate 100% OFFLINE (keputusan Aji) => master data wajib di-sync lebih
|    dulu; antrean offline device dikirim balik saat koneksi tersedia.
*/

/*
| ⭐ P0-6 — AUDIT KEAMANAN: route ini SEBELUMNYA **tanpa middleware
|   sama sekali** ⇒ `POST /api/v1/sync/master` membocorkan master data
|   (produk, harga, outlet) ke siapa pun di LAN, dan `sync/batch` bisa
|   dipakai menyuntikkan item redeem palsu.
|
|   Sekarang wajib(device token + terminal + rate limit) — sama seperti
|   route gate & prepaid ✓.
*/
Route::prefix('api/v1/sync')
    ->middleware(['device.auth', 'throttle:device'])
    ->group(function () {
        Route::post('/master', [SyncController::class, 'master']);
        Route::post('/batch',  [SyncController::class, 'batch']);
        Route::post('/status', [SyncController::class, 'status']);
    });
