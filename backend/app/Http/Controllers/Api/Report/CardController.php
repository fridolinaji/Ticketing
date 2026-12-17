<?php

namespace App\Http\Controllers\Api\Report;

use App\Http\Controllers\Controller;
use App\Models\CardGateBalance;
use App\Services\Report\ReportService;
use App\Support\Report\ReportContext;
use Illuminate\Database\Query\Builder;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Validator;

/**
 * ⭐ F4.4 — Laporan kartu (3 endpoint, READ-ONLY).
 *
 *  1. `card-balance-report`     — saldo kartu + mutasi per tipe (topup/deduct/refund/void)
 *  2. `card-session-report`     — sesi kartu per gerbang
 *  3. `card-transaction-report` — mutasi kartu detail + rekap per tipe
 *
 * Konvensi ledger (dari `CardLedger::mutate()`):
 *  ⭐ `amount` = MAGNITUDO POSITIF (abs delta)
 *  ⭐ `diff`   = BERTANDA (positif topup/refund, negatif deduct/void)
 *  Jadi laporan menampilkan KEDUA-duanya: `*_total` = besaran movement,
 *  `net_change` = perubahan saldo bersih dalam rentang.
 *
 * Waktu:
 *  ⭐ `card_transactions.created_at` & `card_sessions.synced_at` dipakai untuk
 *  rentang — keduanya waktu SERVER (bukan jam reader perangkat yang bisa
 *  meleset). `request_timestamp` tetap ditampilkan sebagai referensi.
 *
 * Semua uang = INTEGER. Semua kolom ter-kualifikasi. Tidak ada mutasi ledger.
 */
class CardController extends Controller
{
    /**
     * ⭐ Tipe mutasi yang diizinkan oleh CHECK constraint DB
     * (`card_transactions.transaction_type`).
     *
     * @var array<int, string>
     */
    private const TRANSACTION_TYPES = [
        'topup', 'deduct', 'redeem', 'refund', 'void', 'exit_reset', 'adjustment',
    ];

    public function __construct(private readonly ReportService $reports) {}

    // ── 1. card-balance-report ───────────────────────────────

    /**
     * Saldo kartu + mutasi per tipe dalam rentang.
     *
     * ⭐ `balance_cached` = saldo SAAT INI (bukan saldo akhir periode) —
     * kartu adalah sumber kebenaran saldo, jadi laporan ini menampilkan
     * "saldo sekarang" + "movement selama periode".
     */
    public function cardBalanceReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $movements = $this->movementMap($ctx);
        $cardsQuery = $this->cardsQuery($ctx);

        // ⭐ Kalau difilter outlet/terminal, hanya kartu yang MOVING di scope itu
        // yang ditampilkan — bukan semua kartu dengan movement 0.
        if ($ctx->outletId !== null || $ctx->terminalId !== null) {
            $cardsQuery->whereIn('cards.id', array_map('intval', array_keys($movements)));
        }

        $total = (int) $this->reports->total(clone $cardsQuery);

        $cards = $cardsQuery
            ->orderBy('cards.card_number')
            ->forPage($ctx->page, $ctx->perPage)
            ->get();

        $data = $cards->map(function ($c) use ($movements) {
            $m = $movements[(int) $c->id] ?? null;

            return [
                'card_id'           => (int) $c->id,
                'card_uid'          => (string) $c->card_uid,
                'card_number'       => $c->card_number,
                'card_type'         => $c->card_type === null ? null : (int) $c->card_type,
                'status'            => (string) $c->status,
                'is_block'          => (bool) $c->is_block,
                'balance_cached'    => (int) $c->balance_cached,
                'transaction_count' => (int) ($m['transaction_count'] ?? 0),
                'topup_total'       => (int) ($m['topup_total'] ?? 0),
                'deduct_total'      => (int) ($m['deduct_total'] ?? 0),
                'refund_total'      => (int) ($m['refund_total'] ?? 0),
                'void_total'        => (int) ($m['void_total'] ?? 0),
                'net_change'        => (int) ($m['net_change'] ?? 0),
            ];
        })->all();

