<?php

namespace App\Services\Card;

use App\Exceptions\PrepaidBusinessException;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Support\Facades\DB;

/**
 * ⭐⭐ Resolusi `kode_gate` — SATU-SATUNYA sumber penentu bucket saldo.
 *
 * Fase 4 — `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md`.
 *
 * Rantai resmi (dari DDL, bukan karangan):
 * ```
 * terminals.id
 *   → gate_sectors.terminal_id (+ merchant_id)
 *   → gate_sectors.product_sector_id
 *   → product_sectors.id → product_sectors.kode_gate  ⭐ key bucket (D1)
 *   → product_sectors.product_id → product_prices.price  (price_type='default')
 * ```
 *
 * ⚠️ **Fail-closed, tanpa fallback**:
 *  - Terminal tanpa mapping ⇒ **tolak** (bukan default ke gate mana pun).
 *  - Terminal dengan >1 `kode_gate` ⇒ **tolak** (R2: satu terminal gerbang
 *    hanya boleh satu gate; ambigu = data rusak, jangan menebak).
 *  - Wahana tanpa harga efektif ⇒ **tolak**.
 *
 * D4: pemanggil yang boleh memilih gate secara eksplisit (O1: layar top-up
 * generic) memakai [resolve()]; kalau eksplisit tidak ada, `kode_gate`
 * **tidak ditegau** dari mana pun.
 */
