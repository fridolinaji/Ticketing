<?php

namespace App\Support\Report;

/**
 * ⭐ F4.7 — Registry widget dashboard (8 endpoint F4.2).
 *
 * Sama seperti `ReportRegistry`: satu sumber untuk UI. Widget diambil dari
 * endpoint API yang sudah ada, jadi tidak ada perhitungan yang diduplikasi.
 *
 * `kind` menentukan cara render:
 *  - `kpi`   → kartu angka (summary)
 *  - `bars`  → graf batang sederhana (CSS, tanpa library chart)
 *  - `table` → tabel ringkas
 */
final class DashboardRegistry
{
    /**
     * @return array<int, array{slug: string, title: string, endpoint: string, permission: string, kind: string, columns: array<int, string>, kpis: array<int, string>}>
     */
    public static function all(): array
    {
        return [
            [
                'slug' => 'summary', 'title' => 'Ringkasan',
                'endpoint' => '/api/reports/dashboard/summary', 'permission' => 'report.revenue',
                'kind' => 'kpi', 'columns' => [],
                'kpis' => [
                    'total_revenue:Total Pendapatan:money', 'total_sales:Total Penjualan:int',
                    'total_tickets:Total Tiket:int', 'total_visitors:Pengunjung:int',
                ],
            ],
            [
                'slug' => 'revenue-daily', 'title' => 'Pendapatan Harian',
                'endpoint' => '/api/reports/dashboard/summary', 'permission' => 'report.revenue',
                'kind' => 'bars', 'columns' => [],
                'kpis' => ['date:Tanggal', 'revenue:Pendapatan:money'],
            ],
            [
                'slug' => 'operator', 'title' => 'Pendapatan per Outlet',
                'endpoint' => '/api/reports/dashboard/operator', 'permission' => 'report.revenue',
                'kind' => 'table', 'columns' => [
                    'outlet_code:Outlet', 'revenue:Pendapatan:money', 'sales_count:Transaksi:int',
                ], 'kpis' => [],
            ],
            [
                'slug' => 'visitor-graph', 'title' => 'Pengunjung per Hari',
                'endpoint' => '/api/reports/dashboard/visitor-graph', 'permission' => 'report.transaction',
                'kind' => 'bars', 'columns' => [],
                'kpis' => ['date:Tanggal', 'visitors:Pengunjung:int', 'tickets_amount:Nilai Tiket:money'],
            ],
            [
                'slug' => 'visitor-graph-operator', 'title' => 'Pengunjung per Outlet',
                'endpoint' => '/api/reports/dashboard/visitor-graph-operator', 'permission' => 'report.transaction',
                'kind' => 'table', 'columns' => [
                    'date:Tanggal', 'outlet_code:Outlet', 'visitors:Pengunjung:int', 'tickets_amount:Nilai Tiket:money',
                ], 'kpis' => [],
            ],
            [
                'slug' => 'transaction-graph', 'title' => 'Mutasi Kartu per Jenis',
                'endpoint' => '/api/reports/dashboard/transaction-graph', 'permission' => 'report.card',
                'kind' => 'table', 'columns' => [
                    'transaction_type:Jenis', 'count:Jumlah:int', 'amount:Nilai:money',
                ], 'kpis' => [],
            ],
            [
                'slug' => 'ticket-graph', 'title' => 'Tiket per Produk',
                'endpoint' => '/api/reports/dashboard/ticket-graph', 'permission' => 'report.transaction',
                'kind' => 'table', 'columns' => [
                    'product_code:Produk', 'count:Jumlah:int', 'amount:Nilai:money',
                ], 'kpis' => [],
            ],
            [
                'slug' => 'ticket-merchant', 'title' => 'Tiket per Tenant',
                'endpoint' => '/api/reports/dashboard/ticket-merchant', 'permission' => 'report.transaction',
                'kind' => 'table', 'columns' => [
                    'merchant_code:Tenant', 'tickets:Jumlah:int', 'amount:Nilai:money',
                ], 'kpis' => [],
            ],
            [
                'slug' => 'ticket-merchant-operator', 'title' => 'Tiket per Tenant × Outlet',
                'endpoint' => '/api/reports/dashboard/ticket-merchant-operator', 'permission' => 'report.transaction',
                'kind' => 'table', 'columns' => [
                    'merchant_code:Tenant', 'outlet_code:Outlet', 'tickets:Jumlah:int', 'amount:Nilai:money',
                ], 'kpis' => [],
            ],
        ];
    }

    /**
     * Widget yang boleh dilihat user (permission fail-closed).
     *
     * @return array<int, array<string, mixed>>
     */
    public static function visibleTo(?\App\Models\User $user): array
    {
        if ($user === null) {
            return [];
        }

        return array_values(array_filter(
            self::all(),
            fn (array $w) => $user->isSuperAdmin() || $user->hasPermission($w['permission']),
        ));
    }

    /**
     * Parse definisi `key:Label[:tipe]` untuk KPI dan kolom.
     *
     * @param  array<int, string>  $definitions
     * @return array<int, array{key: string, label: string, type: string}>
     */
    public static function parse(array $definitions): array
    {
        $out = [];

        foreach ($definitions as $definition) {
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
