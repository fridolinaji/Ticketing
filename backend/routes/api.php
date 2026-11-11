<?php

use Illuminate\Support\Facades\Route;

/*
|--------------------------------------------------------------------------
| API Routes
|--------------------------------------------------------------------------
| Kontrak API untuk perangkat & integrasi.
| Prefix default: /api  (nanti device memakai prefix /dolan/v1/* dan /merchant-api/*)
*/

Route::get('/health', fn () => response()->json([
    'status' => 'ok',
    'time'   => now()->toIso8601String(),
]))->name('api.health');
