<?php

namespace App\Http\Controllers\Api\Loket;

use App\Exceptions\PrepaidBusinessException;
use App\Http\Controllers\Controller;
use App\Models\Card;
use App\Models\Merchant;
use App\Models\Outlet;
use App\Models\Product;
use App\Models\Terminal;
use App\Services\Card\CardRegistrationService;
use App\Services\Card\GateScopeResolver;
use App\Services\Card\WebCardContext;
use App\Services\Prepaid\PrepaidContext;
use App\Services\Prepaid\TopupService;
use App\Support\Gate\DolanResponse;
use App\Support\Prepaid\PrepaidResponse;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ F6.14 — API web app LOKET (kasir).
 *
 * Kenapa perlu: halaman `/loket` sebelumnya hanya shell — tidak ada master
 * produk untuk web, dan tidak ada endpoint penjualan untuk browser.
 *
 * Kontrak:
 *  1. `GET  /api/web/loket/catalog`        → produk aktif milik tenant.
 *  2. `POST /api/web/loket/session/open`   → buka shift kasir.
 *  3. `POST /api/web/loket/session/close`  → tutup shift kasir.
 *  4. `POST /api/web/loket/sale`           → buat penjualan + item + tiket.
 *
 * ⭐ Semua operasi **tenant-scoped** (merchant dari sesi, bukan dari body)
 *   dan uang selalu **integer** (minor unit, tanpa float).
 */
class LoketWebController extends Controller
{
    /** Master produk untuk kasir. */
    public function catalog(Request $request): JsonResponse
    {
        $user = $request->user();

        if (! $user) {
            return $this->error(401, 'Belum login');
        }

        $products = Product::query()
            ->where('merchant_id', (int) $user->merchant_id)
            ->where('active', true)
            ->whereNull('deleted_at')
            ->orderBy('category_id')
            ->orderBy('name')
            ->get(['id', 'code', 'name', 'product_type', 'price', 'rental_deposit', 'duration_minutes', 'category_id']);

        $categories = DB::table('product_categories')
            ->where('merchant_id', (int) $user->merchant_id)
            ->orderBy('name')
            ->get(['id', 'name', 'code']);

        return $this->ok([
            'products' => $products->map(fn (Product $p) => [
                'id'               => (int) $p->id,
                'code'             => $p->code,
                'name'             => $p->name,
                'product_type'     => $p->product_type,
                'price'            => (int) $p->price,
                'rental_deposit'   => (int) $p->rental_deposit,
                'duration_minutes' => $p->duration_minutes,
                'category_id'      => $p->category_id !== null ? (int) $p->category_id : null,
            ])->values(),
            'categories' => $categories->map(fn ($c) => [
                'id'   => (int) $c->id,
                'name' => $c->name,
                'code' => $c->code,
            ])->values(),
        ]);
    }

    /** Buka shift kasir (idempoten per kasir + terminal). */
    public function openSession(Request $request): JsonResponse
    {
        $user = $request->user();

        if (! $user) {
            return $this->error(401, 'Belum login');
        }

        $terminal = $this->resolveTerminal($request, (int) $user->merchant_id);

        if (! $terminal) {
            return $this->error(400, 'Terminal tidak valid atau tidak aktif');
        }

        $existing = $this->openSessionQuery($user->id, (int) $terminal->id)->first();

        if ($existing) {
            return $this->ok(['session' => $this->sessionPayload($existing)]);
        }

        $id = DB::table('cashier_sessions')->insertGetId([
            'merchant_id'    => (int) $user->merchant_id,
            'outlet_id'      => (int) $user->outlet_id,
            'terminal_id'    => (int) $terminal->id,
            'user_id'        => (int) $user->id,
            'opened_at'      => now(),
            'opening_cash'   => (int) $request->input('opening_cash', 0),
            'status'         => 'open',
            'idempotency_key'=> 'open:'.$user->id.':'.$terminal->id.':'.now()->format('YmdHis'),
        ]);

        $session = DB::table('cashier_sessions')->where('id', $id)->first();

        return $this->ok(['session' => $this->sessionPayload($session)]);
    }

