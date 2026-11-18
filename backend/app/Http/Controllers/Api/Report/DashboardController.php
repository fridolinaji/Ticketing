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
 * ⭐ F4.2 — API dashboard & laporan (8 endpoint, READ-ONLY).
 *
 * Aturan yang dijaga di SEMUA endpoint:
 *  1. ⭐ Satu `ReportContext` per request — seluruh angka berasal dari scope
 *     yang sama, jadi total = penjumlahan rincian.
 *  2. ⭐ Bucket tanggal = HARI WIB, dihitung di SQL (bukan di PHP, bukan UTC).
 *  3. ⭐ Uang = integer. Postgres mengembalikan numeric sebagai string, jadi
 *     selalu di-cast ke int sebelum masuk JSON.
 *  4. ⭐ Scope tenant mengikuti konteks; SuperAdmin tanpa filter = semua tenant
 *     (dan scope itu TERLIHAT di `meta`).
 *  5. ⭐ READ-ONLY: tidak ada insert/update/delete, tidak ada `touch()`.
 *  6. ⭐ SETIAP kolom ter-kualifikasi dengan nama tabel. `merchant_id` ada di
 *     `sales` DAN `outlets` — tanpa kualifikasi, SQL jadi ambiguous.
 */
class DashboardController extends Controller
{
    public function __construct(private readonly ReportService $reports) {}

    // ── Ringkasan ─────────────────────────────────────────────

    /**
     * Ringkasan dashboard: pendapatan, transaksi, tiket, pengunjung.
     * `data` = rekap harian pendapatan (WIB), `summary` = KPI tile.
     */
    public function summary(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $daily = $this->reports->daily(
            $this->salesQuery($ctx),
            'sales.sale_at',
            'sales.grand_total_transaction',
            $ctx,
        );

        $sales = $this->reports->applyRange($this->salesQuery($ctx), 'sales.sale_at', $ctx);
        $totalRevenue = $this->reports->sum($sales, 'sales.grand_total_transaction');
        $totalSales   = $this->reports->total($sales);

        $tickets = $this->reports->applyRange($this->ticketsQuery($ctx), 'tickets.purchased_at', $ctx);
        $totalTickets = $this->reports->total($tickets);

        // ⭐ Pengunjung = tiket yang di-REDEEM (bukan jumlah scan, bukan tiket terjual).
        $visitors = $this->reports->applyRange(
            $this->redeemedUsagesQuery($ctx),
            'ticket_usages.occurred_at',
            $ctx,
        );
        $totalVisitors = $this->reports->distinctCount($visitors, 'ticket_usages.ticket_id');

        $data = array_map(fn (array $row) => [
            'date'    => $row['date'],
            'revenue' => $row['value'],
        ], $daily);

        return $this->envelope($data, $ctx, [
            'total_revenue'  => $totalRevenue,
            'total_sales'    => $totalSales,
            'total_tickets'  => $totalTickets,
            'total_visitors' => $totalVisitors,
        ], count($data));
    }

    /**
     * Rincian per outlet: pendapatan + jumlah transaksi.
     */
    public function operator(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange($this->salesQuery($ctx), 'sales.sale_at', $ctx)
            ->join('outlets as o', 'o.id', '=', 'sales.outlet_id')
            ->groupBy('o.id', 'o.code')
            ->orderBy('o.code')
            ->selectRaw('o.code as outlet_code')
            ->selectRaw('COALESCE(SUM(sales.grand_total_transaction), 0) as revenue')
            ->selectRaw('COUNT(*) as sales_count')
            ->get();

        $data = $rows->map(fn ($r) => [
            'outlet_code' => (string) $r->outlet_code,
            'revenue'     => (int) $r->revenue,
            'sales_count' => (int) $r->sales_count,
        ])->all();

        return $this->envelope($data, $ctx, [
            'total_revenue' => (int) array_sum(array_column($data, 'revenue')),
            'total_sales'   => (int) array_sum(array_column($data, 'sales_count')),
        ], count($data));
    }

    // ── Graf pengunjung ───────────────────────────────────────

    /**
     * Pengunjung per hari WIB = tiket yang di-REDEEM pada hari itu.
     */
    public function visitorGraph(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange(
            $this->redeemedUsagesQuery($ctx),
            'ticket_usages.occurred_at',
            $ctx,
        )
            ->join('tickets as t', 't.id', '=', 'ticket_usages.ticket_id')
            ->groupByRaw($this->reports->dayExpression('ticket_usages.occurred_at'))
            ->orderByRaw($this->reports->dayExpression('ticket_usages.occurred_at'))
            ->selectRaw($this->reports->dayExpression('ticket_usages.occurred_at').' as bucket_date')
            ->selectRaw('COUNT(DISTINCT ticket_usages.ticket_id) as visitors')
            ->selectRaw('COALESCE(SUM(t.amount), 0) as tickets_amount')
            ->get();

        $data = $rows->map(fn ($r) => [
            'date'           => (string) $r->bucket_date,
            'visitors'       => (int) $r->visitors,
            'tickets_amount' => (int) $r->tickets_amount,
        ])->all();

        return $this->envelope($data, $ctx, [
            'total_visitors' => (int) array_sum(array_column($data, 'visitors')),
        ], count($data));
    }

