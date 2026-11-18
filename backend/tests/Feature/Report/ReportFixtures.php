<?php

namespace Tests\Feature\Report;

use App\Models\Merchant;
use App\Models\Outlet;
use App\Models\Product;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Models\User;
use Database\Seeders\ProductCatalogSeeder;
use Illuminate\Support\Facades\DB;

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
        $this->merchant = Merchant::where('code', 'ECOPARK')->firstOrFail();

        // ⭐ Fixture butuh produk dari katalog F4.1 (WHA-DRAGON-ROLLER /
        //   WHA-HUTAN-JATI). ReferenceDataSeeder hanya membuat WHA-001.
        $this->seed(ProductCatalogSeeder::class);

        $this->outletA = Outlet::where('code', 'TKL-ECOPARK')->firstOrFail();
        $this->outletB = Outlet::create([
            'merchant_id' => $this->merchant->id,
            'code'       => 'OUTLET-2',
            'name'       => 'Outlet Dua',
            'active'     => true,
        ]);

        $this->terminalA = Terminal::where('terminal_code', 'GATE01')->firstOrFail();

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
     * Insert satu baris `sales`.
     *
     * @param  string  $saleAt  timestamp WITH offset, mis. '2026-11-17 00:30:00+07'
     */
    protected function insertSale(
        string $saleAt,
        int $grandTotal,
        ?Outlet $outlet = null,
        ?Terminal $terminal = null,
        string $paymentMethod = 'cash',
        ?string $invoiceNo = null,
    ): int {
        $outlet = $outlet ?? $this->outletA;
        $terminal = $terminal ?? $this->terminalA;

        return (int) DB::table('sales')->insertGetId([
            'merchant_id'                 => $this->merchant->id,
            'outlet_id'                   => $outlet->id,
            'terminal_id'                 => $terminal->id,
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

    /** Insert mutasi kartu. Butuh kartu supaya FK card_id terpenuhi. */
    protected function insertCardTransaction(
        string $transactionType,
        int $amount,
        string $createdAt,
        ?Outlet $outlet = null,
        ?Terminal $terminal = null,
    ): int {
        $outlet = $outlet ?? $this->outletA;
        $terminal = $terminal ?? $this->terminalA;

        $cardId = (int) DB::table('cards')->insertGetId([
            'merchant_id' => $this->merchant->id,
            'card_uid'    => 'UID-'.uniqid(),
            'card_number' => '6281'.random_int(100000000000, 999999999999),
            'status'      => 'active',
            'created_at'  => now(),
            'updated_at'  => now(),
        ]);

        return (int) DB::table('card_transactions')->insertGetId([
            'merchant_id'      => $this->merchant->id,
            'card_id'          => $cardId,
            'terminal_id'      => $terminal->id,
            'outlet_id'        => $outlet->id,
            'transaction_type' => $transactionType,
            'amount'           => $amount,
            'prev_balance'     => 0,
            'last_balance'     => $amount,
            'diff'             => $amount,
            'created_at'       => $createdAt,
        ]);
    }

    /** Admin seeded (SuperAdmin). */
    protected function superAdmin(): User
    {
        return User::where('username', 'admin')->firstOrFail();
    }
}
