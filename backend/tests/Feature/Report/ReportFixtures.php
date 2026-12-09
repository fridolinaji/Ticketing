<?php

namespace Tests\Feature\Report;

use App\Models\Card;
use App\Models\Merchant;
use App\Models\Outlet;
use App\Models\Product;
use App\Models\Role;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Models\User;
use Database\Seeders\ProductCatalogSeeder;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;

/**
 * Fixture bersama untuk tes report F4.2.
 *
 * ⭐ Tanggal pakai offset WIB eksplisit ("+07") supaya ambang tengah malam
 * diuji di layer DB, bukan di layer PHP. Otomatis ada baris dalam UTC yang
 * setara agar pembuktian "grupby hari = WIB, bukan UTC" bisa dilakukan.
 */
trait ReportFixtures
{
    protected Merchant $merchant;
    protected Outlet $outletA;
    protected Outlet $outletB;
    protected Terminal $terminalA;
    protected Terminal $terminalB;
    protected Product $productA;
    protected Product $productB;

    protected function seedReportFixtures(): void
    {
        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();

        // ⭐ Fixture butuh produk dari katalog F4.1 (WHA-DRAGON-ROLLER /
        //   WHA-HUTAN-JATI). ReferenceDataSeeder hanya membuat WHA-001.
        $this->seed(ProductCatalogSeeder::class);

        $this->outletA = Outlet::where('code', 'taman-kyai-langgeng-1-0051')->firstOrFail();
        $this->outletB = Outlet::create([
            'merchant_id' => $this->merchant->id,
            'code'       => 'OUTLET-2',
            'name'       => 'Outlet Dua',
            'active'     => true,
        ]);

        $this->terminalA = Terminal::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();

        $gateType = TerminalType::where('code', '2')->firstOrFail();
        $this->terminalB = Terminal::create([
            'merchant_id'      => $this->merchant->id,
            'outlet_id'        => $this->outletB->id,
            'terminal_type_id' => $gateType->id,
            'terminal_code'    => 'GATE02',
            'name'             => 'Gerbang Dua',
            'online'           => false,
            'active'           => true,
        ]);

        $this->productA = Product::where('code', 'WHA-DRAGON-ROLLER')->firstOrFail();
        $this->productB = Product::where('code', 'WHA-HUTAN-JATI')->firstOrFail();
    }

    /**
     * Insert satu baris `sales` dengan komponen akuntansi opsional.
     *
     * @param  string  $saleAt  timestamp WITH offset, mis. '2026-11-17 00:30:00+07'
     * @param  array<string,int>  $extra  kolom akuntansi tambahan (voucher, tax, ...)
     */
    protected function insertSale(
        string $saleAt,
        int $grandTotal,
        ?Outlet $outlet = null,
        ?Terminal $terminal = null,
        string $paymentMethod = 'cash',
        ?string $invoiceNo = null,
        array $extra = [],
        ?int $cashierSessionId = null,
    ): int {
        $outlet = $outlet ?? $this->outletA;
        $terminal = $terminal ?? $this->terminalA;

        return (int) DB::table('sales')->insertGetId(array_merge([
            'merchant_id'                 => $this->merchant->id,
            'outlet_id'                   => $outlet->id,
            'terminal_id'                 => $terminal->id,
            'cashier_session_id'          => $cashierSessionId,
            'invoice_no'                  => $invoiceNo ?? 'INV-'.uniqid(),
            'sale_at'                     => $saleAt,
            'sales_total'                 => $grandTotal,
            'rental_deposit_total'        => 0,
            'rental_deposit_refund_total' => 0,
            'voucher_amount'              => 0,
            'tax_value'                   => 0,
            'service_charge'              => 0,
            'void_total'                  => 0,
            'grand_total_transaction'     => $grandTotal,
            'grand_total_with_rental'     => $grandTotal,
            'grand_total_pending_fund'    => 0,
            'grand_total_refund'          => 0,
            'payment_method'              => $paymentMethod,
            'created_at'                  => now(),
        ], $extra));
    }

    /** Insert satu baris `sale_items` (rincian produk dari sebuah sale). */
    protected function insertSaleItem(
        int $saleId,
        Product $product,
        int $quantity,
        int $unitPrice,
        ?int $subtotal = null,
        int $discount = 0,
        ?int $voucherId = null,
    ): int {
        return (int) DB::table('sale_items')->insertGetId([
            'sale_id'      => $saleId,
            'product_id'   => $product->id,
            'product_name' => $product->name,
            'product_code' => $product->code,
            'quantity'     => $quantity,
            'unit_price'   => $unitPrice,
            'price_type'   => 'normal',
            'discount'     => $discount,
            'voucher_id'   => $voucherId,
            'subtotal'     => $subtotal ?? ($quantity * $unitPrice),
            'created_at'   => now(),
        ]);
    }

