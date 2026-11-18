<?php

namespace App\Services\Report;

use App\Support\Report\ReportContext;
use Illuminate\Database\Query\Builder;

/**
 * ⭐ F4.2 — Helper agregasi laporan.
 *
 * Semua helper di sini READ-ONLY dan berjalan di atas Query Builder:
 *  - `sum` / `total`  -> angka uang integer (bukan float, bukan string)
 *  - `applyRange`     -> batas rentang diterapkan di DB, bukan di PHP
 *  - `daily`          -> pengelompokan per HARI WIB (bukan UTC!)
 *
 * ⭐ Why daily() penting: kolom waktu disimpan sebagai TIMESTAMPTZ (UTC).
 *   Pengelompokan harus memakai hari kalender WIB, sehingga transaksi
 *   2026-11-16 17:30 UTC (= 2026-11-17 00:30 WIB) masuk bucket 17 Nov.
 *
 * ⭐ Anti SQL injection: nama kolom divalidasi terhadap WHITELIST.
 *   Nama kolom tidak bisa diparameterisasi di SQL, jadi harus disaring.
 */
class ReportService
{
    /**
     * ⭐ Whitelist kolom yang boleh dipakai di agregasi laporan.
     * Sengaja sempit — menambah kolom = conscious decision, bukan bebas.
     */
    private const ALLOWED_COLUMNS = [
        // sales
        'sales_total', 'rental_deposit_total', 'rental_deposit_refund_total',
        'voucher_amount', 'tax_value', 'service_charge', 'void_total',
        'grand_total_transaction', 'grand_total_with_rental',
        'grand_total_pending_fund', 'grand_total_refund',
        // ticket & kartu
        'amount', 'diff', 'prev_balance', 'last_balance', 'initial_balance', 'card_id',
        // sale_items (rincian produk di dalam transaksi)
        'subtotal', 'quantity', 'discount', 'unit_price',
        // generik
        'id', 'merchant_id', 'outlet_id', 'terminal_id', 'product_id', 'ticket_id',
    ];

    /**
     * ⭐ Whitelist kolom tanggal yang boleh dipakai pada filter/group-by.
     */
    private const ALLOWED_DATE_COLUMNS = [
        'sale_at', 'purchased_at', 'occurred_at', 'created_at', 'redeemed_at',
        'exited_at', 'expired_at',
        // kartu: waktu SERVER untuk rentang laporan
        'synced_at', 'request_timestamp',
        // shift kasir
        'opened_at', 'closed_at',
    ];

    /**
     * Total satu kolom pada query — selalu INTEGER (0 kalau tabel kosong).
     *
     * @param  Builder  $query   query dasar (sudah ter-scope tenant)
     * @param  string   $column  nama kolom, boleh ber-alias (mis. 's.amount')
     */
    public function sum(Builder $query, string $column): int
    {
        $this->assertColumn($column);

        $value = $query->sum($column);

        // ⭐ Postgres mengembalikan numeric sebagai string; uang TIDAK boleh float.
        return $value === null ? 0 : (int) $value;
    }

    /** Jumlah baris pada query. */
    public function total(Builder $query): int
    {
        return (int) $query->count();
    }

    /**
     * ⭐ Jumlah nilai UNIK pada satu kolom (mis. tiket berbeda yang di-redeem).
     *
     * Catatan: `->distinct()->count()` TIDAK bisa dipakai — Laravel membuang
     * kolom select saat aggregate, sehingga hasilnya jadi COUNT(*) biasa.
     * Karena itu kolom sengaja diteruskan ke `count($column)`.
     */
    public function distinctCount(Builder $query, string $column): int
    {
        $this->assertColumn($column);

        return (int) $query->distinct()->count($column);
    }

    /**
     * Terapkan batas rentang tanggal pada query.
     *
     * ⭐ Batas bawah INKLUSIF, batas atas EKSKLUSIF — supaya baris tepat di
     *   pergantian hari WIB tidak terhitung dua kali.
     */
    public function applyRange(Builder $query, string $dateColumn, ReportContext $ctx): Builder
    {
        $this->assertDateColumn($dateColumn);

        return $query
            ->where($dateColumn, '>=', $ctx->fromBound())
            ->where($dateColumn, '<', $ctx->toBound());
    }