    /** Tutup shift kasir. */
    public function closeSession(Request $request): JsonResponse
    {
        $user = $request->user();

        if (! $user) {
            return $this->error(401, 'Belum login');
        }

        $terminal = $this->resolveTerminal($request, (int) $user->merchant_id);

        if (! $terminal) {
            return $this->error(400, 'Terminal tidak valid atau tidak aktif');
        }

        $session = $this->openSessionQuery($user->id, (int) $terminal->id)->first();

        if (! $session) {
            return $this->error(409, 'Tidak ada shift terbuka untuk terminal ini.');
        }

        $closingCash = (int) $request->input('closing_cash', 0);

        $cashSales = (int) DB::table('sales')
            ->where('cashier_session_id', $session->id)
            ->where('payment_method', 'cash')
            ->sum('grand_total_transaction');

        $expected = (int) $session->opening_cash + $cashSales;

        DB::table('cashier_sessions')->where('id', $session->id)->update([
            'closed_at'      => now(),
            'closing_cash'   => $closingCash,
            'expected_cash'  => $expected,
            'difference'     => $closingCash - $expected,
            'status'         => 'closed',
        ]);

        $updated = DB::table('cashier_sessions')->where('id', $session->id)->first();

        return $this->ok(['session' => $this->sessionPayload($updated)]);
    }

    /**
     * Buat penjualan: `sales` + `sale_items` + terbitkan tiket.
     *
     * ⭐ Idempoten lewat `sales.idempotency_key` (unik per merchant) → retry
     *   dari tablet tidak menggandakan penjualan.
     */
    public function sale(Request $request): JsonResponse
    {
        $user = $request->user();

        if (! $user) {
            return $this->error(401, 'Belum login');
        }

        $terminal = $this->resolveTerminal($request, (int) $user->merchant_id);

        if (! $terminal) {
            return $this->error(400, 'Terminal tidak valid atau tidak aktif');
        }

        $session = $this->openSessionQuery($user->id, (int) $terminal->id)->first();

        if (! $session) {
            return $this->error(409, 'Shift kasir belum dibuka.');
        }

        $idempotencyKey = trim((string) $request->input('idempotency_key', ''));

        if ($idempotencyKey !== '') {
            $existing = DB::table('sales')
                ->where('merchant_id', (int) $user->merchant_id)
                ->where('idempotency_key', $idempotencyKey)
                ->first();

            if ($existing) {
                return $this->ok([
                    'sale'    => $this->salePayload($existing),
                    'tickets' => $this->ticketsOf((int) $existing->id),
                    'replayed' => true,
                ]);
            }
        }

        $items = $request->input('items', []);

        if (! is_array($items) || $items === []) {
            return $this->error(422, 'items wajib diisi');
        }

        $lines = [];
        $subtotal = 0;
        $depositTotal = 0;

        foreach ($items as $item) {
            $productId = (int) ($item['product_id'] ?? 0);
            $quantity = max(1, (int) ($item['quantity'] ?? 1));

            $product = Product::query()
                ->where('merchant_id', (int) $user->merchant_id)
                ->where('active', true)
                ->whereNull('deleted_at')
                ->find($productId);

            if (! $product) {
                return $this->error(422, "Produk tidak valid: {$productId}");
            }

            $lineSubtotal = (int) $product->price * $quantity;

            $lines[] = [
                'product'      => $product,
                'quantity'     => $quantity,
                'unit_price'   => (int) $product->price,
                'subtotal'     => $lineSubtotal,
            ];

            $subtotal += $lineSubtotal;
            $depositTotal += (int) $product->rental_deposit * $quantity;
        }

        $grandTotal = $subtotal + $depositTotal;

        $paymentMethod = (string) $request->input('payment_method', 'cash');

        $invoiceNo = $this->nextInvoiceNo((int) $user->merchant_id);

        $saleId = DB::transaction(function () use (
            $user, $terminal, $session, $lines, $subtotal, $depositTotal,
            $grandTotal, $paymentMethod, $idempotencyKey, $invoiceNo
        ) {
            $id = DB::table('sales')->insertGetId([
                'merchant_id'                   => (int) $user->merchant_id,
                'outlet_id'                     => (int) $user->outlet_id,
                'terminal_id'                   => (int) $terminal->id,
                'cashier_session_id'            => (int) $session->id,
                'invoice_no'                    => $invoiceNo,
                'sale_at'                       => now(),
                'sales_total'                   => $subtotal,
                'rental_deposit_total'          => $depositTotal,
                'rental_deposit_refund_total'   => 0,
                'voucher_amount'                => 0,
                'tax_value'                     => 0,
                'service_charge'                => 0,
                'void_total'                    => 0,
                'grand_total_transaction'       => $grandTotal,
                'grand_total_with_rental'       => $grandTotal,
                'grand_total_pending_fund'      => 0,
                'grand_total_refund'            => 0,
                'payment_method'                => $paymentMethod,
                'idempotency_key'               => $idempotencyKey !== '' ? $idempotencyKey : null,
                'created_at'                    => now(),
            ]);

            foreach ($lines as $line) {
                $product = $line['product'];

                DB::table('sale_items')->insert([
                    'sale_id'      => $id,
                    'product_id'   => (int) $product->id,
                    'product_name' => $product->name,
                    'product_code' => $product->code,
                    'quantity'     => $line['quantity'],
                    'unit_price'   => $line['unit_price'],
                    'price_type'   => 'default',
                    'discount'     => 0,
                    'voucher_id'   => null,
                    'subtotal'     => $line['subtotal'],
                    'created_at'   => now(),
                ]);

                // ⭐ Satu tiket per kuantitas (QR percession ✓).
                for ($i = 0; $i < $line['quantity']; $i++) {
                    $this->issueTicket($product, (int) $user->merchant_id, (int) $user->outlet_id, (int) $terminal->id, $id);
                }
            }

            return $id;
        });

        $sale = DB::table('sales')->where('id', $saleId)->first();

        return $this->ok([
            'sale'    => $this->salePayload($sale),
            'tickets' => $this->ticketsOf((int) $saleId),
            'replayed' => false,
        ]);
    }

