<?php

namespace Tests\Feature\Loket;

use App\Models\Product;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ F6.15 — Guardrail kontrak cetak struk (web app ↔ bridge ↔ printer).
 *
 * Yang dikunci:
 *  1. Modul penyusun struk ada & diekspor dengan nama yang dipakai halaman.
 *  2. Halaman loket punya alur cetak (tombol + fungsi).
 *  3. ⭐ **Printer hanya boleh dihubungi lewat bridge** — web app tidak pernah
 *     bicara printer langsung, dan bridge tetap bridge (bukan browser).
 *  4. Bridge punya endpoint print yang **benar-benar mengirim** (bukan hanya
 *     menghitung byte) ⇒ wajib ada transport + `print()`.
 *  5. Item penjualan ikut di respons supaya struk bisa mencantumkan produk.
 */
class ReceiptPrintTest extends TestCase
{
    use RefreshDatabase;

    private function resource(string $relative): string
    {
        $path = dirname(__DIR__, 3).'/resources/'.$relative;

        $this->assertFileExists($path, "Berkas {$relative} tidak ada.");

        return (string) file_get_contents($path);
    }

    private function bridgeSource(string $relative): string
    {
        $path = dirname(__DIR__, 4).'/device-apps/bridge/src/main/java/id/mdd/ticketing/bridge/'.$relative;

        $this->assertFileExists($path, "Berkas bridge {$relative} tidak ada.");

        return (string) file_get_contents($path);
    }

    public function test_modul_penyusun_struk_ada_dan_ekspor_api_yang_dipakai(): void
    {
        $js = $this->resource('js/receipt.js');

        $this->assertStringContainsString('export function buildReceiptLines', $js);
        $this->assertStringContainsString('export function buildReceiptPayload', $js);
        $this->assertStringContainsString('export function formatRupiah', $js);
        $this->assertStringContainsString('export function padRow', $js);
    }

    public function test_test_js_struk_ada(): void
    {
        $this->assertFileExists(dirname(__DIR__, 3).'/tests/js/receipt.test.mjs');
    }

    public function test_halaman_loket_memakai_modul_struk_dan_tombol_cetak(): void
    {
        $pwa = $this->resource('js/pwa.js');
        $view = $this->resource('views/loket/index.blade.php');

        $this->assertStringContainsString("from './receipt'", $pwa);
        $this->assertStringContainsString('buildReceiptPayload', $pwa);
        $this->assertStringContainsString('printReceipt', $pwa);
        $this->assertStringContainsString("'/print/receipt'", $pwa);

        $this->assertStringContainsString('Cetak Struk', $view);
        $this->assertStringContainsString('printReceipt()', $view);
    }

    public function test_web_app_tidak_langsung_bicara_printer(): void
    {
        $pwa = $this->resource('js/pwa.js');

        // ⭐ Tidak boleh ada koneksi langsung ke printer dari browser.
        foreach (['9100', 'ESC/POS langsung', 'escpos'] as $forbidden) {
            $this->assertStringNotContainsString(
                $forbidden,
                $pwa,
                "Web app tidak boleh bicara printer langsung ({$forbidden}).",
            );
        }
    }

    public function test_bridge_memakai_transport_dan_beneran_mengirim(): void
    {
        $transport = $this->bridgeSource('print/PrintTransport.kt');
        $service = $this->bridgeSource('print/PrintService.kt');
        $routes = $this->bridgeSource('http/BridgeRoutes.kt');

        $this->assertStringContainsString('interface PrintTransport', $transport);
        $this->assertStringContainsString('fun send(bytes: ByteArray): Boolean', $transport);

        // ⭐(print()) wajib memanggil transport — bukan cuma menghitung byte.
        $this->assertStringContainsString('fun print(', $service);
        $this->assertStringContainsString('target.send(payload)', $service);

        $this->assertStringContainsString('"/print/receipt"', $routes);
        $this->assertStringContainsString('service.print(lines)', $routes);
    }

    public function test_respons_penjualan_menyertakan_item(): void
    {
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
        $admin = User::where('username', 'admin')->firstOrFail();

        $product = Product::create([
            'merchant_id'     => (int) $admin->merchant_id,
            'code'            => 'WHA-RECEIPT',
            'name'            => 'Wahana Struk',
            'product_type'    => 'ticket',
            'price'           => 50000,
            'rental_deposit'  => 0,
            'duration_minutes'=> 120,
            'active'          => true,
        ]);

        $this->actingAs($admin)->postJson('/api/web/loket/session/open', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051', 'opening_cash' => 0,
        ])->assertOk();

        $response = $this->actingAs($admin)->postJson('/api/web/loket/sale', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'payment_method' => 'cash',
            'items' => [['product_id' => $product->id, 'quantity' => 2]],
        ]);

        $response->assertOk();

        $items = $response->json('data.sale.items');

        $this->assertIsArray($items);
        $this->assertCount(1, $items);
        $this->assertSame('Wahana Struk', $items[0]['product_name']);
        $this->assertSame(2, (int) $items[0]['quantity']);
        $this->assertSame(100000, (int) $items[0]['subtotal']);
    }
}
