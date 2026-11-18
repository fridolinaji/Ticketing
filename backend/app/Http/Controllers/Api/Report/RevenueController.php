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
 * ⭐ F4.3 — Laporan pendapatan (4 endpoint, READ-ONLY).
 *
 *  1. `revenue-report`         — akuntansi TERPISAH per invoice
 *  2. `outlet-revenue-report`   — rekap per outlet + revenue share
 *  3. `product-report`         — rekap per produk/wahana + rasio kontribusi
 *  4. `terminal-report`         — rekap per terminal
 *
 * Aturan yang dijaga di SEMUA endpoint:
 *  1. ⭐ Satu `ReportContext` per request — seluruh angka dari scope yang sama.
 *  2. ⭐ Tanggal selalu WIB. Kolom `sale_at` = TIMESTAMPTZ (UTC), jadi
 *     ditampilkan lewat `AT TIME ZONE 'Asia/Jakarta'`.
 *  3. ⭐ Uang = INTEGER. Postgres mengembalikan numeric sebagai string, jadi
 *     selalu di-cast ke int sebelum masuk JSON.
 *  4. ⭐ Rasio kontribusi = persen 2 desimal. Rasio BUKAN uang, jadi boleh
 *     pecahan; uang tetap integer. Perhitungan memakai basis-point integer
 *     supaya pembulatan tidak glicip.
 *  5. ⭐ READ-ONLY: tidak ada insert/update/delete, tidak ada `touch()`.
 *  6. ⭐ SETIAP kolom ter-kualifikasi dengan nama tabel — `merchant_id` ada di
 *     `sales` DAN `outlets`, tanpa kualifikasi SQL jadi ambiguous.
 *
 * Catatan `revenue_shares`:
 *  ⭐ Tabel ini berisi ATURAN + AKUMULASI (`amount_earned` = akumulatif
 *     sepanjang riwayat), bukan transaksi bertanggal. Karena itu TIDAK
 *     difilter tanggal — memfilternya akan menyembunyikan aturan yang masih
 *     berlaku. Scope tenant tetap dijaga lewat `merchant_id`.
 */
class RevenueController extends Controller
{
    public function __construct(private readonly ReportService $reports) {}

    // ── 1. revenue-report ────────────────────────────────────

    /**
     * Laporan pendapatan per invoice dengan akuntansi dipisah:
     * sales + rental + refund + void + voucher + tax + service charge.
     *
     * `summary` dihitung dari SELURUH baris dalam rentang (bukan hanya
     * halaman yang tampil) — supaya angka headline tidak berubah saat user
     * mengganti halaman.
     */
    public function revenueReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $scoped = $this->reports->applyRange($this->salesQuery($ctx), 'sales.sale_at', $ctx);

        $summary = [
            'transaction_count'       => $this->reports->total($scoped),
            'total_sales'             => $this->reports->sum($scoped, 'sales.sales_total'),
            'total_rental_deposit'    => $this->reports->sum($scoped, 'sales.rental_deposit_total'),
            'total_rental_refund'     => $this->reports->sum($scoped, 'sales.rental_deposit_refund_total'),
            'total_voucher'           => $this->reports->sum($scoped, 'sales.voucher_amount'),
            'total_tax'               => $this->reports->sum($scoped, 'sales.tax_value'),
            'total_service_charge'    => $this->reports->sum($scoped, 'sales.service_charge'),
            'total_void'              => $this->reports->sum($scoped, 'sales.void_total'),
            'total_grand_transaction' => $this->reports->sum($scoped, 'sales.grand_total_transaction'),
            'total_grand_with_rental' => $this->reports->sum($scoped, 'sales.grand_total_with_rental'),
            'total_pending_fund'      => $this->reports->sum($scoped, 'sales.grand_total_pending_fund'),
            'total_refund'            => $this->reports->sum($scoped, 'sales.grand_total_refund'),
        ];

        $rows = $this->reports->applyRange($this->salesQuery($ctx), 'sales.sale_at', $ctx)
            ->leftJoin('outlets as o', 'o.id', '=', 'sales.outlet_id')
            ->leftJoin('terminals as t', 't.id', '=', 'sales.terminal_id')
            ->orderBy('sales.sale_at')
            ->orderBy('sales.id')
            ->selectRaw($this->wibTimestamp('sales.sale_at').' as sale_at_wib')
            ->selectRaw('sales.invoice_no')
            ->selectRaw('sales.payment_method')
            ->selectRaw('o.code as outlet_code')
            ->selectRaw('o.name as outlet_name')
            ->selectRaw('t.terminal_code')
            ->selectRaw('t.name as terminal_name')
            ->selectRaw('sales.sales_total')
            ->selectRaw('sales.rental_deposit_total')
            ->selectRaw('sales.rental_deposit_refund_total')
            ->selectRaw('sales.voucher_amount')
            ->selectRaw('sales.tax_value')
            ->selectRaw('sales.service_charge')
            ->selectRaw('sales.void_total')
            ->selectRaw('sales.grand_total_transaction')
            ->selectRaw('sales.grand_total_with_rental')
            ->selectRaw('sales.grand_total_pending_fund')
            ->selectRaw('sales.grand_total_refund')
            ->forPage($ctx->page, $ctx->perPage)
            ->get();