    // ── helper ───────────────────────────────────────────────────────

    private function issueTicket(
        Product $product,
        int $merchantId,
        int $outletId,
        int $terminalId,
        int $saleId
    ): void {
        $ticketNo = $this->nextTicketNo();

        $duration = (int) ($product->duration_minutes ?: 120);

        DB::table('tickets')->insert([
            'merchant_id'  => $merchantId,
            'product_id'   => (int) $product->id,
            'outlet_id'    => $outletId,
            'terminal_id'  => $terminalId,
            'sale_id'      => $saleId,
            'ticket_no'    => $ticketNo,
            'qr_payload'   => $ticketNo,
            'amount'       => (int) $product->price,
            'purchased_at' => now(),
            'expired_at'   => now()->addMinutes($duration),
            'status'       => 'active',
            'created_at'   => now(),
            'updated_at'   => now(),
        ]);
    }

    private function nextTicketNo(): string
    {
        do {
            $code = 'TKL-'.now()->format('ymd').'-'.str_pad((string) random_int(0, 999999), 6, '0', STR_PAD_LEFT);
        } while (DB::table('tickets')->where('ticket_no', $code)->exists());

        return $code;
    }

    private function nextInvoiceNo(int $merchantId): string
    {
        do {
            $code = 'INV-'.now()->format('ymdHis').'-'.str_pad((string) random_int(0, 999), 3, '0', STR_PAD_LEFT);
        } while (DB::table('sales')->where('merchant_id', $merchantId)->where('invoice_no', $code)->exists());

        return $code;
    }

    private function openSessionQuery(int $userId, int $terminalId)
    {
        return DB::table('cashier_sessions')
            ->where('user_id', $userId)
            ->where('terminal_id', $terminalId)
            ->whereNull('closed_at')
            ->where('status', 'open');
    }

    // ══════════════════════════════════════════════════════════════════
    // ⭐ F8.4 — MODE KARTU (jalur terpisah; alur tiket tidak disentuh)
    // ══════════════════════════════════════════════════════════════════

    /**
     * Registrasi kartu baru.
     *
     * ⭐ Kartu jadi **aktif** + `registered_at` terisi. Saldo awal (opsional)
     * dicatat lewat ledger ⇒ `card_transactions` ikut terbentuk.
     */
    public function registerCard(Request $request): JsonResponse
    {
        $user = $request->user();

        if (! $user) {
            return $this->error(401, 'Belum login');
        }

        try {
            $card = app(CardRegistrationService::class)->register(
                $request->all(),
                new PrepaidContext(
                    Merchant::query()->findOrFail((int) $user->merchant_id),
                    $user->outlet_id ? Outlet::query()->find((int) $user->outlet_id) : null,
                ),
            );
        } catch (PrepaidBusinessException $e) {
            return PrepaidResponse::business($e->ticketingCode, $e->getMessage(), null);
        }

        return PrepaidResponse::business(TicketingCode::NO_ERROR, 'Kartu terdaftar', [
            'card_id'      => (int) $card->id,
            'card_uid'     => (string) $card->card_uid,
            'card_number'  => $card->card_number !== null ? (string) $card->card_number : '',
            'status'       => (string) $card->status,
            'balance'      => (int) $card->fresh()->balance_cached,
            'registered_at'=> (string) ($card->registered_at?->format('Y-m-d H:i:s') ?? ''),
        ]);
    }

