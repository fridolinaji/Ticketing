<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Models\Product;
use App\Models\ProductCategory;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use Illuminate\Http\RedirectResponse;
use Illuminate\Http\Request;
use Illuminate\Validation\Rule;
use Illuminate\View\View;

/**
 * ⭐ F8.5 — Halaman master data Wahana (produk + sektor + harga).
 *
 * ⭐ Padanan sistem existing (Dolan): `/product` + `/product-sector`.
 *   - `products`        → wahana / tiket / paket
 *   - `product_sectors` → **kode_gate + kuota per wahana** — inilah "server
 *     side" dari kuota yang ada di kartu (bridge server ↔ kartu).
 *   - `product_prices`  → harga (default & tambahan, dengan masa berlaku)
 *
 * ⭐ Tenant dari SESI. Harga = **integer** (rupiah penuh), tanpa float.
 */
class AdminWahanaController extends Controller
{
    public function index(Request $request): View
    {
        $user = $request->user();
        $merchantId = (int) $user->merchant_id;

        $products = Product::query()
            ->where('merchant_id', $merchantId)
            ->with(['sectors', 'prices'])
            ->orderBy('code')
            ->get();

        return view('admin.wahana', [
            'products'   => $products,
            'categories' => ProductCategory::query()->orderBy('name')->get(),
            'userName'   => (string) ($user->name ?: $user->username),
            'roleName'   => (string) ($user->role_name ?? ''),
        ]);
    }

    /**
     * Tambah wahana (produk) + sektor + harga dalam satu langkah.
     *
     * ⭐ Satu form = satu wahana utuh, supaya tidak ada produk tanpa sektor
     *   (sektor yang kode_gate-nya dipakai gate).
     */
    public function store(Request $request): RedirectResponse
    {
        $user = $request->user();
        $merchantId = (int) $user->merchant_id;

        $data = $request->validate([
            'product_code' => ['required', 'string', 'max:50', 'unique:products,code'],
            'product_name' => ['required', 'string', 'max:150'],
            'product_type' => ['nullable', 'in:wahana,bundle,wahana_tambahan,event,deposit,ticket,voucher'],
            'category_id'  => ['nullable', 'integer', 'exists:product_categories,id'],
            'duration_minutes' => ['nullable', 'integer', 'min:0', 'max:1440'],
            'rental_deposit'   => ['nullable', 'integer', 'min:0'],
            // ⭐ R1 — 1 wahana = 1 `kode_gate`. `product_sectors` punya UNIQUE
            //   `(merchant_id, kode_gate)`, jadi DB sudah menolak; validasi ini
            //   memberi pesan JELAS (bukan 500) + menutup celah sebelum insert.
            'kode_gate'    => [
                'required', 'integer', 'min:1', 'max:255',
                Rule::unique('product_sectors', 'kode_gate')
                    ->where('merchant_id', $merchantId)
                    ->where('active', true),
            ],
            'sector_name'  => ['required', 'string', 'max:150'],
            'quota_number' => ['nullable', 'integer', 'min:0'],
            'price'        => ['required', 'integer', 'min:0'],
        ]);

        $product = Product::create([
            'merchant_id'       => $merchantId,
            'category_id'       => $data['category_id'] ?? null,
            'code'              => $data['product_code'],
            'name'              => $data['product_name'],
            'product_type'      => $data['product_type'],
            'price'             => (int) $data['price'],
            'rental_deposit'    => (int) ($data['rental_deposit'] ?? 0),
            'duration_minutes'  => $data['duration_minutes'] ?? null,
            'active'            => true,
        ]);

        ProductSector::create([
            'merchant_id'  => $merchantId,
            'product_id'   => (int) $product->id,
            'kode_gate'    => (int) $data['kode_gate'],
            // ⭐ `quota_number` NOT NULL di DB (default 0) ⇒ NULL eksplisit akan
            //   menggagalkan insert. 0 = tak dibatasi per redeem.
            'quota_number' => (int) ($data['quota_number'] ?? 0),
            'sector_name'  => $data['sector_name'],
            'active'       => true,
        ]);

        ProductPrice::create([
            'merchant_id'    => $merchantId,
            'product_id'     => (int) $product->id,
            'price_type'     => 'default',
            'price'          => (int) $data['price'],
            'effective_from' => today(),
        ]);

        return back()->with('status', 'Wahana berhasil ditambahkan.');
    }

    /**
     * Ubah wahana (produk).
     */
    public function update(Request $request, int $product): RedirectResponse
    {
        $user = $request->user();

        $model = Product::query()
            ->where('merchant_id', (int) $user->merchant_id)
            ->findOrFail($product);

        $data = $request->validate([
            'product_name'      => ['required', 'string', 'max:150'],
            'product_type'      => ['required', 'in:wahana,bundle,wahana_tambahan,event,deposit,ticket,voucher'],
            'category_id'       => ['nullable', 'integer', 'exists:product_categories,id'],
            'price'             => ['required', 'integer', 'min:0'],
            'rental_deposit'    => ['nullable', 'integer', 'min:0'],
            'duration_minutes'  => ['nullable', 'integer', 'min:0', 'max:1440'],
            'active'            => ['nullable', 'boolean'],
        ]);

        $model->update([
            'category_id'      => $data['category_id'] ?? null,
            'name'             => $data['product_name'],
            'product_type'     => $data['product_type'],
            'price'            => (int) $data['price'],
            'rental_deposit'   => (int) ($data['rental_deposit'] ?? 0),
            'duration_minutes' => $data['duration_minutes'] ?? null,
            'active'           => $request->boolean('active'),
        ]);

        // ⭐ Harga default ikut diperbarui — harga efektif yang dibaca
        //   gate (`product_prices`) harus sama dengan yang tampil di katalog.
        $defaultPrice = ProductPrice::query()
            ->where('merchant_id', (int) $user->merchant_id)
            ->where('product_id', (int) $model->id)
            ->where('price_type', 'default')
            ->whereNull('effective_to')
            ->orderByDesc('effective_from')
            ->first();

        if ($defaultPrice) {
            $defaultPrice->update(['price' => (int) $data['price']]);
        } else {
            ProductPrice::create([
                'merchant_id'    => (int) $user->merchant_id,
                'product_id'     => (int) $model->id,
                'price_type'     => 'default',
                'price'          => (int) $data['price'],
                'effective_from' => today(),
            ]);
        }

        return back()->with('status', 'Wahana berhasil diperbarui.');
    }
}
