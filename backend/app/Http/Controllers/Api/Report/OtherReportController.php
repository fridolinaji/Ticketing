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
 * ⭐ F4.6 — Laporan lain (READ-ONLY).
 *
 *  1. `operator-product-report`      — pendapatan per operator(kasir) × produk
 *  2. `payout-report`                — mutasi kas (cash bank) per outlet
 *  3. `redeem-revenue-report`        — pendapatan redeem per produk
 *  4. `rental-deposit-refund-report` — refund deposit sewa
 *  5. `revenue-share-report`         — aturan & akumulasi bagi hasil
 *  6. `terminal-card-report`         — kartu per terminal
 *
 * Catatan per laporan:
 *  ⭐ `operator-product-report` — penjualan tanpa `cashier_session_id` tidak
 *  punya operator → tidak muncul di laporan ini (masih muncul di
 *  `daily-sales-report`).
 *  ⭐ `redeem-revenue-report` — yang dihitung HANYA `action='redeem'`
 *  (`exit` bukan pendapatan). Satu tiket dihitung SEKALI walau punya
 *  lebih dari satu jejak redeem.
 *  ⭐ `revenue-share-report` — `revenue_shares` berisi ATURAN + AKUMULASI,
 *  bukan transaksi bertanggal → TIDAK difilter tanggal (sama seperti
 *  `outlet-revenue-report` F4.3). Scope tenant tetap lewat `merchant_id`.
 */
class OtherReportController extends Controller
{
    public function __construct(private readonly ReportService $reports) {}

    // ── 1. operator-product-report ──────────────────────────

    /** Pendapatan per operator(kasir) × produk. */
    public function operatorProductReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange($this->salesQuery($ctx), 'sales.sale_at', $ctx)
            ->clone()
            ->join('cashier_sessions as cs', 'cs.id', '=', 'sales.cashier_session_id')
            ->join('users as u', 'u.id', '=', 'cs.user_id')
            ->join('sale_items as si', 'si.sale_id', '=', 'sales.id')
            ->leftJoin('products as p', 'p.id', '=', 'si.product_id')
            ->groupBy('cs.user_id', 'u.username', 'u.full_name', 'si.product_id', 'si.product_code', 'si.product_name')
            ->orderBy('u.username')
            ->orderByDesc('subtotal_total')
            ->selectRaw('cs.user_id as user_id')
            ->selectRaw('u.username')
            ->selectRaw('u.full_name')
            ->selectRaw('si.product_id as product_id')
            ->selectRaw('si.product_code')
            ->selectRaw('si.product_name')
            ->selectRaw('COALESCE(SUM(si.quantity), 0) as quantity_total')
            ->selectRaw('COALESCE(SUM(si.subtotal), 0) as subtotal_total')
            ->selectRaw('COALESCE(SUM(si.discount), 0) as discount_total')
            ->selectRaw('COUNT(DISTINCT sales.id) as transaction_count')
            ->get();

        $data = $rows->map(fn ($r) => [
            'user_id'           => $r->user_id === null ? null : (int) $r->user_id,
            'username'          => $r->username,
            'full_name'         => $r->full_name,
            'product_id'        => (int) $r->product_id,
            'product_code'      => (string) $r->product_code,
            'product_name'      => (string) $r->product_name,
            'quantity_total'    => (int) $r->quantity_total,
            'subtotal_total'    => (int) $r->subtotal_total,
            'discount_total'    => (int) $r->discount_total,
            'transaction_count' => (int) $r->transaction_count,
        ])->all();

