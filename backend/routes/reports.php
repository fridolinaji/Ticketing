<?php

use App\Http\Controllers\Api\Report\CardController;
use App\Http\Controllers\Api\Report\CashierController;
use App\Http\Controllers\Api\Report\DashboardController;
use App\Http\Controllers\Api\Report\ExportController;
use App\Http\Controllers\Api\Report\OtherReportController;
use App\Http\Controllers\Api\Report\RevenueController;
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

/*
|--------------------------------------------------------------------------
| ⭐ F4.3 — Laporan pendapatan (READ-ONLY)
|--------------------------------------------------------------------------
|
| Prefix penuh: /api/reports/revenue/*
|
| Semua 4 endpoint berada di modul "laporan pendapatan" → butuh
|| `report.revenue`. Permission `report.transaction` (dipakai Outlet) TIDAK
|| cukup untuk laporan pendapatan — Outlet memang tidak boleh melihat rekap
|| pendapatan.
|
*/
Route::prefix('revenue')->middleware(['auth', 'license'])->group(function () {
    Route::get('/revenue-report', [RevenueController::class, 'revenueReport'])
        ->middleware('permission:report.revenue')
        ->name('reports.revenue.revenue_report');

    Route::get('/outlet-revenue-report', [RevenueController::class, 'outletRevenueReport'])
        ->middleware('permission:report.revenue')
        ->name('reports.revenue.outlet_revenue_report');

    Route::get('/product-report', [RevenueController::class, 'productReport'])
        ->middleware('permission:report.revenue')
        ->name('reports.revenue.product_report');

    Route::get('/terminal-report', [RevenueController::class, 'terminalReport'])
        ->middleware('permission:report.revenue')
        ->name('reports.revenue.terminal_report');
});

/*
|--------------------------------------------------------------------------
| ⭐ F4.4 — Laporan kartu (READ-ONLY)
|--------------------------------------------------------------------------
|
| Prefix penuh: /api/reports/card/*
|
| Permission `report.card` — dipakai role Outlet juga, karena laporan kartu
| adalah laporan operasional yang relevan untuk kasir/outlet.
|
*/
Route::prefix('card')->middleware(['auth', 'license'])->group(function () {
    Route::get('/card-balance-report', [CardController::class, 'cardBalanceReport'])
        ->middleware('permission:report.card')
        ->name('reports.card.balance');

    Route::get('/card-session-report', [CardController::class, 'cardSessionReport'])
        ->middleware('permission:report.card')
        ->name('reports.card.session');

    Route::get('/card-transaction-report', [CardController::class, 'cardTransactionReport'])
        ->middleware('permission:report.card')
        ->name('reports.card.transaction');
    // ⭐ FASE 7 — "Pendapatan per Wahana" (per kode_gate).
    Route::get('/gate-revenue-report', [CardController::class, 'gateRevenueReport'])
        ->middleware('permission:report.card')
        ->name('reports.card.gate_revenue');
});

/*
|--------------------------------------------------------------------------
| ⭐ F4.5 — Laporan kasir & uang (READ-ONLY)
|--------------------------------------------------------------------------
|
| Prefix penuh: /api/reports/cashier/* dan /api/reports/money/*
|
| Permission:
|  - laporan kasir & penjualan  -> `report.revenue` (Operator/Finance/SuperAdmin)
|  - saldo mengambang          -> `report.floating` (sensitif uang, Outlet
|                                  TIDAK boleh akses)
|
*/
Route::prefix('cashier')->middleware(['auth', 'license'])->group(function () {
    Route::get('/cashier-report', [CashierController::class, 'cashierReport'])
        ->middleware('permission:report.revenue')
        ->name('reports.cashier.report');

    Route::get('/daily-cashier-report', [CashierController::class, 'dailyCashierReport'])
        ->middleware('permission:report.revenue')
        ->name('reports.cashier.daily');

    Route::get('/daily-sales-report', [CashierController::class, 'dailySalesReport'])
        ->middleware('permission:report.revenue')
        ->name('reports.cashier.daily_sales');
});

Route::prefix('money')->middleware(['auth', 'license'])->group(function () {
    Route::get('/floating-money-report', [CashierController::class, 'floatingMoneyReport'])
        ->middleware('permission:report.floating')
        ->name('reports.money.floating');

    Route::get('/non-cash-payment-report', [CashierController::class, 'nonCashPaymentReport'])
        ->middleware('permission:report.revenue')
        ->name('reports.money.non_cash');
});

/*
|--------------------------------------------------------------------------
| ⭐ F4.6 — Laporan lain (READ-ONLY)
|--------------------------------------------------------------------------
|
| Prefix penuh: /api/reports/others/*
|
| Permission:
|  - laporan pendapatan/bagi hasil -> `report.revenue`
|  - laporan kartu per terminal      -> `report.card`
|
*/
Route::prefix('others')->middleware(['auth', 'license'])->group(function () {
    Route::get('/operator-product-report', [OtherReportController::class, 'operatorProductReport'])
        ->middleware('permission:report.revenue')
        ->name('reports.others.operator_product');

    Route::get('/payout-report', [OtherReportController::class, 'payoutReport'])
        ->middleware('permission:report.revenue')
        ->name('reports.others.payout');

    Route::get('/redeem-revenue-report', [OtherReportController::class, 'redeemRevenueReport'])
        ->middleware('permission:report.revenue')
        ->name('reports.others.redeem_revenue');

    Route::get('/rental-deposit-refund-report', [OtherReportController::class, 'rentalDepositRefundReport'])
        ->middleware('permission:report.revenue')
        ->name('reports.others.rental_refund');

    Route::get('/revenue-share-report', [OtherReportController::class, 'revenueShareReport'])
        ->middleware('permission:report.revenue')
        ->name('reports.others.revenue_share');

    Route::get('/terminal-card-report', [OtherReportController::class, 'terminalCardReport'])
        ->middleware('permission:report.card')
        ->name('reports.others.terminal_card');

    Route::get('/ticket-report', [OtherReportController::class, 'ticketReport'])
        ->middleware('permission:report.transaction')
        ->name('reports.others.ticket');

    Route::get('/topup-refund-report', [OtherReportController::class, 'topupRefundReport'])
        ->middleware('permission:report.card')
        ->name('reports.others.topup_refund');

    Route::get('/void-report', [OtherReportController::class, 'voidReport'])
        ->middleware('permission:report.transaction')
        ->name('reports.others.void');

    Route::get('/void-card-transaction-report', [OtherReportController::class, 'voidCardTransactionReport'])
        ->middleware('permission:report.card')
        ->name('reports.others.void_card');
});

/*
|--------------------------------------------------------------------------
| ⭐ F4.6 — Export CSV (READ-ONLY, streaming)
|--------------------------------------------------------------------------
|
| Prefix penuh: /api/reports/export/*
|
| Streaming (`streamDownload`) — laporan bisa ratusan ribu baris, jadi
| memory server tidak naik seiring jumlah data.
|
*/
Route::prefix('export')->middleware(['auth', 'license'])->group(function () {
    Route::get('/transactions', [ExportController::class, 'transactions'])
        ->middleware('permission:report.revenue')
        ->name('reports.export.transactions');

    Route::get('/product-ratio', [ExportController::class, 'productRatio'])
        ->middleware('permission:report.revenue')
        ->name('reports.export.product_ratio');
});
