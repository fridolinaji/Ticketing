<?php

namespace App\Support\Report;

/**
 * ⭐ F4.7 — Registry halaman laporan.
 *
 * SATU-SUMBER untuk UI: setiap entri menunjuk endpoint API yang sudah ada
 * (F4.2–F4.6). Halaman Blade cuma render + fetch → tidak ada logika bisnis
 * report yang diduplikasi di layer UI.
 *
 * Format kolom: `key:Label[:tipe]`
 *  - `text`  (default) — teks biasa
 *  - `int`   — bilangan bulat (jumlah)
 *  - `money` — rupiah, ditampilkan dengan pemisah ribuan, TANPA desimal
 *  - `percent` — persen 2 desimal
 *
 * ⭐ Permission di sini WAJIB sama dengan permission route API-nya — kalau
 * beda, halaman terbuka tapi fetch-nya 403.
 */
final class ReportRegistry
{
    /**
     * @return array<string, array{title: string, group: string, endpoint: string, permission: string, columns: array<int, string>, export: ?array{url: string, label: string}}>
     */
    public static function all(): array
    {
        return [
            // ── Pendapatan ────────────────────────────────────
            'revenue-report' => [
                'title' => 'Laporan Pendapatan', 'group' => 'Pendapatan',
                'endpoint' => '/api/reports/revenue/revenue-report', 'permission' => 'report.revenue',
                'columns' => [
                    'invoice_no:No. Invoice', 'sale_at:Waktu', 'outlet_code:Outlet',
                    'terminal_code:Terminal', 'payment_method:Pembayaran',
                    'sales_total:Penjualan:money', 'grand_total_transaction:Total:money',
                    'grand_total_with_rental:Total + Sewa:money',
                ],
                'export' => ['url' => '/api/reports/export/transactions', 'label' => 'Export Transaksi (CSV)'],
            ],
            // ⭐ FASE 7 — "Pendapatan per Wahana" (per kode_gate).
            'gate-revenue-report' => [
                'title' => 'Pendapatan per Wahana', 'group' => 'Pendapatan',
                'endpoint' => '/api/reports/card/gate-revenue-report', 'permission' => 'report.card',
                'columns' => [
                    'kode_gate:Kode Gate:int', 'product_code:Kode Wahana', 'product_name:Nama Wahana',
                    'topup_total:Penjualan:money', 'deduct_total:Terpakai:money',
                    'revenue_total:Pendapatan:money', 'balance_total:Saldo Wahana:money',
                    'transaction_count:Jumlah Transaksi:int',
                ],
                'export' => null,
            ],
            'outlet-revenue-report' => [
                'title' => 'Pendapatan per Outlet', 'group' => 'Pendapatan',
                'endpoint' => '/api/reports/revenue/outlet-revenue-report', 'permission' => 'report.revenue',
                'columns' => [
                    'outlet_code:Outlet', 'transaction_count:Jumlah Transaksi:int',
                    'sales_total:Penjualan:money', 'grand_total_transaction:Total:money',
                    'revenue_share_percentage:Bagi Hasil %:percent', 'revenue_share_amount:Bagi Hasil:money',
                ],
                'export' => null,
            ],
            'product-report' => [
                'title' => 'Pendapatan per Produk', 'group' => 'Pendapatan',
                'endpoint' => '/api/reports/revenue/product-report', 'permission' => 'report.revenue',
                'columns' => [
                    'product_code:Kode Produk', 'product_name:Nama Produk',
                    'quantity_total:Jumlah:int', 'subtotal_total:Subtotal:money',
                    'transaction_count:Jumlah Transaksi:int', 'ratio:Rasio:%:percent',
                ],
                'export' => ['url' => '/api/reports/export/product-ratio', 'label' => 'Export Rasio (CSV)'],
            ],
            'terminal-report' => [
                'title' => 'Pendapatan per Terminal', 'group' => 'Pendapatan',
                'endpoint' => '/api/reports/revenue/terminal-report', 'permission' => 'report.revenue',
                'columns' => [
                    'terminal_code:Terminal', 'outlet_code:Outlet',
                    'transaction_count:Jumlah Transaksi:int', 'grand_total_transaction:Total:money',
                ],
                'export' => null,
            ],

            // ── Kartu ─────────────────────────────────────────
            'card-balance-report' => [
                'title' => 'Saldo Kartu', 'group' => 'Kartu',
                'endpoint' => '/api/reports/card/card-balance-report', 'permission' => 'report.card',
                'columns' => [
                    'card_number:No. Kartu', 'card_uid:UID', 'status:Status',
                    'balance_cached:Saldo:money', 'topup_total:Top-up:money',
                    'deduct_total:Pemakaian:money', 'net_change:Perubahan:money',
                ],
                'export' => null,
            ],
            'card-session-report' => [
                'title' => 'Sesi Kartu', 'group' => 'Kartu',
                'endpoint' => '/api/reports/card/card-session-report', 'permission' => 'report.card',
                'columns' => [
                    'session_id:ID Sesi', 'card_number:No. Kartu', 'terminal_code:Terminal',
                    'initial_balance:Saldo Awal:money', 'last_balance:Saldo Akhir:money',
                    'diff:Selisih:money', 'synced_at:Waktu Sinkron',
                ],
                'export' => null,
            ],
            'card-transaction-report' => [
                'title' => 'Mutasi Kartu', 'group' => 'Kartu',
                'endpoint' => '/api/reports/card/card-transaction-report', 'permission' => 'report.card',
                'columns' => [
                    'created_at:Waktu', 'card_number:No. Kartu', 'transaction_type:Jenis',
                    'amount:Jumlah:money', 'diff:Selisih:money', 'terminal_code:Terminal',
                ],
                'export' => null,
            ],

            // ── Kasir & Uang ──────────────────────────────────
            'cashier-report' => [
                'title' => 'Laporan Kasir', 'group' => 'Kasir & Uang',
                'endpoint' => '/api/reports/cashier/cashier-report', 'permission' => 'report.revenue',
                'columns' => [
                    'username:Kasir', 'session_count:Jumlah Shift:int', 'sales_count:Transaksi:int',
                    'sales_total:Total:money', 'cash_total:Tunai:money', 'non_cash_total:Non-Tunai:money',
                    'difference_total:Selisih Kas:money',
                ],
                'export' => null,
            ],
            'daily-cashier-report' => [
                'title' => 'Rekap Harian Kasir', 'group' => 'Kasir & Uang',
                'endpoint' => '/api/reports/cashier/daily-cashier-report', 'permission' => 'report.revenue',
                'columns' => [
                    'date:Tanggal', 'username:Kasir', 'session_count:Shift:int',
                    'sales_count:Transaksi:int', 'sales_total:Total:money', 'difference_total:Selisih Kas:money',
                ],
                'export' => null,
            ],
            'daily-sales-report' => [
                'title' => 'Rekap Penjualan Harian', 'group' => 'Kasir & Uang',
                'endpoint' => '/api/reports/cashier/daily-sales-report', 'permission' => 'report.revenue',
                'columns' => [
                    'date:Tanggal', 'transaction_count:Transaksi:int', 'sales_total:Penjualan:money',
                    'grand_total_transaction:Total:money', 'cash_total:Tunai:money', 'non_cash_total:Non-Tunai:money',
                ],
                'export' => null,
            ],
            'floating-money-report' => [
                'title' => 'Saldo Mengambang', 'group' => 'Kasir & Uang',
                'endpoint' => '/api/reports/money/floating-money-report', 'permission' => 'report.floating',
                'columns' => [
                    'outlet_code:Outlet', 'card_count:Kartu:int', 'topup_total:Uang Masuk:money',
                    'deduct_total:Saldo Terpakai:money', 'floating_money:Saldo Mengambang:money',
                ],
                'export' => null,
            ],
            'non-cash-payment-report' => [
                'title' => 'Pembayaran Non-Tunai', 'group' => 'Kasir & Uang',
                'endpoint' => '/api/reports/money/non-cash-payment-report', 'permission' => 'report.revenue',
                'columns' => [
                    'payment_method:Metode', 'transaction_count:Transaksi:int',
                    'total_amount:Total:money', 'ratio:Porsi dari Total:%:percent',
                ],
                'export' => null,
            ],

            // ── Lainnya ───────────────────────────────────────
            'operator-product-report' => [
                'title' => 'Penjualan per Operator × Produk', 'group' => 'Lainnya',
                'endpoint' => '/api/reports/others/operator-product-report', 'permission' => 'report.revenue',
                'columns' => [
                    'username:Operator', 'product_code:Produk', 'quantity_total:Jumlah:int',
                    'subtotal_total:Subtotal:money', 'transaction_count:Transaksi:int',
                ],
                'export' => null,
            ],
            'payout-report' => [
                'title' => 'Mutasi Kas', 'group' => 'Lainnya',
                'endpoint' => '/api/reports/others/payout-report', 'permission' => 'report.revenue',
                'columns' => [
                    'outlet_code:Outlet', 'direction:Arah', 'transaction_count:Jumlah:int',
                    'total_amount:Total:money',
                ],
                'export' => null,
            ],
            'redeem-revenue-report' => [
                'title' => 'Pendapatan Redeem per Produk', 'group' => 'Lainnya',
                'endpoint' => '/api/reports/others/redeem-revenue-report', 'permission' => 'report.revenue',
                'columns' => [
                    'product_code:Produk', 'product_name:Nama Produk',
                    'redeem_count:Jumlah Redeem:int', 'amount_total:Total:money',
                ],
                'export' => null,
            ],
            'rental-deposit-refund-report' => [
                'title' => 'Refund Deposit Sewa', 'group' => 'Lainnya',
                'endpoint' => '/api/reports/others/rental-deposit-refund-report', 'permission' => 'report.revenue',
                'columns' => [
                    'created_at:Waktu', 'card_number:No. Kartu', 'amount:Refund:money',
                    'deposit_amount:Deposit:money', 'reason:Alasan',
                ],
                'export' => null,
            ],
            'revenue-share-report' => [
                'title' => 'Bagi Hasil', 'group' => 'Lainnya',
                'endpoint' => '/api/reports/others/revenue-share-report', 'permission' => 'report.revenue',
                'columns' => [
                    'outlet_code:Outlet', 'product_code:Produk', 'percentage:Persentase:percent',
                    'amount_earned:Pendapatan:money',
                ],
                'export' => null,
            ],
            'terminal-card-report' => [
                'title' => 'Kartu per Terminal', 'group' => 'Lainnya',
                'endpoint' => '/api/reports/others/terminal-card-report', 'permission' => 'report.card',
                'columns' => [
                    'terminal_code:Terminal', 'outlet_code:Outlet', 'card_count:Kartu:int',
                    'transaction_count:Transaksi:int', 'topup_total:Top-up:money', 'deduct_total:Pemakaian:money',
                ],
                'export' => null,
            ],
            'ticket-report' => [
                'title' => 'Laporan Tiket', 'group' => 'Lainnya',
                'endpoint' => '/api/reports/others/ticket-report', 'permission' => 'report.transaction',
                'columns' => [
                    'product_code:Produk', 'status:Status', 'ticket_count:Jumlah:int',
                    'amount_total:Total:money', 'redeemed_count:Ditukar:int',
                ],
                'export' => null,
            ],
            'topup-refund-report' => [
                'title' => 'Top-up vs Refund Kartu', 'group' => 'Lainnya',
                'endpoint' => '/api/reports/others/topup-refund-report', 'permission' => 'report.card',
                'columns' => [
                    'card_number:No. Kartu', 'topup_count:Top-up:int', 'topup_total:Total Top-up:money',
                    'refund_count:Refund:int', 'refund_total:Total Refund:money', 'net_amount:Bersih:money',
                ],
                'export' => null,
            ],
            'void-report' => [
                'title' => 'Void Transaksi', 'group' => 'Lainnya',
                'endpoint' => '/api/reports/others/void-report', 'permission' => 'report.transaction',
                'columns' => [
                    'created_at:Waktu', 'card_number:No. Kartu', 'ref_type:Jenis',
                    'amount:Jumlah:money', 'reason:Alasan',
                ],
                'export' => null,
            ],
            'void-card-transaction-report' => [
                'title' => 'Void Mutasi Kartu', 'group' => 'Lainnya',
                'endpoint' => '/api/reports/others/void-card-transaction-report', 'permission' => 'report.card',
                'columns' => [
                    'created_at:Waktu', 'card_number:No. Kartu', 'amount:Jumlah:money',
                    'diff:Selisih:money', 'terminal_code:Terminal',
                ],
                'export' => null,
            ],
        ];
    }

