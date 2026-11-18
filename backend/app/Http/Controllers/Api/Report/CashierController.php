<?php

namespace App\Http\Controllers\Api\Report;

use App\Http\Controllers\Controller;
use App\Services\Report\ReportService;
use App\Support\Report\ReportContext;
use Illuminate\Database\Query\Builder;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ F4.5 — Laporan kasir & uang (5 endpoint, READ-ONLY).
 *
 *  1. `cashier-report`         — rekap per kasir
 *  2. `daily-cashier-report`   — rekap per HARI × kasir
 *  3. `daily-sales-report`     — rekap penjualan per HARI
 *  4. `floating-money-report`  — saldo mengambang
 *  5. `non-cash-payment-report` — QRIS / debit / e-wallet
 *
 * Atribusi kasir:
 *  ⭐ `sales.cashier_session_id` (kolom tanpa FK constraint — sengaja, supaya
 *  transaksi parsial tetap bisa disimpan). Jadi transaksi TIDAK perlu
 *  pencocokan jendela waktu: cukup join ke `cashier_sessions`.
 *  → Transaksi tanpa `cashier_session_id` (mis. penjualan remote) tidak
 *  masuk laporan per kasir — tapi tetap masuk `daily-sales-report`.
 *
 * Rentang:
 *  ⭐ Session kasir di-rentang lewat `opened_at`; penjualan harian lewat
 *  `sale_at`. Keduanya bucket HARI WIB (transaksi 16 Nov 23:30 WIB = bucket
 *  16 Nov, bukan 17 Nov).
 *
 * Saldo mengambang (float):
 *  ⭐ `floating_money = topup_total − deduct_total`
 *  (uang yang sudah dibayar tapi belum terpakai — model `delta_floating_money`
 *  di sistem existing).
 *  ⚠️ CATATAN jujur: gate bisa offline, jadi "saldo terpakai" baru terlihat
 *  server setelah sinkronisasi loket. Angka float bersifat **per periode
 *  sinkronisasi**, bukan real-time absolut. Komponennya (`topup_total`,
 *  `deduct_total`) ditampilkan apa adanya supaya perhitungannya transparan.
 *
 * Semua uang = INTEGER. Semua kolom ter-kualifikasi. Tidak ada mutasi ledger.
 */
class CashierController extends Controller
{
    public function __construct(private readonly ReportService $reports) {}

    // ── 1. cashier-report ───────────────────────────────────

    /**
     * Rekap per kasir: sesi shift + penjualan yang terikat ke shift tersebut.
     *
     * ⭐ Cash shift & penjualan di-aggregate TERPISAH lalu digabung per kasir.
     * Kalau digabung dalam satu GROUP BY, join ke `sales` menggandakan baris
     * session → `opening_cash` terhitung berkali-kali (fan-out).
     */
    public function cashierReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $sessions = $this->reports->applyRange($this->cashierSessionsQuery($ctx), 'cashier_sessions.opened_at', $ctx);

        // (a) agregat shift per kasir
        $sessionRows = $sessions->clone()
            ->leftJoin('users as u', 'u.id', '=', 'cashier_sessions.user_id')
            ->groupBy('cashier_sessions.user_id', 'u.username', 'u.full_name')
            ->selectRaw('cashier_sessions.user_id as user_id')
            ->selectRaw('u.username')
            ->selectRaw('u.full_name')
            ->selectRaw('COUNT(*) as session_count')
            ->selectRaw('COALESCE(SUM(cashier_sessions.opening_cash), 0) as opening_cash_total')
            ->selectRaw('COALESCE(SUM(cashier_sessions.closing_cash), 0) as closing_cash_total')
            ->selectRaw('COALESCE(SUM(cashier_sessions.expected_cash), 0) as expected_cash_total')
            ->selectRaw('COALESCE(SUM(cashier_sessions.difference), 0) as difference_total')
            ->get()
            ->keyBy('user_id');