        return $this->envelope($data, $ctx, [
            'operator_count'    => count(array_unique(array_column($data, 'username'))),
            'product_count'     => count(array_unique(array_column($data, 'product_code'))),
            'quantity_total'    => (int) array_sum(array_column($data, 'quantity_total')),
            'subtotal_total'    => (int) array_sum(array_column($data, 'subtotal_total')),
            'discount_total'    => (int) array_sum(array_column($data, 'discount_total')),
            'transaction_count' => (int) array_sum(array_column($data, 'transaction_count')),
        ], count($data));
    }

    // ── 2. payout-report ────────────────────────────────────

    /** Mutasi kas (`cash_banks`) per outlet × arah. */
    public function payoutReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange($this->cashBanksQuery($ctx), 'cash_banks.created_at', $ctx)
            ->clone()
            ->leftJoin('outlets as o', 'o.id', '=', 'cash_banks.outlet_id')
            ->groupBy('cash_banks.outlet_id', 'o.code', 'o.name', 'cash_banks.direction')
            ->orderBy('o.code')
            ->orderBy('cash_banks.direction')
            ->selectRaw('cash_banks.outlet_id as outlet_id')
            ->selectRaw('o.code as outlet_code')
            ->selectRaw('o.name as outlet_name')
            ->selectRaw('cash_banks.direction')
            ->selectRaw('COUNT(*) as transaction_count')
            ->selectRaw('COALESCE(SUM(cash_banks.amount), 0) as total_amount')
            ->get();

        $data = $rows->map(fn ($r) => [
            'outlet_id'         => $r->outlet_id === null ? null : (int) $r->outlet_id,
            'outlet_code'       => $r->outlet_code,
            'outlet_name'       => $r->outlet_name,
            'direction'         => (string) $r->direction,
            'transaction_count' => (int) $r->transaction_count,
            'total_amount'      => (int) $r->total_amount,
        ])->all();

        $totalIn = (int) collect($data)->where('direction', 'in')->sum('total_amount');
        $totalOut = (int) collect($data)->where('direction', 'out')->sum('total_amount');

        return $this->envelope($data, $ctx, [
            'outlet_count'      => count(array_unique(array_column($data, 'outlet_code'))),
            'transaction_count' => (int) array_sum(array_column($data, 'transaction_count')),
            'total_in'          => $totalIn,
            'total_out'         => $totalOut,
            'net_amount'        => $totalIn - $totalOut,
        ], count($data));
    }

    // ── 3. redeem-revenue-report ────────────────────────────

    /**
     * Pendapatan redeem per produk.
     *
     * ⭐ Hanya `action='redeem'` yang dihitung. `exit` bukan pendapatan.
     */
    public function redeemRevenueReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        // ⭐ Subquery DISTINCT: satu tiket dihitung sekali walau punya
        // lebih dari satu jejak redeem.
        $redeemed = $this->reports->applyRange(
            $this->ticketUsagesQuery($ctx),
            'ticket_usages.occurred_at',
            $ctx
        )->where('ticket_usages.action', 'redeem')
            ->selectRaw('DISTINCT ticket_usages.ticket_id as ticket_id');

        $rows = DB::query()
            ->fromSub($redeemed, 'r')
            ->join('tickets as tk', 'tk.id', '=', 'r.ticket_id')
            ->leftJoin('products as p', 'p.id', '=', 'tk.product_id')
            ->groupBy('tk.product_id', 'p.code', 'p.name')
            ->orderByDesc('amount_total')
            ->selectRaw('tk.product_id as product_id')
            ->selectRaw('p.code as product_code')
            ->selectRaw('p.name as product_name')
            ->selectRaw('COUNT(*) as redeem_count')
            ->selectRaw('COALESCE(SUM(tk.amount), 0) as amount_total')
            ->get();

        $data = $rows->map(fn ($r) => [
            'product_id'   => (int) $r->product_id,
            'product_code' => $r->product_code,
            'product_name' => $r->product_name,
            'redeem_count' => (int) $r->redeem_count,
            'amount_total' => (int) $r->amount_total,
        ])->all();

        return $this->envelope($data, $ctx, [
            'product_count' => count($data),
            'redeem_count'  => (int) array_sum(array_column($data, 'redeem_count')),
            'amount_total'  => (int) array_sum(array_column($data, 'amount_total')),
        ], count($data));
    }

    // ── 4. rental-deposit-refund-report ─────────────────────

    /** Refund deposit sewa per kartu. */
    public function rentalDepositRefundReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange($this->rentalRefundsQuery($ctx), 'rental_deposit_refunds.created_at', $ctx)
            ->clone()
            ->leftJoin('cards as c', 'c.id', '=', 'rental_deposit_refunds.card_id')
            ->leftJoin('rental_deposits as rd', 'rd.id', '=', 'rental_deposit_refunds.rental_deposit_id')
            ->orderBy('rental_deposit_refunds.created_at')
            ->selectRaw('rental_deposit_refunds.id')
            ->selectRaw('c.card_uid')
            ->selectRaw('c.card_number')
            ->selectRaw('rental_deposit_refunds.amount')
            ->selectRaw('rd.amount as deposit_amount')
            ->selectRaw('rental_deposit_refunds.reason')
            ->selectRaw($this->wibTimestamp('rental_deposit_refunds.created_at').' as created_at_wib')
            ->get();

        $data = $rows->map(fn ($r) => [
            'card_uid'        => $r->card_uid,
            'card_number'     => $r->card_number,
            'amount'          => (int) $r->amount,
            'deposit_amount'  => $r->deposit_amount === null ? null : (int) $r->deposit_amount,
            'reason'          => $r->reason,
            'created_at'      => $r->created_at_wib,
        ])->all();

        return $this->envelope($data, $ctx, [
            'refund_count' => count($data),
            'total_amount' => (int) array_sum(array_column($data, 'amount')),
            'total_deposit' => (int) array_sum(array_map(
                fn ($r) => $r['deposit_amount'] ?? 0,
                $data
            )),
        ], count($data));
    }

    // ── 5. revenue-share-report ─────────────────────────────

    /**
     * Aturan & akumulasi bagi hasil per outlet/produk.
     *
     * ⭐ TIDAK difilter tanggal — `revenue_shares` berisi aturan + akumulasi,
     * bukan transaksi bertanggal.
     */
    public function revenueShareReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $query = DB::table('revenue_shares');
        $this->reports->scopeMerchant($query, $ctx, 'revenue_shares.merchant_id');
        $this->reports->scopeOutlet($query, $ctx, 'revenue_shares.outlet_id');

        $rows = $query->clone()
            ->leftJoin('outlets as o', 'o.id', '=', 'revenue_shares.outlet_id')
            ->leftJoin('products as p', 'p.id', '=', 'revenue_shares.product_id')
            ->orderBy('o.code')
            ->selectRaw('revenue_shares.outlet_id as outlet_id')
            ->selectRaw('o.code as outlet_code')
            ->selectRaw('o.name as outlet_name')
            ->selectRaw('revenue_shares.product_id as product_id')
            ->selectRaw('p.code as product_code')
            ->selectRaw('p.name as product_name')
            ->selectRaw('revenue_shares.percentage')
            ->selectRaw('revenue_shares.amount_earned')
            ->selectRaw($this->wibTimestamp('revenue_shares.created_at').' as created_at_wib')
            ->get();

        $data = $rows->map(fn ($r) => [
            'outlet_id'      => $r->outlet_id === null ? null : (int) $r->outlet_id,
            'outlet_code'    => $r->outlet_code,
            'outlet_name'    => $r->outlet_name,
            'product_id'     => $r->product_id === null ? null : (int) $r->product_id,
            'product_code'   => $r->product_code,
            'product_name'   => $r->product_name,
            'percentage'     => $r->percentage === null ? null : (float) $r->percentage,
            'amount_earned'  => (int) $r->amount_earned,
            'created_at'     => $r->created_at_wib,
        ])->all();

        return $this->envelope($data, $ctx, [
            'rule_count'         => count($data),
            'outlet_count'       => count(array_unique(array_filter(array_column($data, 'outlet_code')))),
            'product_rule_count' => count(array_filter(array_column($data, 'product_code'))),
            'total_amount_earned' => (int) array_sum(array_column($data, 'amount_earned')),
        ], count($data));
    }

    // ── 6. terminal-card-report ─────────────────────────────

    /** Kartu yang bergerak per terminal. */
    public function terminalCardReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange($this->cardTransactionsQuery($ctx), 'card_transactions.created_at', $ctx)
            ->clone()
            ->leftJoin('terminals as t', 't.id', '=', 'card_transactions.terminal_id')
            ->leftJoin('outlets as o', 'o.id', '=', 't.outlet_id')
            ->groupBy('card_transactions.terminal_id', 't.terminal_code', 't.name', 'o.code', 'o.name')
            ->orderBy('t.terminal_code')
            ->selectRaw('card_transactions.terminal_id as terminal_id')
            ->selectRaw('t.terminal_code')
            ->selectRaw('t.name as terminal_name')
            ->selectRaw('o.code as outlet_code')
            ->selectRaw('o.name as outlet_name')
            ->selectRaw('COUNT(DISTINCT card_transactions.card_id) as card_count')
            ->selectRaw('COUNT(*) as transaction_count')
            ->selectRaw("COALESCE(SUM(card_transactions.amount) FILTER (WHERE card_transactions.transaction_type = 'topup'), 0) as topup_total")
            ->selectRaw("COALESCE(SUM(card_transactions.amount) FILTER (WHERE card_transactions.transaction_type = 'deduct'), 0) as deduct_total")
            ->selectRaw('COALESCE(SUM(card_transactions.diff), 0) as net_change')
            ->get();

        $data = $rows->map(fn ($r) => [
            'terminal_id'       => $r->terminal_id === null ? null : (int) $r->terminal_id,
            'terminal_code'     => $r->terminal_code,
            'terminal_name'     => $r->terminal_name,
            'outlet_code'       => $r->outlet_code,
            'outlet_name'       => $r->outlet_name,
            'card_count'        => (int) $r->card_count,
            'transaction_count' => (int) $r->transaction_count,
            'topup_total'       => (int) $r->topup_total,
            'deduct_total'      => (int) $r->deduct_total,
            'net_change'        => (int) $r->net_change,
        ])->all();

        return $this->envelope($data, $ctx, [
            'terminal_count'     => count($data),
            'card_count'         => (int) array_sum(array_column($data, 'card_count')),
            'transaction_count'  => (int) array_sum(array_column($data, 'transaction_count')),
            'total_topup'        => (int) array_sum(array_column($data, 'topup_total')),
            'total_deduct'       => (int) array_sum(array_column($data, 'deduct_total')),
            'net_change'         => (int) array_sum(array_column($data, 'net_change')),
        ], count($data));
    }

    // ── 7. ticket-report ────────────────────────────────────

    /** Tiket per produk × status. */
    public function ticketReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange($this->ticketsQuery($ctx), 'tickets.purchased_at', $ctx)
            ->clone()
            ->leftJoin('products as p', 'p.id', '=', 'tickets.product_id')
            ->groupBy('tickets.product_id', 'p.code', 'p.name', 'tickets.status')
            ->orderBy('p.code')
            ->orderBy('tickets.status')
            ->selectRaw('tickets.product_id as product_id')
            ->selectRaw('p.code as product_code')
            ->selectRaw('p.name as product_name')
            ->selectRaw('tickets.status')
            ->selectRaw('COUNT(*) as ticket_count')
            ->selectRaw('COALESCE(SUM(tickets.amount), 0) as amount_total')
            ->selectRaw('COUNT(*) FILTER (WHERE tickets.redeemed_at IS NOT NULL) as redeemed_count')
            ->get();

        $data = $rows->map(fn ($r) => [
            'product_id'      => (int) $r->product_id,
            'product_code'    => $r->product_code,
            'product_name'    => $r->product_name,
            'status'          => (string) $r->status,
            'ticket_count'    => (int) $r->ticket_count,
            'amount_total'    => (int) $r->amount_total,
            'redeemed_count'  => (int) $r->redeemed_count,
        ])->all();

        return $this->envelope($data, $ctx, [
            'product_count'   => count(array_unique(array_column($data, 'product_code'))),
            'status_count'    => count(array_unique(array_column($data, 'status'))),
            'ticket_count'    => (int) array_sum(array_column($data, 'ticket_count')),
            'amount_total'    => (int) array_sum(array_column($data, 'amount_total')),
            'redeemed_count'  => (int) array_sum(array_column($data, 'redeemed_count')),
        ], count($data));
    }

    // ── 8. topup-refund-report ──────────────────────────────

    /**
     * Topup vs refund per kartu.
     *
     * ⭐ `card_transactions` tipe `topup` vs `refund` di-aggregate TERPISAH
     * lalu digabung per kartu (satu kartu bisa punya keduanya).
     */
    public function topupRefundReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $scoped = $this->reports->applyRange($this->cardTransactionsQuery($ctx), 'card_transactions.created_at', $ctx);

        $topups = $scoped->clone()
            ->where('card_transactions.transaction_type', 'topup')
            ->groupBy('card_transactions.card_id')
            ->selectRaw('card_transactions.card_id as card_id')
            ->selectRaw('COUNT(*) as topup_count')
            ->selectRaw('COALESCE(SUM(card_transactions.amount), 0) as topup_total')
            ->get()
            ->keyBy('card_id');

        $refunds = $scoped->clone()
            ->where('card_transactions.transaction_type', 'refund')
            ->groupBy('card_transactions.card_id')
            ->selectRaw('card_transactions.card_id as card_id')
            ->selectRaw('COUNT(*) as refund_count')
            ->selectRaw('COALESCE(SUM(card_transactions.amount), 0) as refund_total')
            ->get()
            ->keyBy('card_id');

        $cardIds = $topups->keys()->merge($refunds->keys())->unique()->sort()->values();

        $cards = $cardIds->isEmpty()
            ? collect()
            : DB::table('cards')->whereIn('id', $cardIds->all())->get()->keyBy('id');

        $data = [];

        foreach ($cardIds as $cardId) {
            $t = $topups[$cardId] ?? null;
            $rf = $refunds[$cardId] ?? null;
            $card = $cards[$cardId] ?? null;

            $topupTotal = (int) ($t->topup_total ?? 0);
            $refundTotal = (int) ($rf->refund_total ?? 0);

            $data[] = [
                'card_id'       => (int) $cardId,
                'card_uid'      => $card?->card_uid,
                'card_number'   => $card?->card_number,
                'topup_count'   => (int) ($t->topup_count ?? 0),
                'topup_total'   => $topupTotal,
                'refund_count'  => (int) ($rf->refund_count ?? 0),
                'refund_total'  => $refundTotal,
                'net_amount'    => $topupTotal - $refundTotal,
            ];
        }

        return $this->envelope($data, $ctx, [
            'card_count'    => count($data),
            'topup_count'   => (int) array_sum(array_column($data, 'topup_count')),
            'topup_total'   => (int) array_sum(array_column($data, 'topup_total')),
            'refund_count'  => (int) array_sum(array_column($data, 'refund_count')),
            'refund_total'  => (int) array_sum(array_column($data, 'refund_total')),
            'net_amount'    => (int) array_sum(array_column($data, 'net_amount')),
        ], count($data));
    }

    // ── 9. void-report ──────────────────────────────────────

    /** Void transaksi (`void_transactions`). */
    public function voidReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange($this->voidTransactionsQuery($ctx), 'void_transactions.created_at', $ctx)
            ->clone()
            ->leftJoin('cards as c', 'c.id', '=', 'void_transactions.card_id')
            ->orderBy('void_transactions.created_at')
            ->selectRaw('void_transactions.id')
            ->selectRaw('void_transactions.ref_type')
            ->selectRaw('void_transactions.ref_id')
            ->selectRaw('void_transactions.amount')
            ->selectRaw('void_transactions.reason')
            ->selectRaw('c.card_uid')
            ->selectRaw('c.card_number')
            ->selectRaw($this->wibTimestamp('void_transactions.created_at').' as created_at_wib')
            ->get();

        $data = $rows->map(fn ($r) => [
            'card_uid'    => $r->card_uid,
            'card_number' => $r->card_number,
            'ref_type'    => $r->ref_type,
            'ref_id'      => $r->ref_id === null ? null : (int) $r->ref_id,
            'amount'      => (int) $r->amount,
            'reason'      => $r->reason,
            'created_at'  => $r->created_at_wib,
        ])->all();

        return $this->envelope($data, $ctx, [
            'void_count'   => count($data),
            'total_amount' => (int) array_sum(array_column($data, 'amount')),
        ], count($data));
    }

    // ── 10. void-card-transaction-report ────────────────────

    /** Void mutasi kartu (`card_transactions` tipe `void`). */
    public function voidCardTransactionReport(Request $request): JsonResponse
    {
        $ctx = $this->context($request);

        $rows = $this->reports->applyRange($this->cardTransactionsQuery($ctx), 'card_transactions.created_at', $ctx)
            ->clone()
            ->where('card_transactions.transaction_type', 'void')
            ->leftJoin('cards as c', 'c.id', '=', 'card_transactions.card_id')
            ->leftJoin('terminals as t', 't.id', '=', 'card_transactions.terminal_id')
            ->orderBy('card_transactions.created_at')
            ->selectRaw('card_transactions.transaction_type')
            ->selectRaw('card_transactions.amount')
            ->selectRaw('card_transactions.prev_balance')
            ->selectRaw('card_transactions.last_balance')
            ->selectRaw('card_transactions.diff')
            ->selectRaw('card_transactions.reff_no')
            ->selectRaw('c.card_uid')
            ->selectRaw('c.card_number')
            ->selectRaw('t.terminal_code')
            ->selectRaw($this->wibTimestamp('card_transactions.created_at').' as created_at_wib')
            ->get();

        $data = $rows->map(fn ($r) => [
            'transaction_type' => (string) $r->transaction_type,
            'card_uid'         => $r->card_uid,
            'card_number'      => $r->card_number,
            'amount'           => (int) $r->amount,
            'prev_balance'     => (int) $r->prev_balance,
            'last_balance'     => (int) $r->last_balance,
            'diff'             => (int) $r->diff,
            'reff_no'          => $r->reff_no,
            'terminal_code'    => $r->terminal_code,
            'created_at'       => $r->created_at_wib,
        ])->all();

        return $this->envelope($data, $ctx, [
            'void_count'   => count($data),
            'total_amount' => (int) array_sum(array_column($data, 'amount')),
        ], count($data));
    }

    // ── Helper ───────────────────────────────────────────────

    private function ticketsQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('tickets');

        $this->reports->scopeMerchant($query, $ctx, 'tickets.merchant_id');
        $this->reports->scopeOutlet($query, $ctx, 'tickets.outlet_id');
        $this->reports->scopeTerminal($query, $ctx, 'tickets.terminal_id');

        return $query;
    }

    private function voidTransactionsQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('void_transactions');

        $this->reports->scopeMerchant($query, $ctx, 'void_transactions.merchant_id');

        return $query;
    }

    private function context(Request $request): ReportContext
    {
        return ReportContext::fromRequest($request, $request->user());
    }

    private function salesQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('sales');

        $this->reports->scopeMerchant($query, $ctx, 'sales.merchant_id');
        $this->reports->scopeOutlet($query, $ctx, 'sales.outlet_id');
        $this->reports->scopeTerminal($query, $ctx, 'sales.terminal_id');

        return $query;
    }

    private function cashBanksQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('cash_banks');

        $this->reports->scopeMerchant($query, $ctx, 'cash_banks.merchant_id');
        $this->reports->scopeOutlet($query, $ctx, 'cash_banks.outlet_id');

        return $query;
    }

    private function ticketUsagesQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('ticket_usages');

        $this->reports->scopeMerchant($query, $ctx, 'ticket_usages.merchant_id');
        $this->reports->scopeTerminal($query, $ctx, 'ticket_usages.terminal_id');

        return $query;
    }

    private function rentalRefundsQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('rental_deposit_refunds');

        $this->reports->scopeMerchant($query, $ctx, 'rental_deposit_refunds.merchant_id');

        return $query;
    }

    private function cardTransactionsQuery(ReportContext $ctx): Builder
    {
        $query = DB::table('card_transactions');

        $this->reports->scopeMerchant($query, $ctx, 'card_transactions.merchant_id');
        $this->reports->scopeOutlet($query, $ctx, 'card_transactions.outlet_id');
        $this->reports->scopeTerminal($query, $ctx, 'card_transactions.terminal_id');

        return $query;
    }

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
