<?php

use App\Http\Controllers\Api\Prepaid\PrepaidController;
use Illuminate\Support\Facades\Route;

/*
|--------------------------------------------------------------------------
| Route API prepaid / loket
|--------------------------------------------------------------------------
| ⭐ Path PERSIS seperti yang dipanggil APK loket existing — agar flow
|    perangkat lama tetap bisa dipakai saat transisi.
*/

Route::prefix('api/v1')->group(function () {
    // Top-up 2 fase
    Route::post('/topup-amount-list', [PrepaidController::class, 'amountList']);
    Route::post('/topup-inquiry',      [PrepaidController::class, 'inquiry']);
    Route::post('/topup-confirm',      [PrepaidController::class, 'confirm']);

    // Transaksi
    Route::post('/deduct',              [PrepaidController::class, 'deduct']);
    Route::post('/pos/refund',          [PrepaidController::class, 'refund']);

    // Referensi
    Route::post('/get-block-list',      [PrepaidController::class, 'blockList']);
    Route::post('/card-validation',     [PrepaidController::class, 'cardValidation']);
    // ⭐ Registrasi kartu dari device LOKET. WAJIB device-auth: merchant
    //   diambil dari terminal device, bukan dari payload ⇒ tidak ada
    //   permukaan cross-tenant (device A tidak bisa daftar kartu ke
    //   merchant B).
    Route::post('/card/register',        [PrepaidController::class, 'registerCard'])
        ->middleware('device.auth');
    // ⭐ Key ceremony WAJIB device-auth: sertifikat kunci memakai shared key
    //   milik device itu sendiri (24 byte). Tanpa kredensial → state PENDING,
    //   bukan berpura-pura sukses.
    Route::post('/key-ceremony',        [PrepaidController::class, 'keyCeremony'])
        ->middleware('device.auth');

    // Pembacaan tambahan
    Route::post('/dolan/v1/edc/card-history',        [PrepaidController::class, 'cardHistory']);
    Route::post('/dolan/v1/terminal/product-code',   [PrepaidController::class, 'terminalProductCode']);
    Route::post('/dolan/v1/diagnostic',               [PrepaidController::class, 'diagnostic']);
});
