<?php

namespace App\Services\Sync;

use App\Models\GateSector;
use App\Models\Product;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use App\Models\Terminal;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ Master data untuk device yang jalan OFFLINE.
 *
 * ⭐ Gate 100% offline (keputusan Aji) → gate tidak bisa query server saat
 * melayani pelanggan. Semua yang dibutuhkan gate harus di-SYNC lebih dulu:
 *
 *  - **kode gate + nama**  → dari `product_sectors.kode_gate` + `sector_name`
 *    (model wire: `GateName { kodeGate, nameGate }` — camelCase, tanpa
 *     `@SerializedName`)
 *  - **kuota master**      → `product_sectors.quota_number`
 *  - **harga**             → `product_prices` terbaru yang masih berlaku
 *  - **produk & terminal** → daftar aktif
 */
class MasterDataService
{
    /**
     * @return array{gates:list<array>,products:list<array>,terminals:list<array>}
     */
    public function forMerchant(int $merchantId, ?int $terminalId = null): array
    {
        return [
            'gates'     => $this->gates($merchantId, $terminalId),
            'products'  => $this->products($merchantId),
            'terminals' => $this->terminals($merchantId),
        ];
    }

    /**
     * Daftar gate (kode gate + nama + kuota master + harga).
     *
     * @return list<array{kodeGate:int,nameGate:string,quantity:int,price:int,productCode:string}>
     */
    public function gates(int $merchantId, ?int $terminalId = null): array
    {
        $query = ProductSector::query()
            ->where('merchant_id', $merchantId)
            ->where('active', true);

        if ($terminalId !== null) {
            // ⭐ Gate hanya butuh gate yang memang ditugaskan ke terminalnya.
            $sectorIds = GateSector::query()
                ->where('merchant_id', $merchantId)
                ->where('terminal_id', $terminalId)
                ->pluck('product_sector_id')
                ->all();

            $query->whereIn('id', $sectorIds);
        }

        $sectors = $query->orderBy('kode_gate')->get();

        $prices = $this->effectivePrices($merchantId);

        $out = [];
        foreach ($sectors as $sector) {
            $product = $sector->product;
            $out[] = [
                'kodeGate'    => (int) $sector->kode_gate,
                'nameGate'    => (string) ($sector->sector_name ?: ($product?->name ?? '')),
                // ⭐ kuota master = sisa kuota yang boleh/pdf diTerminal
                'quantity'    => (int) $sector->quota_number,
                'price'       => (int) ($prices[$sector->product_id] ?? ($product?->price ?? 0)),
                'productCode' => (string) ($product?->code ?? ''),
            ];
        }

        return $out;
    }

    /**
     * @return list<array{code:string,name:string,price:int,deposit:int,duration:int}>
     */
    public function products(int $merchantId): array
    {
        $prices = $this->effectivePrices($merchantId);

        return Product::query()
            ->where('merchant_id', $merchantId)
            ->where('active', true)
            ->orderBy('code')
            ->get()
            ->map(fn ($p) => [
                'code'     => (string) $p->code,
                'name'     => (string) $p->name,
                'price'    => (int) ($prices[$p->id] ?? $p->price),
                'deposit'  => (int) $p->rental_deposit,
                'duration' => (int) $p->duration_minutes,
            ])
            ->all();
    }

    /**
     * @return list<array{terminal:string,name:string,type:string,online:bool}>
     */
    public function terminals(int $merchantId): array
    {
        return Terminal::query()
            ->where('merchant_id', $merchantId)
            ->orderBy('terminal_code')
            ->get()
            ->map(fn ($t) => [
                'terminal' => (string) $t->terminal_code,
                'name'     => (string) $t->name,
                'type'     => (string) ($t->terminalType?->code ?? ''),
                'online'   => (bool) $t->online,
            ])
            ->all();
    }

    /**
     * Harga efektif terbaru per produk.
     *
     * @return array<int,int> product_id => price
     */
    private function effectivePrices(int $merchantId): array
    {
        return DB::table('product_prices')
            ->where('merchant_id', $merchantId)
            ->where(function ($q) {
                $q->whereNull('effective_to')->orWhere('effective_to', '>=', now()->toDateString());
            })
            ->orderBy('effective_from')
            ->get()
            ->groupBy('product_id')
            ->map(fn ($rows) => (int) $rows->last()->price)
            ->all();
    }
}
