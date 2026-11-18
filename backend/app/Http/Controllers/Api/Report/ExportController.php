<?php

namespace App\Http\Controllers\Api\Report;

use App\Http\Controllers\Controller;
use App\Services\Report\ReportService;
use App\Support\Report\ReportContext;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Symfony\Component\HttpFoundation\StreamedResponse;

/**
 * ⭐ F4.6 — Export laporan (CSV streaming, READ-ONLY).
 *
 *  1. `get-export-transactions` — CSV transaksi penjualan
 *  2. `product-report-ratio`    — CSV rasio kontribusi produk
 *
 * ⭐ Kenapa CSV streaming (bukan `response()->json()`): laporan bisa berisi
 * ratusan ribu baris. `streamDownload()` menulis baris per batch ke output,
 * jadi memory server TIDAK naik seiring jumlah data. Query dipecah per
 * `chunkById()` supaya tidak menarik seluruh tabel ke memory.
 *
 * ⭐ Rasio produk memakai `ReportService::productRatioRows()` — sumber yang
 * SAMA dengan `product-report` (JSON). Jadi angka CSV dan angka di layar
 * tidak mungkin berbeda.
 */
class ExportController extends Controller
{
    /** Jumlah baris per batch saat streaming. */
    private const CHUNK = 1000;

    public function __construct(private readonly ReportService $reports) {}

    /**
     * CSV transaksi penjualan (rentang tanggal sama seperti laporan lain).
     */
    public function transactions(Request $request): StreamedResponse
    {
        $ctx = $this->context($request);

        $query = DB::table('sales')
            ->leftJoin('outlets as o', 'o.id', '=', 'sales.outlet_id')
            ->leftJoin('terminals as t', 't.id', '=', 'sales.terminal_id');

        $this->reports->scopeMerchant($query, $ctx, 'sales.merchant_id');
        $this->reports->scopeOutlet($query, $ctx, 'sales.outlet_id');
        $this->reports->scopeTerminal($query, $ctx, 'sales.terminal_id');

        $scoped = $this->reports->applyRange($query, 'sales.sale_at', $ctx);

        $filename = 'transaksi-'.$ctx->from->format('Ymd').'-'.$ctx->to->format('Ymd').'.csv';

        return response()->streamDownload(function () use ($scoped) {
            $handle = fopen('php://output', 'wb');

            fputcsv($handle, [
                'invoice_no', 'sale_at_wib', 'outlet_code', 'terminal_code', 'payment_method',
                'sales_total', 'rental_deposit_total', 'voucher_amount', 'tax_value',
                'service_charge', 'void_total', 'grand_total_transaction',
                'grand_total_with_rental', 'grand_total_refund',
            ]);

            $scoped->clone()
                ->orderBy('sales.id')
                ->selectRaw('sales.id')
                ->selectRaw('sales.invoice_no')
                ->selectRaw($this->wibTimestamp('sales.sale_at').' as sale_at_wib')
                ->selectRaw('o.code as outlet_code')
                ->selectRaw('t.terminal_code')
                ->selectRaw('sales.payment_method')
                ->selectRaw('sales.sales_total')
                ->selectRaw('sales.rental_deposit_total')
                ->selectRaw('sales.voucher_amount')
                ->selectRaw('sales.tax_value')
                ->selectRaw('sales.service_charge')
                ->selectRaw('sales.void_total')
                ->selectRaw('sales.grand_total_transaction')
                ->selectRaw('sales.grand_total_with_rental')
                ->selectRaw('sales.grand_total_refund')
                ->chunkById(self::CHUNK, function ($rows) use ($handle) {
                    foreach ($rows as $r) {
                        fputcsv($handle, [
                            $r->invoice_no,
                            $r->sale_at_wib,
                            $r->outlet_code,
                            $r->terminal_code,
                            $r->payment_method,
                            (int) $r->sales_total,
                            (int) $r->rental_deposit_total,
                            (int) $r->voucher_amount,
                            (int) $r->tax_value,
                            (int) $r->service_charge,
                            (int) $r->void_total,
                            (int) $r->grand_total_transaction,
                            (int) $r->grand_total_with_rental,
                            (int) $r->grand_total_refund,
                        ]);
                    }
                }, 'sales.id', 'id');

            fclose($handle);
        }, $filename, [
            'Content-Type' => 'text/csv; charset=UTF-8',
        ]);
    }

    /**
     * CSV rasio kontribusi produk.
     */
    public function productRatio(Request $request): StreamedResponse
    {
        $ctx = $this->context($request);

        // ⭐ Sumber tunggal — sama dengan `product-report` (JSON).
        $rows = $this->reports->productRatioRows($ctx);

        $filename = 'rasio-produk-'.$ctx->from->format('Ymd').'-'.$ctx->to->format('Ymd').'.csv';

        return response()->streamDownload(function () use ($rows) {
            $handle = fopen('php://output', 'wb');

            fputcsv($handle, [
                'product_code', 'product_name', 'category_name', 'quantity_total',
                'subtotal_total', 'discount_total', 'transaction_count', 'ratio',
            ]);

            foreach ($rows as $r) {
                fputcsv($handle, [
                    $r['product_code'],
                    $r['product_name'],
                    $r['category_name'],
                    $r['quantity_total'],
                    $r['subtotal_total'],
                    $r['discount_total'],
                    $r['transaction_count'],
                    number_format((float) $r['ratio'], 2, '.', ''),
                ]);
            }

            fclose($handle);
        }, $filename, [
            'Content-Type' => 'text/csv; charset=UTF-8',
        ]);
    }

    private function context(Request $request): ReportContext
    {
        return ReportContext::fromRequest($request, $request->user());
    }

    private function wibTimestamp(string $column): string
    {
        return "TO_CHAR({$column} AT TIME ZONE '".ReportContext::TIMEZONE."', 'YYYY-MM-DD HH24:MI:SS')";
    }
}