        // (b) agregat penjualan per kasir (lewat shift)
        $salesRows = $sessions->clone()
            ->join('sales as sl', 'sl.cashier_session_id', '=', 'cashier_sessions.id')
            ->groupBy('cashier_sessions.user_id')
            ->selectRaw('cashier_sessions.user_id as user_id')
            ->selectRaw('COUNT(sl.id) as sales_count')
            ->selectRaw('COALESCE(SUM(sl.grand_total_transaction), 0) as sales_total')
            ->selectRaw("COALESCE(SUM(sl.grand_total_transaction) FILTER (WHERE sl.payment_method = 'cash'), 0) as cash_total")
            ->selectRaw("COALESCE(SUM(sl.grand_total_transaction) FILTER (WHERE sl.payment_method IS DISTINCT FROM 'cash'), 0) as non_cash_total")
            ->get()
            ->keyBy('user_id');

        $data = [];

        foreach ($sessionRows as $userId => $s) {
            $sale = $salesRows[$userId] ?? null;

            $data[] = [
                'user_id'             => $userId === null ? null : (int) $userId,
                'username'            => $s->username,
                'full_name'           => $s->full_name,
                'session_count'       => (int) $s->session_count,
                'sales_count'         => (int) ($sale->sales_count ?? 0),
                'sales_total'         => (int) ($sale->sales_total ?? 0),
                'cash_total'          => (int) ($sale->cash_total ?? 0),
                'non_cash_total'      => (int) ($sale->non_cash_total ?? 0),
                'opening_cash_total'  => (int) $s->opening_cash_total,
                'closing_cash_total'  => (int) $s->closing_cash_total,
                'expected_cash_total' => (int) $s->expected_cash_total,
                'difference_total'    => (int) $s->difference_total,
            ];
        }