    /**
     * Cari kartu (nomor atau UID) — untuk layar top-up.
     */
    public function searchCard(Request $request): JsonResponse
    {
        $user = $request->user();

        if (! $user) {
            return $this->error(401, 'Belum login');
        }

        try {
            $card = WebCardContext::findCard(
                (int) $user->merchant_id,
                (string) $request->input('card_uid', ''),
                (string) $request->input('card_number', ''),
            );
        } catch (PrepaidBusinessException $e) {
            return PrepaidResponse::business($e->ticketingCode, $e->getMessage(), null);
        }

        return PrepaidResponse::business(TicketingCode::NO_ERROR, null, $this->cardPayload($card));
    }

    /**
     * Daftar kartu milik tenant + saldo.
     */
    public function listCards(Request $request): JsonResponse
    {
        $user = $request->user();

        if (! $user) {
            return $this->error(401, 'Belum login');
        }

        $cards = Card::query()
            ->where('merchant_id', (int) $user->merchant_id)
            ->orderByDesc('id')
            ->limit(200)
            ->get();

        return PrepaidResponse::business(TicketingCode::NO_ERROR, null, [
            'cards' => $cards->map(fn (Card $c) => $this->cardPayload($c))->values()->all(),
        ]);
    }

    /**
     * ⭐ Daftar wahana untuk pemilih gate di layar top-up (O1).
     *
     * Top-up generic **wajib** memilih wahana — tanpa pilihan, server
     * menolak (fail-closed). UI loket memakai endpoint ini untuk
     * mengisi dropdown gate.
     */
    public function cardWahana(Request $request): JsonResponse
    {
        $user = $request->user();

        if (! $user) {
            return $this->error(401, 'Belum login');
        }

        $gates = app(GateScopeResolver::class)->listGates((int) $user->merchant_id);

        // ⭐ Envelope BISNIS (`response.code = 0`) — endpoint kartu lain di
        //   controller ini juga begitu. `normalizeCardResponse` di frontend
        //   hanya menerima `code === 0` sebagai sukses; `code = 200` membuat
        //   UI selalu menampilkan "Gagal memuat daftar kartu".
        return PrepaidResponse::business(TicketingCode::NO_ERROR, null, [
            'wahana' => $gates,
        ]);
    }

    /**
     * ⭐ Top-up kartu — FASE 1 (inquiry).
     *
     * ⭐ Menambahi `TopupService` (dipakai apa adanya): inquiry **TIDAK**
     *   mengkreditkan saldo — hanya membuat approval code.
     */
    public function cardTopupInquiry(Request $request): JsonResponse
    {
        $user = $request->user();

        if (! $user) {
            return $this->error(401, 'Belum login');
        }

        try {
            $ctx = $this->cardContext($request, (int) $user->merchant_id, (int) ($user->outlet_id ?? 0));

            $data = app(TopupService::class)->inquiry($this->topupPayload($request), $ctx);
        } catch (PrepaidBusinessException $e) {
            return PrepaidResponse::business($e->ticketingCode, $e->getMessage(), null);
        }

        return PrepaidResponse::business(TicketingCode::NO_ERROR, null, $data);
    }

    /**
     * ⭐ Top-up kartu — FASE 2 (confirm). Baru di sini saldo dikreditkan.
     */
    public function cardTopupConfirm(Request $request): JsonResponse
    {
        $user = $request->user();

        if (! $user) {
            return $this->error(401, 'Belum login');
        }

        try {
            $ctx = $this->cardContext($request, (int) $user->merchant_id, (int) ($user->outlet_id ?? 0));

            $data = app(TopupService::class)->confirm($this->topupPayload($request), $ctx);
        } catch (PrepaidBusinessException $e) {
            return PrepaidResponse::business($e->ticketingCode, $e->getMessage(), null);
        }

        return PrepaidResponse::business(TicketingCode::NO_ERROR, 'Top-up berhasil', $data);
    }

    /**
     * Bangun konteks prepaid dari SESI (tenant dari user, bukan dari body).
     */
    private function cardContext(Request $request, int $merchantId, int $outletId): PrepaidContext
    {
        $terminal = $this->resolveTerminal($request, $merchantId);

        return new PrepaidContext(
            Merchant::query()->findOrFail($merchantId),
            $outletId ? Outlet::query()->find($outletId) : null,
            $terminal,
        );
    }

