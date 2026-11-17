<?php

namespace App\Http\Controllers\Api\Master;

use App\Http\Controllers\Controller;
use App\Models\Merchant;
use App\Services\Master\ProductImportService;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use RuntimeException;

/**
 * ⭐ Endpoint import katalog produk (master wahana/produk).
 *
 * ⭐ Dipakai klien: export CSV dari sistem lama → upload di sini.
 * ⭐ Route-nya di `routes/web.php` (butuh session admin + permission
 *   `master.product`), BUKAN API publik.
 */
class ProductImportController extends Controller
{
    public function __construct(private readonly ProductImportService $service) {}

    /**
     * ⭐ POST multipart: field `file` = CSV.
     * ⭐ `?dry_run=1` → hanya validasi, tidak menulis.
     */
    public function store(Request $request): JsonResponse
    {
        $validated = $request->validate([
            'file' => ['required', 'file', 'mimes:csv,txt', 'max:2048'],
        ]);

        $merchant = Merchant::query()->orderBy('id')->first();

        if ($merchant === null) {
            return response()->json([
                'message' => 'Merchant belum ada. Jalankan seeder reference data dulu.',
            ], 422);
        }

        $dryRun = $request->boolean('dry_run');

        try {
            $csv = (string) file_get_contents($validated['file']->getRealPath());
            $result = $this->service->importCsv($csv, $merchant, $dryRun);
        } catch (RuntimeException $e) {
            return response()->json(['message' => $e->getMessage()], 422);
        }

        return response()->json([
            'data' => $result,
            'meta' => [
                'dry_run' => $dryRun,
                'message' => $dryRun
                    ? 'Dry-run selesai — tidak ada data yang ditulis.'
                    : 'Import selesai.',
            ],
        ]);
    }

    /**
     * ⭐ Halaman form import (panel admin).
     *
     * ⭐ Dipakai user: unduh template → isi → upload → lihat hasil import.
     * ⭐ Route-nya butuh session admin + permission `master.product`.
     */
    public function index()
    {
        return view('admin.products-import', [
            'templateUrl' => route('admin.products.import-template'),
            'importUrl' => route('admin.products.import'),
        ]);
    }

    /**
     * ⭐ Template CSV siap-download.
     */
    public function template(): JsonResponse
    {
        return response()->json([
            'data' => [
                'filename' => 'template-import-produk.csv',
                'content' => $this->service->templateCsv(),
            ],
        ]);
    }
}