    /**
     * Insert aturan revenue share.
     *
     * @param  int|null  $productId  null = aturan level OUTLET (bukan per produk)
     */
    protected function insertRevenueShare(
        Outlet $outlet,
        ?Product $product,
        string $percentage,
        int $amountEarned,
    ): int {
        return (int) DB::table('revenue_shares')->insertGetId([
            'merchant_id'   => $this->merchant->id,
            'outlet_id'     => $outlet->id,
            'product_id'    => $product?->id,
            'percentage'    => $percentage,
            'amount_earned' => $amountEarned,
            'created_at'    => now(),
        ]);
    }

    // ── Kartu (F4.4) ───────────────────────────────────────

    /**
     * Insert satu kartu + saldo cache-nya.
     */
    protected function insertCard(
        string $cardUid,
        int $balance = 0,
        string $status = 'active',
        ?string $cardNumber = null,
        int $cardType = 1,
    ): Card {
        $card = Card::create([
            'merchant_id'    => $this->merchant->id,
            'card_uid'       => $cardUid,
            'card_number'    => $cardNumber ?? $cardUid,
            'card_type'      => $cardType,
            'status'         => $status,
            'is_block'       => false,
            'balance_cached' => $balance,
            'registered_at'  => now(),
        ]);

        DB::table('card_balances')->insert([
            'card_id'      => $card->id,
            'prev_balance' => $balance,
            'last_balance' => $balance,
            'diff'         => 0,
            'updated_at'   => now(),
        ]);

        return $card;
    }

    /**
     * Insert satu mutasi kartu.
     *
     * ⭐ `amount` = magnitudo positif (abs), `diff` = bertanda (positif topup,
     * negatif deduct) — persis konvensi `CardLedger::mutate()`.
     *
     * @param  int  $delta  perubahan saldo bertanda
     */
    protected function insertCardTransaction(
        Card $card,
        string $type,
        int $delta,
        string $createdAt,
        ?Terminal $terminal = null,
        ?Outlet $outlet = null,
        int $prevBalance = 0,
        ?string $reffNo = null,
        ?int $kodeGate = null,
    ): int {
        $amount = abs($delta);

        return (int) DB::table('card_transactions')->insertGetId([
            'merchant_id'      => $this->merchant->id,
            'card_id'          => $card->id,
            'terminal_id'      => $terminal?->id,
            'outlet_id'        => $outlet?->id,
            'transaction_type' => $type,
            'kode_gate'        => $kodeGate,
            'amount'           => $amount,
            'prev_balance'     => $prevBalance,
            'last_balance'     => $prevBalance + $delta,
            'diff'             => $delta,
            'reff_no'          => $reffNo,
            'created_at'       => $createdAt,
        ]);
    }

    /**
     * Insert satu sesi kartu (pembacaan kartu di gerbang).
     */
    protected function insertCardSession(
        Card $card,
        string $sessionId,
        int $initialBalance,
        int $lastBalance,
        string $syncedAt,
        ?Terminal $terminal = null,
        ?string $requestTimestamp = null,
    ): int {
        return (int) DB::table('card_sessions')->insertGetId([
            'merchant_id'      => $this->merchant->id,
            'card_id'          => $card->id,
            'terminal_id'      => $terminal?->id,
            'gate_id'          => null,
            'session_id'       => $sessionId,
            'reader_date'      => $requestTimestamp,
            'request_timestamp' => $requestTimestamp === null ? null : $requestTimestamp,
            'initial_balance'  => $initialBalance,
            'last_balance'     => $lastBalance,
            'diff'             => $lastBalance - $initialBalance,
            'synced_at'        => $syncedAt,
        ]);
    }

