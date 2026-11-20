<?php

namespace Tests\Feature\Gate;

use Tests\TestCase;

/**
 * ⭐ F6.13 — Guardrail kontrak antrean offline.
 *
 * Unit test JS-nya ada di `backend/tests/js/` (dijalankan `node --test`).
 * Test ini menjaga **kontrak** antar sisi server ↔ web app:
 *
 *  1. Berkas JS offline ada & diekspor dengan nama yang dipakai halaman gate.
 *  2. Route sinkron ada & berada di bawah guardrail sesi + lisensi.
 *  3. Service worker punya handler background sync.
 *  4. ⭐ Antrean offline **tidak boleh** menyimpan kredensial apa pun.
 */
class OfflineQueueContractTest extends TestCase
{
    /** Buang komentar blok & baris dari kode JS. */
    private function stripComments(string $js): string
    {
        $js = preg_replace('#/\*.*?\*/#s', '', $js);
        $js = preg_replace('#(^|\s)//.*$#m', '$1', $js);

        return (string) $js;
    }

    private function resource(string $relative): string
    {
        $path = dirname(__DIR__, 3).'/resources/'.$relative;

        $this->assertFileExists($path, "Berkas {$relative} tidak ada.");

        return (string) file_get_contents($path);
    }

    public function test_berkas_js_offline_ada(): void
    {
        $this->assertFileExists(dirname(__DIR__, 3).'/resources/js/offline-validator.js');
        $this->assertFileExists(dirname(__DIR__, 3).'/resources/js/offline-queue.js');
        $this->assertFileExists(dirname(__DIR__, 3).'/tests/js/offline-validator.test.mjs');
    }

    public function test_validator_mengekspor_api_yang_dipakai_halaman_gate(): void
    {
        $js = $this->resource('js/offline-validator.js');

        $this->assertStringContainsString('export const RC', $js);
        $this->assertStringContainsString('export function validateOffline', $js);
        $this->assertStringContainsString('export function buildQueueItem', $js);
        $this->assertStringContainsString('export function buildBatchRef', $js);

        // ⭐ Kode hasil harus sama dengan kontrak gate di backend.
        $this->assertStringContainsString('OK: 200', $js);
        $this->assertStringContainsString('EXPIRED: 601', $js);
        $this->assertStringContainsString('ALREADY_USED: 602', $js);
        $this->assertStringContainsString('NOT_FOUND: 404', $js);
    }

    public function test_queue_menyimpan_tiket_dan_antrean(): void
    {
        $js = $this->resource('js/offline-queue.js');

        $this->assertStringContainsString("STORE_TICKETS = 'tickets'", $js);
        $this->assertStringContainsString("STORE_QUEUE = 'queue'", $js);
        $this->assertStringContainsString('cacheTicket', $js);
        $this->assertStringContainsString('markUsed', $js);
        $this->assertStringContainsString('enqueue', $js);
        $this->assertStringContainsString('removeItems', $js);
    }

    public function test_antrean_offline_tidak_menyimpan_kredensial(): void
    {
        // ⭐ Hanya **kode** yang diperiksa (komentar dibuang) — dokumentasi
        //   boleh menjelaskan bahwa kredensial memang tidak disimpan.
        $queue = $this->stripComments($this->resource('js/offline-queue.js'));

        foreach (['token', 'secret', 'password', 'credential', 'Authorization'] as $forbidden) {
            $this->assertStringNotContainsString(
                $forbidden,
                $queue,
                "Antrean offline tidak boleh menyimpan kredensial ({$forbidden}).",
            );
        }
    }

    public function test_halaman_gate_menggunakan_modul_offline(): void
    {
        $js = $this->resource('js/pwa.js');

        $this->assertStringContainsString("from './offline-queue'", $js);
        $this->assertStringContainsString("from './offline-validator'", $js);
        $this->assertStringContainsString('flushQueue', $js);
        $this->assertStringContainsString('inquiryOffline', $js);
        $this->assertStringContainsString('redeemOffline', $js);
        $this->assertStringContainsString('/api/web/gate/sync/batch', $js);
    }

    public function test_service_worker_punya_background_sync(): void
    {
        $sw = (string) file_get_contents(dirname(__DIR__, 3).'/public/sw.js');

        $this->assertStringContainsString("addEventListener('sync'", $sw);
        $this->assertStringContainsString('ticketing-offline-queue', $sw);
        $this->assertStringContainsString('flush-offline-queue', $sw);
    }

    public function test_route_sinkron_terdaftar_dengan_guardrail_sesi(): void
    {
        $routes = collect(app('router')->getRoutes())->map(fn ($route) => [
            'uri'    => $route->uri(),
            'method' => implode('|', $route->methods()),
            'action' => $route->getActionName(),
            'middleware' => $route->gatherMiddleware(),
        ]);

        $route = $routes->first(function ($item) {
            return $item['uri'] === 'api/web/gate/sync/batch'
                && str_contains($item['method'], 'POST');
        });

        $this->assertNotNull($route, 'Route POST api/web/gate/sync/batch tidak terdaftar.');

        $middleware = array_map(fn ($m) => is_string($m) ? $m : get_debug_type($m), $route['middleware']);

        $this->assertContains('web', $middleware, 'Route sinkron harus lewat middleware web (sesi).');
        $this->assertContains('license', $middleware, 'Route sinkron menulis data ⇒ butuh lisensi aktif.');
    }

    public function test_tipe_item_ticket_redeem_terdaftar_di_kontrak_sync(): void
    {
        $this->assertSame(
            'ticket_redeem',
            \App\Services\Sync\SyncBatchService::TYPE_TICKET_REDEEM,
        );
    }
}
