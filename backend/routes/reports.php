<?php

use App\Http\Controllers\Api\Report\DashboardController;
use Illuminate\Support\Facades\Route;

/*
|--------------------------------------------------------------------------
| ⭐ F4.2 — Route laporan & dashboard (JSON)
|--------------------------------------------------------------------------
|
| Didaftarkan di bootstrap/app.php dengan middleware group `web` (SESSION),
| bukan group `api` — karena endpoint ini dipanggil oleh panel admin
| (Blade + Alpine) memakai cookie sesi, bukan token.
|
| Prefix penuh: /api/reports/dashboard/*
|
| Semua endpoint READ-ONLY. Permission mengikuti modul laporan yang sudah
| disepakati: report.revenue / report.transaction / report.card.
|
*/

Route::prefix('dashboard')->middleware(['auth', 'license'])->group(function () {
    Route::get('/summary', [DashboardController::class, 'summary'])
        ->middleware('permission:report.revenue')
        ->name('reports.dashboard.summary');

    Route::get('/operator', [DashboardController::class, 'operator'])
        ->middleware('permission:report.revenue')
        ->name('reports.dashboard.operator');

    Route::get('/visitor-graph', [DashboardController::class, 'visitorGraph'])
        ->middleware('permission:report.transaction')
        ->name('reports.dashboard.visitor_graph');

    Route::get('/visitor-graph-operator', [DashboardController::class, 'visitorGraphOperator'])
        ->middleware('permission:report.transaction')
        ->name('reports.dashboard.visitor_graph_operator');

    Route::get('/transaction-graph', [DashboardController::class, 'transactionGraph'])
        ->middleware('permission:report.card')
        ->name('reports.dashboard.transaction_graph');

    Route::get('/ticket-graph', [DashboardController::class, 'ticketGraph'])
        ->middleware('permission:report.transaction')
        ->name('reports.dashboard.ticket_graph');

    Route::get('/ticket-merchant', [DashboardController::class, 'ticketMerchant'])
        ->middleware('permission:report.transaction')
        ->name('reports.dashboard.ticket_merchant');

    Route::get('/ticket-merchant-operator', [DashboardController::class, 'ticketMerchantOperator'])
        ->middleware('permission:report.transaction')
        ->name('reports.dashboard.ticket_merchant_operator');
});