    /**
     * Insert satu sesi shift kasir.
     */
    protected function insertCashierSession(
        User $user,
        string $openedAt,
        ?string $closedAt = null,
        int $openingCash = 0,
        ?int $closingCash = null,
        ?int $expectedCash = null,
        ?int $difference = null,
        string $status = 'closed',
        ?Outlet $outlet = null,
        ?Terminal $terminal = null,
    ): int {
        $outlet = $outlet ?? $this->outletA;
        $terminal = $terminal ?? $this->terminalA;

        return (int) DB::table('cashier_sessions')->insertGetId([
            'merchant_id'   => $this->merchant->id,
            'outlet_id'     => $outlet->id,
            'terminal_id'   => $terminal->id,
            'user_id'       => $user->id,
            'opened_at'     => $openedAt,
            'closed_at'     => $closedAt,
            'opening_cash'  => $openingCash,
            'closing_cash'  => $closingCash,
            'expected_cash' => $expectedCash,
            'difference'    => $difference,
            'status'        => $status,
        ]);
    }

    /**
     * Buat user kasir kedua (role Outlet) — untuk menguji laporan per kasir.
     */
    protected function insertCashierUser(string $username = 'kasir2'): User
    {
        $role = Role::where('code', 'Outlet')->firstOrFail();

        return User::create([
            'merchant_id'   => $this->merchant->id,
            'outlet_id'     => $this->outletA->id,
            'user_type'     => 'outlet_user',
            'username'      => $username,
            'email'         => $username.'@ecopark.local',
            'password_hash' => Hash::make('secret-'.$username),
            'full_name'     => ucfirst($username),
            'role_id'       => $role->id,
            'role_name'     => 'Outlet',
            'is_active'     => true,
        ]);
    }

    /** Insert satu tiket terbeli (status default 'active'). */
    protected function insertTicket(
        string $purchasedAt,
        int $amount,
        ?Product $product = null,
        ?Outlet $outlet = null,
        ?Terminal $terminal = null,
        string $status = 'active',
        ?string $ticketNo = null,
    ): int {
        $product = $product ?? $this->productA;
        $outlet = $outlet ?? $this->outletA;
        $terminal = $terminal ?? $this->terminalA;

        return (int) DB::table('tickets')->insertGetId([
            'merchant_id'      => $this->merchant->id,
            'product_id'       => $product->id,
            'outlet_id'        => $outlet->id,
            'terminal_id'      => $terminal->id,
            'ticket_no'        => $ticketNo ?? 'TKT-'.uniqid(),
            'amount'           => $amount,
            'purchased_at'     => $purchasedAt,
            'status'           => $status,
            'created_at'       => now(),
            'updated_at'       => now(),
        ]);
    }

    /** Insert jejak audit gate (action: redeem / exit / reject / inquiry). */
    protected function insertUsage(int $ticketId, string $action, string $occurredAt): int
    {
        return (int) DB::table('ticket_usages')->insertGetId([
            'merchant_id' => $this->merchant->id,
            'ticket_id'   => $ticketId,
            'terminal_id' => $this->terminalA->id,
            'action'      => $action,
            'occurred_at' => $occurredAt,
            'created_at'  => now(),
        ]);
    }

    /**
     * Insert mutasi kartu dengan kartu BARU (dibuat otomatis).
     *
     * ⭐ Hanya untuk laporan yang tidak butuh kartu tertentu (mis. graf
     *   transaksi F4.2). Laporan kartu F4.4 memakai `insertCardTransaction()`
     *   dengan kartu eksplisit.
     */
    protected function insertCardTransactionAuto(
        string $transactionType,
        int $amount,
        string $createdAt,
        ?Outlet $outlet = null,
        ?Terminal $terminal = null,
    ): int {
        $outlet = $outlet ?? $this->outletA;
        $terminal = $terminal ?? $this->terminalA;

        $card = $this->insertCard('UID-'.uniqid(), 0, cardNumber: '6281'.random_int(100000000000, 999999999999));

        return $this->insertCardTransaction(
            $card,
            $transactionType,
            +$amount,
            $createdAt,
            $terminal,
            $outlet,
            0,
        );
    }

    /** Admin seeded (SuperAdmin). */
    protected function superAdmin(): User
    {
        return User::where('username', 'admin')->firstOrFail();
    }

    /**
     * Ubah role admin seeded ke role tertentu.
     *
     * ⭐ `role_id` (FK) DAN `role_name` (wire contract) disetel BERSAMAAN —
     * kalau tidak, resolusi role fail-closed dan akses jadi nol.
     */
    protected function userWithRole(string $roleCode): User
    {
        $role = Role::where('code', $roleCode)->firstOrFail();
        $user = User::where('username', 'admin')->firstOrFail();
        $user->forceFill(['role_id' => $role->id, 'role_name' => $roleCode])->save();

        return $user->fresh();
    }
}