    /**
     * ⭐ Agregasi per HARI WIB.
     *
     * @return array<int, array{date: string, value: int}>
     */
    public function daily(
        Builder $query,
        string $dateColumn,
        string $valueColumn,
        ReportContext $ctx,
    ): array {
        $this->assertDateColumn($dateColumn);
        $this->assertColumn($valueColumn);

        $dayExpr = $this->dayExpression($dateColumn);

        $rows = $this->applyRange($query, $dateColumn, $ctx)
            ->selectRaw("{$dayExpr} as bucket_date")
            ->selectRaw("COALESCE(SUM({$valueColumn}), 0) as bucket_value")
            ->groupByRaw($dayExpr)
            ->orderByRaw($dayExpr)
            ->get();

        return $rows->map(fn ($r) => [
            'date'  => (string) $r->bucket_date,
            'value' => (int) $r->bucket_value,
        ])->all();
    }

    /**
     * ⭐ Ekspresi SQL "hari kalender WIB" untuk kolom timestamptz.
     *
     * `AT TIME ZONE` pada kolom TIMESTAMPTZ menghasilkan timestamp LOKAL
     * (tanpa timezone) —(::date) lalu memotong ke tanggal kalender lokal.
     */
    public function dayExpression(string $dateColumn): string
    {
        $this->assertDateColumn($dateColumn);

        return "({$dateColumn} AT TIME ZONE '".ReportContext::TIMEZONE."')::date";
    }

    // ── Scope tenant ────────────────────────────────────────────

    /** Batasi query ke tenant yang dipilih konteks (null = semua tenant). */
    public function scopeMerchant(Builder $query, ReportContext $ctx, string $column = 'merchant_id'): Builder
    {
        if ($ctx->merchantId !== null) {
            $query->where($column, $ctx->merchantId);
        }

        return $query;
    }

    /** Batasi query ke outlet yang dipilih konteks (null = semua outlet). */
    public function scopeOutlet(Builder $query, ReportContext $ctx, string $column = 'outlet_id'): Builder
    {
        if ($ctx->outletId !== null) {
            $query->where($column, $ctx->outletId);
        }

        return $query;
    }

    /** Batasi query ke terminal yang dipilih konteks (null = semua terminal). */
    public function scopeTerminal(Builder $query, ReportContext $ctx, string $column = 'terminal_id'): Builder
    {
        if ($ctx->terminalId !== null) {
            $query->where($column, $ctx->terminalId);
        }

        return $query;
    }

    // ── Guard ───────────────────────────────────────────────────

    /**
     * ⭐ Guard whitelist nama kolom.
     *
     * Bentuk yang diterima: `column` atau `alias.column`.
     * Alias hanya boleh identifier sederhana; nama kolom HARUS ada di whitelist.
     */
    private function assertColumn(string $column): void
    {
        if (! $this->isWhitelisted($column, self::ALLOWED_COLUMNS)) {
            throw new \InvalidArgumentException("Kolom tidak diizinkan untuk agregasi: {$column}");
        }
    }

    /** ⭐ Guard whitelist nama kolom tanggal. */
    private function assertDateColumn(string $column): void
    {
        if (! $this->isWhitelisted($column, self::ALLOWED_DATE_COLUMNS)) {
            throw new \InvalidArgumentException("Kolom tanggal tidak diizinkan: {$column}");
        }
    }

    /**
     * @param  array<int, string>  $allowed
     */
    private function isWhitelisted(string $column, array $allowed): bool
    {
        $parts = explode('.', $column);

        if (count($parts) > 2) {
            return false;
        }

        foreach ($parts as $part) {
            if (! preg_match('/^[a-z_][a-z0-9_]*$/i', $part)) {
                return false;
            }
        }

        return in_array(end($parts), $allowed, true);
    }
}