        return $this->envelope($data, $ctx, [
            'cashier_count'   => count($data),
            'session_count'   => (int) array_sum(array_column($data, 'session_count')),
            'sales_count'     => (int) array_sum(array_column($data, 'sales_count')),
            'sales_total'     => (int) array_sum(array_column($data, 'sales_total')),
            'cash_total'      => (int) array_sum(array_column($data, 'cash_total')),
            'non_cash_total'  => (int) array_sum(array_column($data, 'non_cash_total')),
            'difference_total' => (int) array_sum(array_column($data, 'difference_total')),
        ], count($data));
    }

    // ── 2. daily-cashier-report ─────────────────────────────

    /**
     * Rekap per HARI × kasir.
     *
     * ⭐ Sama seperti `cashierReport()`: shift & penjualan di-aggregate terpisah
     * lalu digabung per (hari, kasir) — join ke `sales` akan menggandakan baris
     * session (`difference_total` jadi terhitung berkali-kali).
     */
    public function dailyCashierReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $dayExpr = $this->wibDate('cashier_sessions.opened_at');

        $sessions = $this->reports->applyRange($this->cashierSessionsQuery($ctx), 'cashier_sessions.opened_at', $ctx);

        // (a) agregat shift per hari × kasir
        $sessionRows = $sessions->clone()
            ->leftJoin('users as u', 'u.id', '=', 'cashier_sessions.user_id')
            ->groupByRaw($dayExpr)
            ->groupBy('cashier_sessions.user_id', 'u.username', 'u.full_name')
            ->orderByRaw($dayExpr)
            ->selectRaw($dayExpr.' as bucket_date')
            ->selectRaw('cashier_sessions.user_id as user_id')
            ->selectRaw('u.username')
            ->selectRaw('u.full_name')
            ->selectRaw('COUNT(*) as session_count')
            ->selectRaw('COALESCE(SUM(cashier_sessions.difference), 0) as difference_total')
            ->get()
            ->keyBy(fn ($r) => $r->bucket_date.'|'.$r->user_id);

        // (b) agregat penjualan per hari × kasir (lewat shift)
        $salesRows = $sessions->clone()
            ->join('sales as sl', 'sl.cashier_session_id', '=', 'cashier_sessions.id')
            ->groupByRaw($dayExpr)
            ->groupBy('cashier_sessions.user_id')
            ->orderByRaw($dayExpr)
            ->selectRaw($dayExpr.' as bucket_date')
            ->selectRaw('cashier_sessions.user_id as user_id')
            ->selectRaw('COUNT(sl.id) as sales_count')
            ->selectRaw('COALESCE(SUM(sl.grand_total_transaction), 0) as sales_total')
            ->selectRaw("COALESCE(SUM(sl.grand_total_transaction) FILTER (WHERE sl.payment_method = 'cash'), 0) as cash_total")
            ->selectRaw("COALESCE(SUM(sl.grand_total_transaction) FILTER (WHERE sl.payment_method IS DISTINCT FROM 'cash'), 0) as non_cash_total")
            ->get()
            ->keyBy(fn ($r) => $r->bucket_date.'|'.$r->user_id);

        $data = [];

        foreach ($sessionRows as $key => $s) {
            $sale = $salesRows[$key] ?? null;

            $data[] = [
                'date'             => (string) $s->bucket_date,
                'user_id'          => $s->user_id === null ? null : (int) $s->user_id,
                'username'         => $s->username,
                'full_name'        => $s->full_name,
                'session_count'    => (int) $s->session_count,
                'sales_count'      => (int) ($sale->sales_count ?? 0),
                'sales_total'      => (int) ($sale->sales_total ?? 0),
                'cash_total'       => (int) ($sale->cash_total ?? 0),
                'non_cash_total'   => (int) ($sale->non_cash_total ?? 0),
                'difference_total' => (int) $s->difference_total,
            ];
        }

        return $this->envelope($data, $ctx, [
            'day_count'       => count(array_unique(array_column($data, 'date'))),
            'cashier_count'   => count(array_unique(array_column($data, 'username'))),
            'session_count'   => (int) array_sum(array_column($data, 'session_count')),
            'sales_count'     => (int) array_sum(array_column($data, 'sales_count')),
            'sales_total'     => (int) array_sum(array_column($data, 'sales_total')),
        ], count($data));
    }

    // ── 3. daily-sales-report ───────────────────────────────

    /** Rekap penjualan per HARI (bucket WIB). */
    public function dailySalesReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $dayExpr = $this->wibDate('sales.sale_at');

        $rows = $this->reports->applyRange($this->salesQuery($ctx), 'sales.sale_at', $ctx)
            ->clone()
            ->groupByRaw($dayExpr)
            ->orderByRaw($dayExpr)
            ->selectRaw($dayExpr.' as bucket_date')
            ->selectRaw('COUNT(*) as transaction_count')
            ->selectRaw('COALESCE(SUM(sales.sales_total), 0) as sales_total')
            ->selectRaw('COALESCE(SUM(sales.rental_deposit_total), 0) as rental_deposit_total')
            ->selectRaw('COALESCE(SUM(sales.voucher_amount), 0) as voucher_amount')
            ->selectRaw('COALESCE(SUM(sales.tax_value), 0) as tax_value')
            ->selectRaw('COALESCE(SUM(sales.service_charge), 0) as service_charge')
            ->selectRaw('COALESCE(SUM(sales.void_total), 0) as void_total')
            ->selectRaw('COALESCE(SUM(sales.grand_total_transaction), 0) as grand_total_transaction')
            ->selectRaw('COALESCE(SUM(sales.grand_total_with_rental), 0) as grand_total_with_rental')
            ->selectRaw('COALESCE(SUM(sales.grand_total_refund), 0) as grand_total_refund')
            ->selectRaw("COALESCE(SUM(sales.grand_total_transaction) FILTER (WHERE sales.payment_method = 'cash'), 0) as cash_total")
            ->selectRaw("COALESCE(SUM(sales.grand_total_transaction) FILTER (WHERE sales.payment_method IS DISTINCT FROM 'cash'), 0) as non_cash_total")
            ->get();

        $data = $rows->map(fn ($r) => [
            'date'                    => (string) $r->bucket_date,
            'transaction_count'       => (int) $r->transaction_count,
            'sales_total'             => (int) $r->sales_total,
            'rental_deposit_total'    => (int) $r->rental_deposit_total,
            'voucher_amount'          => (int) $r->voucher_amount,
            'tax_value'               => (int) $r->tax_value,
            'service_charge'          => (int) $r->service_charge,
            'void_total'              => (int) $r->void_total,
            'grand_total_transaction' => (int) $r->grand_total_transaction,
            'grand_total_with_rental' => (int) $r->grand_total_with_rental,
            'grand_total_refund'      => (int) $r->grand_total_refund,
            'cash_total'              => (int) $r->cash_total,
            'non_cash_total'          => (int) $r->non_cash_total,
        ])->all();

        return $this->envelope($data, $ctx, [
            'day_count'               => count($data),
            'transaction_count'       => (int) array_sum(array_column($data, 'transaction_count')),
            'sales_total'             => (int) array_sum(array_column($data, 'sales_total')),
            'grand_total_transaction' => (int) array_sum(array_column($data, 'grand_total_transaction')),
            'grand_total_with_rental' => (int) array_sum(array_column($data, 'grand_total_with_rental')),
            'cash_total'              => (int) array_sum(array_column($data, 'cash_total')),
            'non_cash_total'          => (int) array_sum(array_column($data, 'non_cash_total')),
        ], count($data));
    }

    // ── 4. floating-money-report ────────────────────────────

    /**
     * Saldo mengambang per outlet.
     *
     * ⭐ `floating_money = topup_total − deduct_total`
     */
    public function floatingMoneyReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange($this->cardTransactionsQuery($ctx), 'card_transactions.created_at', $ctx)
            ->clone()
            ->leftJoin('outlets as o', 'o.id', '=', 'card_transactions.outlet_id')
            ->groupBy('card_transactions.outlet_id', 'o.code', 'o.name')
            ->orderBy('o.code')
            ->selectRaw('card_transactions.outlet_id as outlet_id')
            ->selectRaw('o.code as outlet_code')
            ->selectRaw('o.name as outlet_name')
            ->selectRaw('COUNT(DISTINCT card_transactions.card_id) as card_count')
            ->selectRaw("COALESCE(SUM(card_transactions.amount) FILTER (WHERE card_transactions.transaction_type = 'topup'), 0) as topup_total")
            ->selectRaw("COALESCE(SUM(card_transactions.amount) FILTER (WHERE card_transactions.transaction_type = 'deduct'), 0) as deduct_total")
            ->selectRaw("COALESCE(SUM(card_transactions.amount) FILTER (WHERE card_transactions.transaction_type = 'refund'), 0) as refund_total")
            ->selectRaw("COALESCE(SUM(card_transactions.amount) FILTER (WHERE card_transactions.transaction_type = 'void'), 0) as void_total")
            ->selectRaw('COALESCE(SUM(card_transactions.diff), 0) as net_change')
            ->get();

        $data = $rows->map(fn ($r) => [
            'outlet_id'      => $r->outlet_id === null ? null : (int) $r->outlet_id,
            'outlet_code'    => $r->outlet_code,
            'outlet_name'    => $r->outlet_name,
            'card_count'     => (int) $r->card_count,
            'topup_total'    => (int) $r->topup_total,
            'deduct_total'   => (int) $r->deduct_total,
            'refund_total'   => (int) $r->refund_total,
            'void_total'     => (int) $r->void_total,
            'net_change'     => (int) $r->net_change,
            // ⭐ saldo mengambang = uang masuk − saldo terpakai
            'floating_money' => (int) $r->topup_total - (int) $r->deduct_total,
        ])->all();

        return $this->envelope($data, $ctx, [
            'outlet_count'     => count($data),
            'topup_total'      => (int) array_sum(array_column($data, 'topup_total')),
            'deduct_total'     => (int) array_sum(array_column($data, 'deduct_total')),
            'refund_total'     => (int) array_sum(array_column($data, 'refund_total')),
            'void_total'       => (int) array_sum(array_column($data, 'void_total')),
            'floating_money'   => (int) array_sum(array_column($data, 'floating_money')),
        ], count($data));
    }

    // ── 5. non-cash-payment-report ──────────────────────────

    /**
     * Rekap metode pembayaran non-tunai (QRIS / debit / e-wallet).
     *
     * ⭐ `ratio` = bagian metode ini dari TOTAL seluruh penjualan (bukan hanya
     * non-tunai) — jadi langsung terbaca "berapa % pendapatan lewat QRIS".
     * Summary menampilkan `cash_total` sebagai pembanding.
     */
    public function nonCashPaymentReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $scoped = $this->reports->applyRange($this->salesQuery($ctx), 'sales.sale_at', $ctx);

        $totalSales = (int) $this->reports->sum(clone $scoped, 'sales.grand_total_transaction');

        $rows = clone $scoped
            ->where('sales.payment_method', '!=', 'cash')
            ->groupBy('sales.payment_method')
            ->orderBy('sales.payment_method')
            ->selectRaw('sales.payment_method')
            ->selectRaw('COUNT(*) as transaction_count')
            ->selectRaw('COALESCE(SUM(sales.grand_total_transaction), 0) as total_amount')
            ->selectRaw('COALESCE(SUM(sales.sales_total), 0) as sales_total')
            ->get();

        $data = $rows->map(fn ($r) => [
            'payment_method'   => (string) $r->payment_method,
            'transaction_count' => (int) $r->transaction_count,
            'total_amount'     => (int) $r->total_amount,
            'sales_total'      => (int) $r->sales_total,
            'ratio'            => $this->ratio((int) $r->total_amount, $totalSales),
        ])->all();

        $summary = [
            'method_count'      => count($data),
            'transaction_count' => (int) array_sum(array_column($data, 'transaction_count')),
            'total_amount'      => (int) array_sum(array_column($data, 'total_amount')),
            'cash_total'        => (int) $this->reports->sum(
                clone $this->reports->applyRange($this->salesQuery($ctx), 'sales.sale_at', $ctx)
                    ->where('sales.payment_method', '=', 'cash'),
                'sales.grand_total_transaction'
            ),
            'total_sales'       => $totalSales,
        ];

        return $this->envelope($data, $ctx, $summary, count($data));
    }

    // ── Helper ───────────────────────────────────────────────

    private function context(Request $request): ReportContext
    {
        return ReportContext::fromRequest($request, $request->user());
    }

    /** Query dasar `sales` — ter-scope tenant/outlet/terminal. */
    private function salesQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('sales');

        $this->reports->scopeMerchant($query, $ctx, 'sales.merchant_id');
        $this->reports->scopeOutlet($query, $ctx, 'sales.outlet_id');
        $this->reports->scopeTerminal($query, $ctx, 'sales.terminal_id');

        return $query;
    }

    /** Query dasar `cashier_sessions` — ter-scope tenant/outlet/terminal. */
    private function cashierSessionsQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('cashier_sessions');

        $this->reports->scopeMerchant($query, $ctx, 'cashier_sessions.merchant_id');
        $this->reports->scopeOutlet($query, $ctx, 'cashier_sessions.outlet_id');
        $this->reports->scopeTerminal($query, $ctx, 'cashier_sessions.terminal_id');

        return $query;
    }

    /** Query dasar `card_transactions` — ter-scope tenant/outlet/terminal. */
    private function cardTransactionsQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('card_transactions');

        $this->reports->scopeMerchant($query, $ctx, 'card_transactions.merchant_id');
        $this->reports->scopeOutlet($query, $ctx, 'card_transactions.outlet_id');
        $this->reports->scopeTerminal($query, $ctx, 'card_transactions.terminal_id');

        return $query;
    }

    /**
     * Ekspresi SQL tanggal (hari kalender WIB) dari kolom timestamp.
     */
    private function wibDate(string $column): string
    {
        return "({$column} AT TIME ZONE '".ReportContext::TIMEZONE."')::date";
    }

    /**
     * ⭐ Rasio dalam persen 2 desimal, dihitung dari basis-point INTEGER.
     */
    private function ratio(int $value, int $total): float
    {
        if ($total === 0) {
            return 0.0;
        }

        $bp = intdiv($value * 10000 + intdiv($total, 2), $total);

        return round($bp / 100, 2);
    }

    /**
     * @param  array<int, mixed>  $data
     * @param  array<string, mixed>  $summary
     */
    private function envelope(array $data, ReportContext $ctx, array $summary, int $total): JsonResponse
    {
        return response()->json([
            'data'    => $data,
            'meta'    => $ctx->meta() + [
                'total' => $total,
                'merchant_scope' => $ctx->merchantId === null ? 'all' : 'single',
                'merchant_id'    => $ctx->merchantId,
                'outlet_id'      => $ctx->outletId,
                'terminal_id'    => $ctx->terminalId,
            ],
            'summary' => $summary,
        ], 200, [], JSON_PRESERVE_ZERO_FRACTION);
    }
}
