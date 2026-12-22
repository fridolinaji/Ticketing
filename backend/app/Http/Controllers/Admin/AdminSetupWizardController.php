<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Models\GateSector;
use App\Models\Product;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Services\Master\AutoNumberService;
use Illuminate\Http\RedirectResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\View\View;

/**
 * ⭐ Wizard setup gerbang & wahana (design doc 22 Des 2026, D2).
 *
 * 1 wizard, 4 langkah — menggantikan 3 form terpisah di 2 halaman.
 * ⭐ `kode_gate` & `terminal_code` DIBUAT OTOMATIS — manusia tak pilih nomor.
 *
 * Kontrak penting:
 *  - Wahana ⇒ Product + ProductSector (+ ProductPrice agar harga historis aman).
 *  - Terminal ⇒ Terminal dengan `terminal_code` otomatis.
 *  - Mapping ⇒ GateSector (terminal ↔ sector wahana).
 */
class AdminSetupWizardController extends Controller
{
    public function __construct(private readonly AutoNumberService $auto) {}

    public function index(Request $request): View
    {
        $merchantId = (int) $request->user()->merchant_id;

        return view('admin.setup-wizard', [
            'types' => TerminalType::query()->orderBy('id')->get(),
            'terminals' => Terminal::query()->where('merchant_id', $merchantId)
                ->with('terminalType')->orderBy('id')->get(),
            'sectors' => ProductSector::query()->where('merchant_id', $merchantId)
                ->with('product')->orderBy('id')->get(),
            'mappings' => GateSector::query()->where('merchant_id', $merchantId)
                ->with(['terminal', 'productSector'])->orderBy('id')->get(),
        ]);
    }

    /**
     * ⭐ Langkah 1 — Tambah Wahana.
     *
     * `kode_gate` otomatis. `product_code` juga otomatis (wajib unique).
     */
    public function storeWahana(Request $request): RedirectResponse
    {
        $data = $request->validate([
            'product_name' => ['required', 'string', 'max:150'],
            'product_type' => ['required', 'string', 'max:50'],
            'price' => ['required', 'integer', 'min:0'],
            'duration_minutes' => ['nullable', 'integer', 'min:0', 'max:1440'],
            'quota_number' => ['nullable', 'integer', 'min:0'],
            'sector_name' => ['nullable', 'string', 'max:150'],
            'active' => ['nullable', 'boolean'],
        ]);

        $merchantId = (int) $request->user()->merchant_id;

        $product = DB::transaction(function () use ($data, $merchantId) {
            $product = Product::create([
                'merchant_id' => $merchantId,
                'code' => $this->auto->nextProductCode($merchantId),
                'name' => $data['product_name'],
                'product_type' => $data['product_type'],
                'price' => (int) $data['price'],
                'duration_minutes' => (int) ($data['duration_minutes'] ?? 0),
                'rental_deposit' => 0,
                'active' => (bool) ($data['active'] ?? true),
            ]);

            ProductSector::create([
                'merchant_id' => $merchantId,
                'product_id' => $product->id,
                'kode_gate' => $this->auto->nextKodeGate($merchantId),
                'quota_number' => (int) ($data['quota_number'] ?? 0),
                'sector_name' => ($data['sector_name'] ?? '') ?: $data['product_name'],
                'active' => true,
            ]);

            // ⭐ WAJIB ikut membuat ProductPrice — `AdminWahanaController::store()`
            //   juga melakukannya. Kalau tidak, harga historis hilang.
            ProductPrice::create([
                'merchant_id' => $merchantId,
                'product_id' => $product->id,
                'price_type' => 'default',
                'price' => (int) $data['price'],
                'effective_from' => today(),
            ]);

            return $product;
        });

        return back()->with('status', 'Wahana "'.$product->name.'" dibuat dengan kode gate otomatis.');
    }

    /**
     * ⭐ Langkah 2 — Tambah Terminal.
     *
     * `terminal_code` otomatis dengan prefix tipe (mis. `GTE-01`).
     */
    public function storeTerminal(Request $request): RedirectResponse
    {
        $data = $request->validate([
            'name' => ['required', 'string', 'max:150'],
            'terminal_type_id' => ['required', 'integer', 'exists:terminal_types,id'],
            'bank_code' => ['nullable', 'string', 'max:100'],
            'bank_mid' => ['nullable', 'string', 'max:100'],
            'bank_tid' => ['nullable', 'string', 'max:100'],
            'active' => ['nullable', 'boolean'],
            'online' => ['nullable', 'boolean'],
        ]);

        $merchantId = (int) $request->user()->merchant_id;
        $type = TerminalType::query()->findOrFail((int) $data['terminal_type_id']);

        $terminal = DB::transaction(function () use ($data, $merchantId, $type) {
            return Terminal::create([
                'merchant_id' => $merchantId,
                'terminal_type_id' => $type->id,
                'terminal_code' => $this->auto->nextTerminalCode(
                    $merchantId,
                    $this->auto->terminalCodePrefix((string) ($type->name ?? ''))
                ),
                'name' => $data['name'],
                'bank_code' => $data['bank_code'] ?? null,
                'bank_mid' => $data['bank_mid'] ?? null,
                'bank_tid' => $data['bank_tid'] ?? null,
                'online' => (bool) ($data['online'] ?? true),
                'active' => (bool) ($data['active'] ?? true),
            ]);
        });

        return back()->with('status', 'Terminal "'.$terminal->name.'" dibuat dengan kode '.$terminal->terminal_code.'.');
    }

    /**
     * ⭐ Langkah 3 — Hubungkan Terminal ke Wahana.
     */
    public function storeMapping(Request $request): RedirectResponse
    {
        $data = $request->validate([
            'terminal_id' => ['required', 'integer', 'exists:terminals,id'],
            'product_sector_id' => ['required', 'integer', 'exists:product_sectors,id'],
            'quota_number' => ['nullable', 'integer', 'min:0'],
        ]);

        $merchantId = (int) $request->user()->merchant_id;

        // ⭐ Fail-closed: terminal & sector HARUS milik tenant admin ini.
        //   Kalau tidak → 404 (jangan bocorkan keberadaan data tenant lain).
        $terminal = Terminal::query()->where('merchant_id', $merchantId)
            ->findOrFail((int) $data['terminal_id']);
        $sector = ProductSector::query()->where('merchant_id', $merchantId)
            ->findOrFail((int) $data['product_sector_id']);

        // ⭐ Idempoten: mapping yang sama sudah ada ⇒ JANGAN 500.
        //   Unique constraint `gate_sectors(terminal_id, product_sector_id)`
        //   ⇒ admin yang klik 2× atau submit ulang form bakal dapat 500.
        //   Perbaiki: pakai `updateOrCreate` + pesan ramah.
        $mapping = GateSector::updateOrCreate(
            [
                'terminal_id' => $terminal->id,
                'product_sector_id' => $sector->id,
            ],
            [
                'merchant_id' => $merchantId,
                'quota_number' => (int) ($data['quota_number'] ?? 0),
            ]
        );

        return back()->with(
            'status',
            'Gerbang '.$terminal->terminal_code.' dipetakan ke kode gate '.$sector->kode_gate
                .($mapping->wasRecentlyCreated ? '.' : ' (pemetaan diperbarui).')
        );
    }
}
