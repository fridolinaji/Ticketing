<?php

/**
 * ⭐ Route INTERNAL — hanya untuk CRYPTO SERVICE (bukan device langsung).
 *
 * ⭐ Prefix: /internal/library/v1/*
 * ⭐ Public `/library/v1/*` (body terenkripsi) berada di crypto-service,
 *    BUKAN di server ticketing.
 */

use App\Http\Controllers\Api\Internal\LibraryController;
use Illuminate\Support\Facades\Route;

Route::prefix('internal/library/v1')
    ->middleware(['internal.auth'])
    ->group(function () {
        Route::post('/card-info', [LibraryController::class, 'cardInfo']);
        Route::post('/topup-balance', [LibraryController::class, 'topupBalance']);
        Route::post('/topup-tickets', [LibraryController::class, 'topupTickets']);
        Route::post('/deduct-balance', [LibraryController::class, 'deductBalance']);
        Route::post('/void-balance', [LibraryController::class, 'voidBalance']);
        Route::post('/card-refund', [LibraryController::class, 'cardRefund']);
        Route::post('/redeem-ticket', [LibraryController::class, 'redeemTicket']);
        Route::post('/post-perso', [LibraryController::class, 'postPerso']);
        Route::post('/audit-history', [LibraryController::class, 'auditHistory']);
    });