    /**
     * Pengunjung per hari WIB + per outlet.
     *
     * ⭐ Outlet diambil dari TIKET (bukan dari terminal pada usage) — terminal
     *   pada jejak audit adalah GERBANG tempat redeemed, bukan outlet jualan.
     */
    public function visitorGraphOperator(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange(
            $this->redeemedUsagesQuery($ctx),
            'ticket_usages.occurred_at',
            $ctx,
        )
            ->join('tickets as t', 't.id', '=', 'ticket_usages.ticket_id')
            ->join('outlets as o', 'o.id', '=', 't.outlet_id')
            ->groupByRaw($this->reports->dayExpression('ticket_usages.occurred_at'))
            ->groupBy('o.id', 'o.code')
            ->orderByRaw($this->reports->dayExpression('ticket_usages.occurred_at'))
            ->orderBy('o.code')
            ->selectRaw($this->reports->dayExpression('ticket_usages.occurred_at').' as bucket_date')
            ->selectRaw('o.code as outlet_code')
            ->selectRaw('COUNT(DISTINCT ticket_usages.ticket_id) as visitors')
            ->selectRaw('COALESCE(SUM(t.amount), 0) as tickets_amount')
            ->get();

        $data = $rows->map(fn ($r) => [
            'date'           => (string) $r->bucket_date,
            'outlet_code'    => (string) $r->outlet_code,
            'visitors'       => (int) $r->visitors,
            'tickets_amount' => (int) $r->tickets_amount,
        ])->all();

        return $this->envelope($data, $ctx, [
            'total_visitors' => (int) array_sum(array_column($data, 'visitors')),
        ], count($data));
    }

    // ── Graf transaksi & tiket ────────────────────────────────

    /**
     * Transaksi kartu per jenis dalam rentang.
     */
    public function transactionGraph(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange(
            $this->cardTransactionsQuery($ctx),
            'card_transactions.created_at',
            $ctx,
        )
            ->groupBy('card_transactions.transaction_type')
            ->orderBy('card_transactions.transaction_type')
            ->selectRaw('card_transactions.transaction_type')
            ->selectRaw('COUNT(*) as transaction_count')
            ->selectRaw('COALESCE(SUM(card_transactions.amount), 0) as amount')
            ->get();

        $data = $rows->map(fn ($r) => [
            'transaction_type' => (string) $r->transaction_type,
            'count'            => (int) $r->transaction_count,
            'amount'           => (int) $r->amount,
        ])->all();

        return $this->envelope($data, $ctx, [
            'total_amount' => (int) array_sum(array_column($data, 'amount')),
            'total_count'  => (int) array_sum(array_column($data, 'count')),
        ], count($data));
    }

    /**
     * Tiket terbeli per produk dalam rentang.
     */
    public function ticketGraph(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange($this->ticketsQuery($ctx), 'tickets.purchased_at', $ctx)
            ->join('products as p', 'p.id', '=', 'tickets.product_id')
            ->groupBy('p.id', 'p.code')
            ->orderBy('p.code')
            ->selectRaw('p.code as product_code')
            ->selectRaw('COUNT(*) as ticket_count')
            ->selectRaw('COALESCE(SUM(tickets.amount), 0) as amount')
            ->get();

        $data = $rows->map(fn ($r) => [
            'product_code' => (string) $r->product_code,
            'count'        => (int) $r->ticket_count,
            'amount'       => (int) $r->amount,
        ])->all();

        return $this->envelope($data, $ctx, [
            'total_tickets' => (int) array_sum(array_column($data, 'count')),
            'total_amount'  => (int) array_sum(array_column($data, 'amount')),
        ], count($data));
    }

    // ── Per tenant ────────────────────────────────────────────

    /**
     * Tiket per tenant.
     */
    public function ticketMerchant(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange($this->ticketsQuery($ctx), 'tickets.purchased_at', $ctx)
            ->join('merchants as m', 'm.id', '=', 'tickets.merchant_id')
            ->groupBy('tickets.merchant_id', 'm.code')
            ->orderBy('tickets.merchant_id')
            ->selectRaw('tickets.merchant_id as merchant_id')
            ->selectRaw('m.code as merchant_code')
            ->selectRaw('COUNT(*) as ticket_count')
            ->selectRaw('COALESCE(SUM(tickets.amount), 0) as amount')
            ->get();

        $data = $rows->map(fn ($r) => [
            'merchant_id'   => (int) $r->merchant_id,
            'merchant_code' => (string) $r->merchant_code,
            'tickets'       => (int) $r->ticket_count,
            'amount'        => (int) $r->amount,
        ])->all();

        return $this->envelope($data, $ctx, [
            'total_tickets' => (int) array_sum(array_column($data, 'tickets')),
            'total_amount'  => (int) array_sum(array_column($data, 'amount')),
        ], count($data));
    }