    /**
     * Urutan grup untuk sidebar.
     *
     * @return array<int, string>
     */
    public static function groups(): array
    {
        return ['Pendapatan', 'Kartu', 'Kasir & Uang', 'Lainnya'];
    }

    /**
     * @return array{title: string, group: string, endpoint: string, permission: string, columns: array<int, string>, export: ?array{url: string, label: string}}|null
     */
    public static function find(string $slug): ?array
    {
        return self::all()[$slug] ?? null;
    }

    /**
     * Daftar halaman yang boleh dilihat user (berdasar permission).
     *
     * @return array<string, array<string, mixed>>
     */
    public static function visibleTo(?\App\Models\User $user): array
    {
        $all = self::all();

        if ($user === null) {
            return [];
        }

        if ($user->isSuperAdmin()) {
            return $all;
        }

        return array_filter($all, fn (array $r) => $user->hasPermission($r['permission']));
    }

    /**
     * Parse `key:Label[:tipe]` menjadi struktur kolom.
     *
     * @param  array<int, string>  $columns
     * @return array<int, array{key: string, label: string, type: string}>
     */
    public static function parseColumns(array $columns): array
    {
        $out = [];

        foreach ($columns as $definition) {
            $parts = explode(':', $definition);

            $out[] = [
                'key'   => $parts[0],
                'label' => $parts[1] ?? $parts[0],
                'type'  => $parts[2] ?? 'text',
            ];
        }

        return $out;
    }
}