class GateScopeResolver
{
    /**
     * Gate context — terminal gerbang → satu scope yang pasti.
     *
     * @throws PrepaidBusinessException kalau mapping hilang atau ambigu.
     */
    public function forTerminal(int $terminalId, int $merchantId): GateScope
    {
        $sectors = $this->sectorsForTerminal($terminalId, $merchantId);

        if ($sectors->isEmpty()) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Terminal ini tidak punya produk yang boleh dijual'
            );
        }

        $distinct = $sectors->pluck('kode_gate')->unique()->sort()->values();

        if ($distinct->count() > 1) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Terminal ini memetakan '.count($distinct).' gate (kode_gate '
                .$distinct->implode(', ').') — satu terminal gerbang hanya boleh satu gate'
            );
        }

        return $this->scopeFromSector($sectors->first(), $merchantId);
    }

    /**
     * ⭐ Daftar wahana yang boleh dipilih kasir di layar top-up (O1).
     *
     * Layar top-up generic **wajib** memilih wahana — jadi UI butuh
     * daftar gate milik tenant. Sumbernya `product_sectors` aktif
     * (satu baris = satu `kode_gate`).
     *
     * @return array<int,array{kode_gate:int,name:string,product_name:string,fee:int,quota_number:int}>
     */
    public function listGates(int $merchantId): array
    {
        $sectors = DB::table('product_sectors as ps')
            ->join('products as p', 'p.id', '=', 'ps.product_id')
            ->where('ps.merchant_id', $merchantId)
            ->where('ps.active', true)
            ->whereNull('p.deleted_at')
            ->orderBy('ps.kode_gate')
            ->get([
                'ps.kode_gate',
                'ps.sector_name',
                'ps.quota_number',
                'ps.product_id',
                'p.name as product_name',
            ]);

        if ($sectors->isEmpty()) {
            return [];
        }

        // ⭐ Harga efektif per produk — sama aturan D6 (`price_type='default'`).
        $productIds = $sectors->pluck('product_id')->unique()->all();
        $fees = [];

        foreach ($productIds as $productId) {
            $price = ProductPrice::query()
                ->where('product_id', (int) $productId)
                ->where('price_type', 'default')
                ->where(function ($q) {
                    $q->whereNull('effective_from')->orWhere('effective_from', '<=', now());
                })
                ->where(function ($q) {
                    $q->whereNull('effective_to')->orWhere('effective_to', '>=', now());
                })
                ->orderByRaw('effective_from DESC NULLS LAST')
                ->orderByDesc('id')
                ->first();

            $fees[(int) $productId] = $price ? (int) $price->price : 0;
        }

        return $sectors->map(fn ($s) => [
            'kode_gate'    => (int) $s->kode_gate,
            'name'         => (string) ($s->sector_name ?: $s->product_name),
            'product_name' => (string) $s->product_name,
            'fee'          => $fees[(int) $s->product_id] ?? 0,
            'quota_number' => (int) $s->quota_number,
        ])->values()->all();
    }

    /**
     * Scope untuk satu `kode_gate` eksplisit (dipilih di layar — O1).
     *
     * @throws PrepaidBusinessException kalau `kode_gate` tidak dikenal/inaktif.
     */
    public function forKodeGate(int $merchantId, int $kodeGate): GateScope
    {
        if ($kodeGate <= 0) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'kode_gate tidak valid'
            );
        }

        $sector = ProductSector::query()
            ->where('merchant_id', $merchantId)
            ->where('kode_gate', $kodeGate)
            ->first();

        if (! $sector) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'kode_gate '.$kodeGate.' tidak dikenal untuk tenant ini'
            );
        }

        if (! $sector->active) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'kode_gate '.$kodeGate.' sedang tidak aktif'
            );
        }

        return $this->scopeFromSector($sector, $merchantId);
    }

    /**
     * ⭐ Resolusi untuk operasi yang **boleh** menerima gate eksplisit
     * (top-up generic — O1). Aturan:
     *  1. ada `kode_gate` eksplisit ⇒ pakai itu (divalidasi);
     *  2. tidak ada ⇒ kalau terminal punya tepat 1 gate, pakai itu;
     *  3. tidak ada & terminal punya >1 gate ⇒ **tolak** (wajib pilih wahana);
     *  4. tidak ada & terminal tidak punya mapping ⇒ **tolak**.
     *
     * @throws PrepaidBusinessException
     */
    public function resolve(?int $explicitKodeGate, int $merchantId, ?int $terminalId): GateScope
    {
        if ($explicitKodeGate !== null && $explicitKodeGate > 0) {
            return $this->forKodeGate($merchantId, $explicitKodeGate);
        }

        if ($terminalId === null) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'kode_gate wajib diisi'
            );
        }

        $sectors = $this->sectorsForTerminal($terminalId, $merchantId);
        $distinct = $sectors->pluck('kode_gate')->unique()->sort()->values();

        if ($distinct->count() === 1) {
            return $this->scopeFromSector($sectors->first(), $merchantId);
        }

        if ($distinct->isEmpty()) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'kode_gate wajib diisi — terminal ini tidak punya wahana yang bisa dipilih'
            );
        }

        throw new PrepaidBusinessException(
            TicketingCode::ERROR_HOST_VALIDATION_FAILED,
            'kode_gate wajib diisi — terminal ini memetakan '.$distinct->count().' wahana'
        );
    }

    /**
     * Baris `product_sectors` milik terminal (aktif saja).
     *
     * @return \Illuminate\Support\Collection<int,object>
     */
    private function sectorsForTerminal(int $terminalId, int $merchantId)
    {
        return DB::table('gate_sectors as gs')
            ->join('product_sectors as ps', 'ps.id', '=', 'gs.product_sector_id')
            ->where('gs.merchant_id', $merchantId)
            ->where('gs.terminal_id', $terminalId)
            ->where('ps.active', true)
            ->select([
                'ps.id as product_sector_id',
                'ps.product_id',
                'ps.kode_gate',
                'ps.quota_number',
                'ps.active',
            ])
            ->get();
    }

    /**
     * Bangun scope dari satu baris `product_sectors` + harga efektif.
     */
    private function scopeFromSector(object $sector, int $merchantId): GateScope
    {
        if (! $sector->active) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Produk untuk gate ini sedang tidak aktif'
            );
        }

        return new GateScope(
            kodeGate: (int) $sector->kode_gate,
            productId: (int) $sector->product_id,
            // ⭐ Normalisasi nama kolom: baris dari `gate_sectors` JOIN memakai
            //   alias `product_sector_id`, sedangkan model Eloquent memakai `id`.
            productSectorId: (int) ($sector->product_sector_id ?? $sector->id),
            fee: $this->feeForProduct((int) $sector->product_id),
            quotaNumber: (int) $sector->quota_number,
        );
    }

    /**
     * Harga efektif gate — `price_type='default'` (D6: season pricing di luar
     * scope plan ini; go-live diblokir bila klien memakai `high_season`).
     *
     * ⚠️ Tanpa filter `price_type`, `->first()` akan memilih acak antar tipe
     * harga ⇒ fee gerbang bisa berubah sendiri. D6 mengunci satu tipe.
     */
    private function feeForProduct(int $productId): int
    {
        $price = ProductPrice::query()
            ->where('product_id', $productId)
            ->where('price_type', 'default')
            ->where(function ($q) {
                $q->whereNull('effective_from')->orWhere('effective_from', '<=', now());
            })
            ->where(function ($q) {
                $q->whereNull('effective_to')->orWhere('effective_to', '>=', now());
            })
            ->orderByRaw('effective_from DESC NULLS LAST')
            ->orderByDesc('id')
            ->first();

        if (! $price) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Harga produk untuk gate ini belum ditetapkan'
            );
        }

        return (int) $price->price;
    }
}