    /**
     * Tiket per tenant + per outlet.
     */
    public function ticketMerchantOperator(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange($this->ticketsQuery($ctx), 'tickets.purchased_at', $ctx)
            ->join('merchants as m', 'm.id', '=', 'tickets.merchant_id')
            ->join('outlets as o', 'o.id', '=', 'tickets.outlet_id')
            ->groupBy('tickets.merchant_id', 'm.code', 'o.id', 'o.code')
            ->orderBy('tickets.merchant_id')
            ->orderBy('o.code')
            ->selectRaw('tickets.merchant_id as merchant_id')
            ->selectRaw('m.code as merchant_code')
            ->selectRaw('o.code as outlet_code')
            ->selectRaw('COUNT(*) as ticket_count')
            ->selectRaw('COALESCE(SUM(tickets.amount), 0) as amount')
            ->get();

        $data = $rows->map(fn ($r) => [
            'merchant_id'   => (int) $r->merchant_id,
            'merchant_code' => (string) $r->merchant_code,
            'outlet_code'   => (string) $r->outlet_code,
            'tickets'       => (int) $r->ticket_count,
            'amount'        => (int) $r->amount,
        ])->all();

        return $this->envelope($data, $ctx, [
            'total_tickets' => (int) array_sum(array_column($data, 'tickets')),
            'total_amount'  => (int) array_sum(array_column($data, 'amount')),
        ], count($data));
    }

    // ── Helper ────────────────────────────────────────────────

    /**
     * @throws \Illuminate\Validation\ValidationException
     */
    private function context(Request $request): ReportContext
    {
        return ReportContext::fromRequest($request, $request->user());
    }

    /** Query dasar `sales` — sudah ter-scope tenant/outlet/terminal. */
    private function salesQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('sales');

        $this->reports->scopeMerchant($query, $ctx, 'sales.merchant_id');
        $this->reports->scopeOutlet($query, $ctx, 'sales.outlet_id');
        $this->reports->scopeTerminal($query, $ctx, 'sales.terminal_id');

        return $query;
    }

    /** Query dasar `tickets` — sudah ter-scope tenant/outlet/terminal. */
    private function ticketsQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('tickets');

        $this->reports->scopeMerchant($query, $ctx, 'tickets.merchant_id');
        $this->reports->scopeOutlet($query, $ctx, 'tickets.outlet_id');
        $this->reports->scopeTerminal($query, $ctx, 'tickets.terminal_id');

        return $query;
    }

    /**
     * Jejak audit tiket yang di-REDEEM.
     *
     * ⭐ Scope outlet diambil dari tabel `tickets` (outlet jualan), bukan dari
     *   `ticket_usages` — kolom itu tidak ada, dan terminal = gerbang.
     */
    private function redeemedUsagesQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('ticket_usages')->where('ticket_usages.action', 'redeem');

        $this->reports->scopeMerchant($query, $ctx, 'ticket_usages.merchant_id');
        $this->reports->scopeTerminal($query, $ctx, 'ticket_usages.terminal_id');

        if ($ctx->outletId !== null) {
            $query->join('tickets as t_outlet', 't_outlet.id', '=', 'ticket_usages.ticket_id')
                ->where('t_outlet.outlet_id', $ctx->outletId);
        }

        return $query;
    }

    /** Query dasar `card_transactions` — sudah ter-scope tenant/outlet/terminal. */
    private function cardTransactionsQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('card_transactions');

        $this->reports->scopeMerchant($query, $ctx, 'card_transactions.merchant_id');
        $this->reports->scopeOutlet($query, $ctx, 'card_transactions.outlet_id');
        $this->reports->scopeTerminal($query, $ctx, 'card_transactions.terminal_id');

        return $query;
    }

    /**
     * Envelope seragam untuk semua endpoint.
     *
     * @param  array<int, mixed>  $data
     * @param  array<string, mixed>  $summary
     */
    private function envelope(array $data, ReportContext $ctx, array $summary, int $total): JsonResponse
    {
        return response()->json([
            'data'    => $data,
            'meta'    => $ctx->meta() + [
                'total' => $total,
                // ⭐ Scope SuperAdmin lintas tenant harus TERLIHAT di meta,
                //    jangan sampai UI menganggapnya satu tenant.
                'merchant_scope' => $ctx->merchantId === null ? 'all' : 'single',
                'merchant_id'    => $ctx->merchantId,
                'outlet_id'      => $ctx->outletId,
                'terminal_id'    => $ctx->terminalId,
            ],
            'summary' => $summary,
        ]);
    }
}