        return $this->envelope($data, $ctx, [
            'card_count'     => $total,
            'total_topup'    => $this->sumOf($movements, 'topup_total'),
            'total_deduct'   => $this->sumOf($movements, 'deduct_total'),
            'total_refund'   => $this->sumOf($movements, 'refund_total'),
            'total_void'     => $this->sumOf($movements, 'void_total'),
            'net_change'     => $this->sumOf($movements, 'net_change'),
            'transaction_count' => $this->sumOf($movements, 'transaction_count'),
        ], $total);
    }

    // ── 2. card-session-report ───────────────────────────────

    /** Sesi kartu (pembacaan kartu di gerbang) dalam rentang. */
    public function cardSessionReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $scoped = $this->reports->applyRange($this->cardSessionsQuery($ctx), 'card_sessions.synced_at', $ctx);

        $summaryQuery = clone $scoped;

        $summary = [
            'session_count'        => $this->reports->total(clone $summaryQuery),
            'total_initial_balance' => $this->reports->sum(clone $summaryQuery, 'card_sessions.initial_balance'),
            'total_last_balance'   => $this->reports->sum(clone $summaryQuery, 'card_sessions.last_balance'),
            'total_diff'           => $this->reports->sum(clone $summaryQuery, 'card_sessions.diff'),
        ];

        $rows = clone $scoped
            ->leftJoin('cards as c', 'c.id', '=', 'card_sessions.card_id')
            ->leftJoin('terminals as t', 't.id', '=', 'card_sessions.terminal_id')
            ->orderBy('card_sessions.synced_at')
            ->orderBy('card_sessions.id')
            ->selectRaw('card_sessions.id')
            ->selectRaw('card_sessions.session_id')
            ->selectRaw('card_sessions.gate_id')
            ->selectRaw('c.card_uid')
            ->selectRaw('c.card_number')
            ->selectRaw('t.terminal_code')
            ->selectRaw('card_sessions.initial_balance')
            ->selectRaw('card_sessions.last_balance')
            ->selectRaw('card_sessions.diff')
            ->selectRaw($this->wibTimestamp('card_sessions.synced_at').' as synced_at_wib')
            ->selectRaw($this->wibTimestamp('card_sessions.request_timestamp').' as request_timestamp_wib')
            ->forPage($ctx->page, $ctx->perPage)
            ->get();

        $data = $rows->map(fn ($r) => [
            'session_id'        => (string) $r->session_id,
            'card_uid'          => $r->card_uid,
            'card_number'       => $r->card_number,
            'terminal_code'     => $r->terminal_code,
            'gate_id'           => $r->gate_id === null ? null : (int) $r->gate_id,
            'initial_balance'   => (int) $r->initial_balance,
            'last_balance'      => (int) $r->last_balance,
            'diff'              => (int) $r->diff,
            'synced_at'         => $r->synced_at_wib,
            'request_timestamp' => $r->request_timestamp_wib,
        ])->all();

        return $this->envelope($data, $ctx, $summary, $summary['session_count']);
    }

    // ── 3. card-transaction-report ───────────────────────────

    /**
     * Mutasi kartu detail + rekap per tipe.
     *
     * @param  Request  $request  boleh pakai `type=` (salah satu tipe yang
     *                             diizinkan DB) untuk memfilter.
     */
    public function cardTransactionReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $type = $this->validateType($request);

        $scoped = $this->reports->applyRange($this->cardTransactionsQuery($ctx), 'card_transactions.created_at', $ctx);

        if ($type !== null) {
            $scoped->where('card_transactions.transaction_type', $type);
        }

        $summaryQuery = clone $scoped;

        $byType = $this->byTypeSummary(clone $summaryQuery);

        $summary = [
            'transaction_count' => $this->reports->total(clone $summaryQuery),
            'total_amount'      => $this->reports->sum(clone $summaryQuery, 'card_transactions.amount'),
            'net_change'        => $this->reports->sum(clone $summaryQuery, 'card_transactions.diff'),
            'by_type'           => $byType,
        ];

        $rows = clone $scoped
            ->leftJoin('cards as c', 'c.id', '=', 'card_transactions.card_id')
            ->leftJoin('terminals as t', 't.id', '=', 'card_transactions.terminal_id')
            ->leftJoin('outlets as o', 'o.id', '=', 'card_transactions.outlet_id')
            ->orderBy('card_transactions.created_at')
            ->orderBy('card_transactions.id')
            ->selectRaw('card_transactions.transaction_type')
            ->selectRaw('card_transactions.amount')
            ->selectRaw('card_transactions.prev_balance')
            ->selectRaw('card_transactions.last_balance')
            ->selectRaw('card_transactions.diff')
            ->selectRaw('card_transactions.reff_no')
            ->selectRaw('card_transactions.kode_gate')
            ->selectRaw('c.card_uid')
            ->selectRaw('c.card_number')
            ->selectRaw('t.terminal_code')
            ->selectRaw('o.code as outlet_code')
            ->selectRaw($this->wibTimestamp('card_transactions.created_at').' as created_at_wib')
            ->forPage($ctx->page, $ctx->perPage)
            ->get();

        $data = $rows->map(fn ($r) => [
            'transaction_type' => (string) $r->transaction_type,
            'amount'           => (int) $r->amount,
            'prev_balance'     => (int) $r->prev_balance,
            'last_balance'     => (int) $r->last_balance,
            'diff'             => (int) $r->diff,
            'reff_no'          => $r->reff_no,
            'kode_gate'        => $r->kode_gate === null ? null : (int) $r->kode_gate,
            'card_uid'         => $r->card_uid,
            'card_number'      => $r->card_number,
            'terminal_code'    => $r->terminal_code,
            'outlet_code'      => $r->outlet_code,
            'created_at'       => $r->created_at_wib,
        ])->all();

        return $this->envelope($data, $ctx, $summary, $summary['transaction_count']);
    }

    // ── 4. gate-revenue-report ──────────────────────────────

    /**
     * ⭐ FASE 7 — Laporan "pendapatan per wahana" (per `kode_gate`).
     *
     * ⚠️ **STOP condition Fase 7:** angka laporan ini **HARUS cocok dengan
     * penjumlahan bucket** `card_gate_balances` — bukan dihitung dari sumber
     * lain yang bisa menyimpang.
     *
     * Isi baris:
     *  - `topup_total`  — penjualan (top-up) di gate tersebut
     *  - `deduct_total` — terpakai (deduct) di gate tersebut
     *  - `revenue_total`= penjualan + terpakai
     *  - `balance_total`— ⭐ saldo bucket (`card_gate_balances`) untuk gate itu
     *
     * ⭐ `balance_total` diambil dari `card_gate_balances` (bucket) supaya
     *   laporan = sumber kebenaran yang sama dengan otorisasi saldo (D1/D3).
     *   `card_transactions` (global) tetap jadi sumber angka *aliran*.
     *
     * ⭐ `kode_gate` = 0 = bucket "belum dialokasikan" — ditampilkan dengan
     *   label eksplisit supaya tak tersembunyi.
     */
    public function gateRevenueReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        // ── Aliran (penjualan + terpakai) per kode_gate ──────────────
        $flowRows = $this->reports->applyRange($this->cardTransactionsQuery($ctx), 'card_transactions.created_at', $ctx)
            ->whereNotNull('card_transactions.kode_gate')
            ->groupBy('card_transactions.kode_gate')
            ->selectRaw('card_transactions.kode_gate')
            ->selectRaw('COUNT(*) as transaction_count')
            ->selectRaw("COALESCE(SUM(card_transactions.amount) FILTER (WHERE card_transactions.transaction_type = 'topup'), 0) as topup_total")
            ->selectRaw("COALESCE(SUM(card_transactions.amount) FILTER (WHERE card_transactions.transaction_type = 'deduct'), 0) as deduct_total")
            ->selectRaw("COALESCE(SUM(card_transactions.amount) FILTER (WHERE card_transactions.transaction_type = 'refund'), 0) as refund_total")
            ->selectRaw('COALESCE(SUM(card_transactions.diff), 0) as net_change')
            ->get()
            ->keyBy(fn ($r) => (int) $r->kode_gate);

        // ── Saldo bucket per kode_gate (sumber kebenaran) ────────────
        $bucketQuery = DB::table('card_gate_balances');

        $this->reports->scopeMerchant($bucketQuery, $ctx, 'card_gate_balances.merchant_id');

        $balances = $bucketQuery
            ->groupBy('card_gate_balances.kode_gate')
            ->selectRaw('card_gate_balances.kode_gate')
            ->selectRaw('COUNT(*) as card_count')
            ->selectRaw('COALESCE(SUM(card_gate_balances.last_balance), 0) as balance_total')
            ->get()
            ->keyBy(fn ($r) => (int) $r->kode_gate);

        // ── Gabung ───────────────────────────────────────────────────
        $gateIds = $flowRows->keys()->merge($balances->keys())->unique()->sort()->values();

        // ⭐ Nama produk per kode_gate (dari `product_sectors` → `products`).
        $productNames = DB::table('product_sectors as ps')
            ->join('products as p', 'p.id', '=', 'ps.product_id')
            ->where('ps.merchant_id', $ctx->merchantId ?? DB::table('products')->value('merchant_id'))
            ->groupBy('ps.kode_gate')
            ->selectRaw('ps.kode_gate')
            ->selectRaw('MIN(p.name) as product_name')
            ->selectRaw('MIN(p.code) as product_code')
            ->get()
            ->keyBy(fn ($r) => (int) $r->kode_gate);

        $data = [];

        foreach ($gateIds as $kodeGate) {
            $flow = $flowRows->get($kodeGate);
            $bucket = $balances->get($kodeGate);
            $product = $productNames->get($kodeGate);

            $topup = (int) ($flow->topup_total ?? 0);
            $deduct = (int) ($flow->deduct_total ?? 0);

            $data[] = [
                'kode_gate'         => (int) $kodeGate,
                'product_code'      => $product?->product_code ?? '',
                'product_name'      => $product?->product_name ?? '',
                'unallocated'       => (int) $kodeGate === CardGateBalance::UNALLOCATED_GATE,
                'transaction_count' => (int) ($flow->transaction_count ?? 0),
                'topup_total'       => $topup,
                'deduct_total'      => $deduct,
                'refund_total'      => (int) ($flow->refund_total ?? 0),
                'net_change'        => (int) ($flow->net_change ?? 0),
                // ⭐ "Pendapatan per wahana" = penjualan + terpakai.
                'revenue_total'     => $topup + $deduct,
                // ⭐ Saldo bucket — sumber kebenaran yang sama dengan otorisasi.
                'balance_total'     => (int) ($bucket->balance_total ?? 0),
                'card_count'        => (int) ($bucket->card_count ?? 0),
            ];
        }

        return $this->envelope($data, $ctx, [
            'gate_count'         => count($data),
            'topup_total'        => (int) array_sum(array_column($data, 'topup_total')),
            'deduct_total'       => (int) array_sum(array_column($data, 'deduct_total')),
            'revenue_total'      => (int) array_sum(array_column($data, 'revenue_total')),
            'balance_total'      => (int) array_sum(array_column($data, 'balance_total')),
            'transaction_count'  => (int) array_sum(array_column($data, 'transaction_count')),
        ], count($data));
    }

    // ── Helper ───────────────────────────────────────────────

    private function context(Request $request): ReportContext
    {
        return ReportContext::fromRequest($request, $request->user());
    }

    /** Query dasar `cards` — ter-scope tenant. */
    private function cardsQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('cards');

        $this->reports->scopeMerchant($query, $ctx, 'cards.merchant_id');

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

    /** Query dasar `card_sessions` — ter-scope tenant/terminal. */
    private function cardSessionsQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('card_sessions');

        $this->reports->scopeMerchant($query, $ctx, 'card_sessions.merchant_id');
        $this->reports->scopeTerminal($query, $ctx, 'card_sessions.terminal_id');

        return $query;
    }

    /**
     * Peta movement per kartu dalam rentang.
     *
     * @return array<int, array<string, int>>
     */
    private function movementMap(ReportContext $ctx): array
    {
        $rows = $this->reports->applyRange($this->cardTransactionsQuery($ctx), 'card_transactions.created_at', $ctx)
            ->groupBy('card_transactions.card_id')
            ->selectRaw('card_transactions.card_id as card_id')
            ->selectRaw('COUNT(*) as transaction_count')
            ->selectRaw("COALESCE(SUM(card_transactions.amount) FILTER (WHERE card_transactions.transaction_type = 'topup'), 0) as topup_total")
            ->selectRaw("COALESCE(SUM(card_transactions.amount) FILTER (WHERE card_transactions.transaction_type = 'deduct'), 0) as deduct_total")
            ->selectRaw("COALESCE(SUM(card_transactions.amount) FILTER (WHERE card_transactions.transaction_type = 'refund'), 0) as refund_total")
            ->selectRaw("COALESCE(SUM(card_transactions.amount) FILTER (WHERE card_transactions.transaction_type = 'void'), 0) as void_total")
            ->selectRaw('COALESCE(SUM(card_transactions.diff), 0) as net_change')
            ->get();

        $map = [];

        foreach ($rows as $r) {
            $map[(int) $r->card_id] = [
                'transaction_count' => (int) $r->transaction_count,
                'topup_total'       => (int) $r->topup_total,
                'deduct_total'      => (int) $r->deduct_total,
                'refund_total'      => (int) $r->refund_total,
                'void_total'        => (int) $r->void_total,
                'net_change'        => (int) $r->net_change,
            ];
        }

        return $map;
    }

    /**
     * Rekap per tipe mutasi dalam rentang.
     *
     * @return array<string, array{transaction_count: int, total_amount: int, net_change: int}>
     */
    private function byTypeSummary(Builder $query): array
    {
        $rows = $query
            ->groupBy('card_transactions.transaction_type')
            ->selectRaw('card_transactions.transaction_type')
            ->selectRaw('COUNT(*) as transaction_count')
            ->selectRaw('COALESCE(SUM(card_transactions.amount), 0) as total_amount')
            ->selectRaw('COALESCE(SUM(card_transactions.diff), 0) as net_change')
            ->get();

        $out = [];

        foreach ($rows as $r) {
            $out[(string) $r->transaction_type] = [
                'transaction_count' => (int) $r->transaction_count,
                'total_amount'      => (int) $r->total_amount,
                'net_change'        => (int) $r->net_change,
            ];
        }

        return $out;
    }

    /**
     * Validasi filter tipe mutasi — hanya tipe yang diizinkan CHECK constraint DB.
     */
    private function validateType(Request $request): ?string
    {
        $type = $request->query('type');

        if ($type === null || $type === '') {
            return null;
        }

        $validator = Validator::make(
            ['type' => $type],
            ['type' => ['required', 'string', 'in:'.implode(',', self::TRANSACTION_TYPES)]],
            ['type.in' => 'Tipe mutasi kartu tidak dikenal.'],
        );

        $validator->validate();

        return (string) $type;
    }

    /**
     * @param  array<int, array<string, int>>  $map
     */
    private function sumOf(array $map, string $key): int
    {
        $total = 0;

        foreach ($map as $row) {
            $total += (int) ($row[$key] ?? 0);
        }

        return $total;
    }

    /** Ekspresi SQL timestamp dalam zona WIB sebagai teks. */
    private function wibTimestamp(string $column): string
    {
        return "TO_CHAR({$column} AT TIME ZONE '".ReportContext::TIMEZONE."', 'YYYY-MM-DD HH24:MI:SS')";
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