        $data = $rows->map(fn ($r) => [
            'invoice_no'                => (string) $r->invoice_no,
            'sale_at'                   => (string) $r->sale_at_wib,
            'payment_method'            => $r->payment_method,
            'outlet_code'               => $r->outlet_code,
            'outlet_name'               => $r->outlet_name,
            'terminal_code'             => $r->terminal_code,
            'terminal_name'             => $r->terminal_name,
            'sales_total'               => (int) $r->sales_total,
            'rental_deposit_total'      => (int) $r->rental_deposit_total,
            'rental_deposit_refund_total' => (int) $r->rental_deposit_refund_total,
            'voucher_amount'            => (int) $r->voucher_amount,
            'tax_value'                 => (int) $r->tax_value,
            'service_charge'            => (int) $r->service_charge,
            'void_total'                => (int) $r->void_total,
            'grand_total_transaction'   => (int) $r->grand_total_transaction,
            'grand_total_with_rental'   => (int) $r->grand_total_with_rental,
            'grand_total_pending_fund'  => (int) $r->grand_total_pending_fund,
            'grand_total_refund'        => (int) $r->grand_total_refund,
        ])->all();

        return $this->envelope($data, $ctx, $summary, $summary['transaction_count']);
    }

    // ── 2. outlet-revenue-report ─────────────────────────────

    /** Rekap pendapatan per outlet + aturan revenue share. */
    public function outletRevenueReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange($this->salesQuery($ctx), 'sales.sale_at', $ctx)
            ->leftJoin('outlets as o', 'o.id', '=', 'sales.outlet_id')
            ->groupBy('sales.outlet_id', 'o.code', 'o.name')
            ->orderBy('o.code')
            ->selectRaw('sales.outlet_id as outlet_id')
            ->selectRaw('o.code as outlet_code')
            ->selectRaw('o.name as outlet_name')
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
            ->get();

        $shares = $this->revenueShareMap($ctx);

        $data = $rows->map(function ($r) use ($shares) {
            // ⭐ Outlet tanpa aturan revenue share → share = null (bukan error).
            $share = $shares[(int) $r->outlet_id] ?? ['percentage' => null, 'outlet_amount' => 0, 'product_amount' => 0];

            return [
                'outlet_id'                 => $r->outlet_id === null ? null : (int) $r->outlet_id,
                'outlet_code'               => $r->outlet_code,
                'outlet_name'               => $r->outlet_name,
                'transaction_count'         => (int) $r->transaction_count,
                'sales_total'               => (int) $r->sales_total,
                'rental_deposit_total'      => (int) $r->rental_deposit_total,
                'voucher_amount'            => (int) $r->voucher_amount,
                'tax_value'                 => (int) $r->tax_value,
                'service_charge'            => (int) $r->service_charge,
                'void_total'                => (int) $r->void_total,
                'grand_total_transaction'   => (int) $r->grand_total_transaction,
                'grand_total_with_rental'   => (int) $r->grand_total_with_rental,
                'grand_total_refund'        => (int) $r->grand_total_refund,
                'revenue_share_percentage'  => $share['percentage'],
                'revenue_share_amount'      => (int) $share['outlet_amount'],
                'product_share_amount'      => (int) $share['product_amount'],
            ];
        })->all();

        return $this->envelope($data, $ctx, [
            'outlet_count'             => count($data),
            'transaction_count'        => (int) array_sum(array_column($data, 'transaction_count')),
            'total_sales'              => (int) array_sum(array_column($data, 'sales_total')),
            'total_grand_transaction'  => (int) array_sum(array_column($data, 'grand_total_transaction')),
            'total_grand_with_rental'  => (int) array_sum(array_column($data, 'grand_total_with_rental')),
            'total_revenue_share'      => (int) array_sum(array_column($data, 'revenue_share_amount')),
            'total_product_share'      => (int) array_sum(array_column($data, 'product_share_amount')),
        ], count($data));
    }

    // ── 3. product-report ───────────────────────────────────

    /**
     * Rekap pendapatan per produk/wahana + rasio kontribusi.
     *
     * Sumber = `sale_items` (rincian produk di dalam transaksi), DI-JOIN ke
     * `sales` supaya scope tenant/outlet/terminal + rentang tanggal tetap
     * mengikuti transaksi induknya.
     *
     * ⭐ Rasio = kontribusi subtotal produk terhadap total subtotal seluruh
     *   produk dalam rentang. Dihitung dari basis-point INTEGER supaya
     *   pembulatan 2 desimal tidak glicip.
     */
    public function productReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $scoped = $this->reports->applyRange($this->saleItemsQuery($ctx), 'sales.sale_at', $ctx);

        $totalSubtotal = (int) $this->reports->sum($scoped, 'sale_items.subtotal');

        $rows = $scoped->clone()
            ->leftJoin('products as p', 'p.id', '=', 'sale_items.product_id')
            ->leftJoin('product_categories as pc', 'pc.id', '=', 'p.category_id')
            ->groupBy('sale_items.product_id')
            ->orderByDesc('subtotal_total')
            ->orderBy('sale_items.product_id')
            ->selectRaw('sale_items.product_id as product_id')
            ->selectRaw('MAX(sale_items.product_code) as product_code')
            ->selectRaw('MAX(sale_items.product_name) as product_name')
            ->selectRaw('MAX(pc.name) as category_name')
            ->selectRaw('COALESCE(SUM(sale_items.quantity), 0) as quantity_total')
            ->selectRaw('COALESCE(SUM(sale_items.subtotal), 0) as subtotal_total')
            ->selectRaw('COALESCE(SUM(sale_items.discount), 0) as discount_total')
            ->selectRaw('COUNT(DISTINCT sale_items.sale_id) as transaction_count')
            ->get();

        $data = $rows->map(fn ($r) => [
            'product_id'         => (int) $r->product_id,
            'product_code'       => (string) $r->product_code,
            'product_name'       => (string) $r->product_name,
            'category_name'      => $r->category_name,
            'quantity_total'     => (int) $r->quantity_total,
            'subtotal_total'     => (int) $r->subtotal_total,
            'discount_total'     => (int) $r->discount_total,
            'transaction_count'  => (int) $r->transaction_count,
            'ratio'              => $this->ratio((int) $r->subtotal_total, $totalSubtotal),
        ])->all();

        return $this->envelope($data, $ctx, [
            'product_count'      => count($data),
            'quantity_total'     => (int) array_sum(array_column($data, 'quantity_total')),
            'subtotal_total'     => (int) array_sum(array_column($data, 'subtotal_total')),
            'discount_total'     => (int) array_sum(array_column($data, 'discount_total')),
            'transaction_count'  => (int) array_sum(array_column($data, 'transaction_count')),
        ], count($data));
    }

    // ── 4. terminal-report ───────────────────────────────────

    /** Rekap pendapatan per terminal. */
    public function terminalReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange($this->salesQuery($ctx), 'sales.sale_at', $ctx)
            ->leftJoin('terminals as t', 't.id', '=', 'sales.terminal_id')
            ->leftJoin('outlets as o', 'o.id', '=', 't.outlet_id')
            ->groupBy('sales.terminal_id', 't.terminal_code', 't.name', 'o.code', 'o.name')
            ->orderBy('t.terminal_code')
            ->selectRaw('sales.terminal_id as terminal_id')
            ->selectRaw('t.terminal_code')
            ->selectRaw('t.name as terminal_name')
            ->selectRaw('o.code as outlet_code')
            ->selectRaw('o.name as outlet_name')
            ->selectRaw('COUNT(*) as transaction_count')
            ->selectRaw('COALESCE(SUM(sales.sales_total), 0) as sales_total')
            ->selectRaw('COALESCE(SUM(sales.voucher_amount), 0) as voucher_amount')
            ->selectRaw('COALESCE(SUM(sales.tax_value), 0) as tax_value')
            ->selectRaw('COALESCE(SUM(sales.service_charge), 0) as service_charge')
            ->selectRaw('COALESCE(SUM(sales.void_total), 0) as void_total')
            ->selectRaw('COALESCE(SUM(sales.grand_total_transaction), 0) as grand_total_transaction')
            ->selectRaw('COALESCE(SUM(sales.grand_total_with_rental), 0) as grand_total_with_rental')
            ->selectRaw('COALESCE(SUM(sales.grand_total_refund), 0) as grand_total_refund')
            ->get();

        $data = $rows->map(fn ($r) => [
            'terminal_id'             => $r->terminal_id === null ? null : (int) $r->terminal_id,
            'terminal_code'           => $r->terminal_code,
            'terminal_name'           => $r->terminal_name,
            'outlet_code'             => $r->outlet_code,
            'outlet_name'             => $r->outlet_name,
            'transaction_count'       => (int) $r->transaction_count,
            'sales_total'             => (int) $r->sales_total,
            'voucher_amount'          => (int) $r->voucher_amount,
            'tax_value'               => (int) $r->tax_value,
            'service_charge'          => (int) $r->service_charge,
            'void_total'              => (int) $r->void_total,
            'grand_total_transaction' => (int) $r->grand_total_transaction,
            'grand_total_with_rental' => (int) $r->grand_total_with_rental,
            'grand_total_refund'      => (int) $r->grand_total_refund,
        ])->all();

        return $this->envelope($data, $ctx, [
            'terminal_count'         => count($data),
            'transaction_count'      => (int) array_sum(array_column($data, 'transaction_count')),
            'total_sales'            => (int) array_sum(array_column($data, 'sales_total')),
            'total_grand_transaction' => (int) array_sum(array_column($data, 'grand_total_transaction')),
            'total_grand_with_rental' => (int) array_sum(array_column($data, 'grand_total_with_rental')),
        ], count($data));
    }

    // ── Helper ───────────────────────────────────────────────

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

    /**
     * Query `sale_items` DI-JOIN ke `sales` — scope & rentang mengikuti
     * transaksi induk.
     */
    private function saleItemsQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('sale_items')
            ->join('sales', 'sales.id', '=', 'sale_items.sale_id');

        $this->reports->scopeMerchant($query, $ctx, 'sales.merchant_id');
        $this->reports->scopeOutlet($query, $ctx, 'sales.outlet_id');
        $this->reports->scopeTerminal($query, $ctx, 'sales.terminal_id');

        return $query;
    }

    /**
     * Peta revenue share per outlet.
     *
     * @return array<int, array{percentage: ?float, outlet_amount: int, product_amount: int}>
     */
    private function revenueShareMap(ReportContext $ctx): array
    {
        $query = DB::table('revenue_shares');

        $this->reports->scopeMerchant($query, $ctx, 'revenue_shares.merchant_id');
        $this->reports->scopeOutlet($query, $ctx, 'revenue_shares.outlet_id');

        $rows = $query
            ->groupBy('revenue_shares.outlet_id')
            ->selectRaw('revenue_shares.outlet_id as outlet_id')
            ->selectRaw(
                'MAX(revenue_shares.percentage) FILTER (WHERE revenue_shares.product_id IS NULL) as outlet_percentage'
            )
            ->selectRaw(
                'COALESCE(SUM(revenue_shares.amount_earned) FILTER (WHERE revenue_shares.product_id IS NULL), 0) as outlet_amount'
            )
            ->selectRaw(
                'COALESCE(SUM(revenue_shares.amount_earned) FILTER (WHERE revenue_shares.product_id IS NOT NULL), 0) as product_amount'
            )
            ->get();

        $map = [];

        foreach ($rows as $r) {
            $map[(int) $r->outlet_id] = [
                'percentage'    => $r->outlet_percentage === null ? null : (float) $r->outlet_percentage,
                'outlet_amount' => (int) $r->outlet_amount,
                'product_amount' => (int) $r->product_amount,
            ];
        }

        return $map;
    }

    /**
     * ⭐ Rasio kontribusi dalam persen 2 desimal.
     *
     * Dihitung dalam basis-point INTEGER (1/100 persen) supaya pembulatan
     * tidak bergantung pada float. Rasio BUKAN uang — uang tetap integer.
     */
    private function ratio(int $value, int $total): float
    {
        if ($total === 0) {
            return 0.0;
        }

        // basis point, round-half-up, dengan pembulatan pada divide.
        $bp = intdiv($value * 10000 + intdiv($total, 2), $total);

        return round($bp / 100, 2);
    }

    /** Ekspresi SQL timestamp dalam zona WIB sebagai teks. */
    private function wibTimestamp(string $column): string
    {
        return "TO_CHAR({$column} AT TIME ZONE '".ReportContext::TIMEZONE."', 'YYYY-MM-DD HH24:MI:SS')";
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
                // ⭐ Scope SuperAdmin lintas tenant harus TERLIHAT di meta.
                'merchant_scope' => $ctx->merchantId === null ? 'all' : 'single',
                'merchant_id'    => $ctx->merchantId,
                'outlet_id'      => $ctx->outletId,
                'terminal_id'    => $ctx->terminalId,
            ],
            'summary' => $summary,
        ], 200, [], JSON_PRESERVE_ZERO_FRACTION);
    }
}
