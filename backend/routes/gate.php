<?php

use App\Http\Controllers\Api\Gate\GateController;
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

Route::middleware(['device.auth', 'throttle:device'])->group(function () {
    Route::post('/dolan/v1/ticket/inquiry', [TicketController::class, 'inquiry']);
    Route::post('/dolan/v1/ticket/redeem',  [TicketController::class, 'redeem']);
    Route::post('/dolan/v1/ticket/exit',    [TicketController::class, 'exit']);

    Route::post('/dolan/v1/gate/sync',      [GateController::class, 'sync']);
    Route::post('/dolan/v1/key-ceremony',   [GateController::class, 'keyCeremony']);
    Route::post('/gate/transaction',        [GateController::class, 'transaction']);
});
