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

Route::prefix('api/v1/sync')->group(function () {
    Route::post('/master', [SyncController::class, 'master']);
    Route::post('/batch',  [SyncController::class, 'batch']);
    Route::post('/status', [SyncController::class, 'status']);
});