    /**
     * ⭐ Payload top-up: `TopupService` mencari kartu dengan `card_number`,
     *   jadi UID diteruskan sebagai `card_number` bila tidak ada nomor.
     */
    private function topupPayload(Request $request): array
    {
        $payload = $request->all();

        $number = trim((string) ($payload['card_number'] ?? ''));
        $uid = trim((string) ($payload['card_uid'] ?? ''));

        if ($number === '' && $uid !== '') {
            $payload['card_number'] = $uid;
        }

        return $payload;
    }

    /**
     * Payload kartu untuk web (angka = integer, bukan string).
     */
    private function cardPayload(Card $card): array
    {
        return [
            'card_id'        => (int) $card->id,
            'card_uid'       => (string) $card->card_uid,
            'card_number'    => $card->card_number !== null ? (string) $card->card_number : '',
            'status'         => (string) $card->status,
            'is_block'       => (bool) $card->is_block,
            'balance'        => (int) $card->currentBalance(),
            // ⭐ FASE 7 — saldo per gate (D1) supaya loket bisa menampilkan
            //   "saldo gate ini" dan struk menyebut gate yang dipakai.
            'gate_balances'  => $card->gateBalancesPayload(),
            'card_expirity'  => $card->card_expirity !== null ? (string) $card->card_expirity : '',
            'registered_at'  => (string) ($card->registered_at?->format('Y-m-d H:i:s') ?? ''),
        ];
    }

    private function resolveTerminal(Request $request, int $merchantId): ?Terminal
    {
        $code = trim((string) ($request->input('terminal') ?? $request->header('X-Terminal') ?? ''));

        if ($code === '') {
            return null;
        }

        $terminal = Terminal::where('terminal_code', $code)->first();

        if (! $terminal || (int) $terminal->merchant_id !== $merchantId || ! $terminal->active) {
            return null;
        }

        return $terminal;
    }

    private function sessionPayload($session): array
    {
        return [
            'id'            => (int) $session->id,
            'status'        => (string) $session->status,
            'opening_cash'  => (int) $session->opening_cash,
            'closing_cash'  => $session->closing_cash !== null ? (int) $session->closing_cash : null,
            'expected_cash' => $session->expected_cash !== null ? (int) $session->expected_cash : null,
            'difference'    => $session->difference !== null ? (int) $session->difference : null,
            'opened_at'     => (string) $session->opened_at,
            'closed_at'     => $session->closed_at !== null ? (string) $session->closed_at : null,
        ];
    }

    private function salePayload($sale): array
    {
        return [
            'id'             => (int) $sale->id,
            'invoice_no'     => (string) $sale->invoice_no,
            'payment_method' => $sale->payment_method,
            'subtotal'       => (int) $sale->sales_total,
            'deposit_total'  => (int) $sale->rental_deposit_total,
            'grand_total'    => (int) $sale->grand_total_transaction,
            'sale_at'        => (string) $sale->sale_at,
            // ⭐ F6.15 — item penjualan ikut dikirim supaya struk bisa
            //   mencantumkan produk (bukan cuma total).
            'items'          => DB::table('sale_items')
                ->where('sale_id', $sale->id)
                ->orderBy('id')
                ->get(['product_name', 'product_code', 'quantity', 'unit_price', 'subtotal'])
                ->map(fn ($item) => [
                    'product_name' => (string) $item->product_name,
                    'product_code' => (string) $item->product_code,
                    'quantity'     => (int) $item->quantity,
                    'unit_price'   => (int) $item->unit_price,
                    'subtotal'     => (int) $item->subtotal,
                ])->values(),
        ];
    }

    private function ticketsOf(int $saleId): array
    {
        return DB::table('tickets')
            ->where('sale_id', $saleId)
            ->orderBy('id')
            ->get(['ticket_no', 'qr_payload', 'amount', 'expired_at'])
            ->map(fn ($t) => [
                'ticket_no'   => (string) $t->ticket_no,
                'qr_payload'  => (string) $t->qr_payload,
                'amount'      => (int) $t->amount,
                'expired_at'  => (string) $t->expired_at,
            ])->values()
            ->all();
    }

    /** Status HTTP untuk kode bisnis. */
    private function httpStatusFor(int $code): int
    {
        return match ($code) {
            401 => 401,
            400 => 400,
            409 => 409,
            default => 422,
        };
    }

    private function ok(array $data): JsonResponse
    {
        return response()->json([
            'response' => ['code' => 200, 'message' => 'OK'],
            'data'     => $data,
        ]);
    }

    private function error(int $code, string $message): JsonResponse
    {
        return response()->json([
            'response' => ['code' => $code, 'message' => $message],
            'data'     => null,
        ], $this->httpStatusFor($code));
    }
}
