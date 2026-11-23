<?php

namespace Tests\Feature\Gate;

use Tests\TestCase;

/**
 * ⭐ P0-4 — Guardrail sinkron offline otomatis.
 *
 * Yang dikunci (semuanya dibaca dari source JS, bukan asumsi):
 *  1. `postJson` WAJIB punya **timeout** ⇒ request yang menggantung tidak
 *     boleh membekukan state `busy` di UI gate selamanya ✓
 *  2. Ada **penjadwal flush** dengan backoff ⇒ antrean tidak bergantung
 *     pada event `online` saja (WiFi nyala tapi server restart = event
 *     tidak pernah datang) ✓
 *  3. Flush dipicu dari: event `online`, `visibilitychange`, `focus`,
 *     interval berkala, dan setelah request sukses ✓
 */
class OfflineAutoSyncGuardrailTest extends TestCase
{
    private function js(string $relative): string
    {
        $path = dirname(__DIR__, 3).'/resources/'.$relative;

        $this->assertFileExists($path, "Berkas {$relative} tidak ada.");

        return (string) file_get_contents($path);
    }

    public function test_post_json_memiliki_timeout_dan_abort_controller(): void
    {
        $pwa = $this->js('js/pwa.js');

        $this->assertStringContainsString('REQUEST_TIMEOUT_MS', $pwa);
        $this->assertStringContainsString('AbortController', $pwa);
        $this->assertStringContainsString('controller.abort()', $pwa);
        $this->assertStringContainsString("error.name === 'AbortError'", $pwa);
    }

    public function test_penjadwal_flush_dengan_backoff_ada_dan_murni(): void
    {
        $scheduler = $this->js('js/flush-scheduler.js');

        $this->assertStringContainsString('export function nextFlushDelaySeconds', $scheduler);
        $this->assertStringContainsString('export function shouldAutoFlush', $scheduler);
        $this->assertStringContainsString('export function afterFailedFlush', $scheduler);
        $this->assertStringContainsString('FLUSH_MAX_DELAY_SECONDS', $scheduler);

        // ⭐ Murni ⇒ tidak boleh menyentuh DOM / timer / network.
        //   Komentar dibuang dulu supaya penjelasan tidak dianggap-violasi ✓
        $code = $this->stripComments($scheduler);

        foreach (['document.', 'window.', 'fetch(', 'setTimeout(', 'setInterval('] as $forbidden) {
            $this->assertStringNotContainsString(
                $forbidden,
                $code,
                "Modul penjadwal harus murni — tidak boleh memakai '{$forbidden}'.",
            );
        }
    }

    public function test_flush_dipicu_dari_beberapa_sumber(): void
    {
        $pwa = $this->js('js/pwa.js');

        // 1) event online
        $this->assertStringContainsString("addEventListener('online'", $pwa);

        // 2) kembali ke foreground
        $this->assertStringContainsString('visibilitychange', $pwa);

        // 3) window focus
        $this->assertStringContainsString("addEventListener('focus'", $pwa);

        // 4) interval berkala
        $this->assertStringContainsString('setInterval', $pwa);
        $this->assertStringContainsString('FLUSH_TICK_SECONDS', $pwa);

        // 5) setelah server terbukti hidup (request sukses)
        $this->assertStringContainsString('maybeAutoFlush', $pwa);
    }

    public function test_gagal_flush_menaikkan_backoff(): void
    {
        $pwa = $this->js('js/pwa.js');

        $this->assertStringContainsString('afterFailedFlush', $pwa);
        $this->assertStringContainsString('afterSuccessfulFlush', $pwa);
    }

    public function test_test_js_penjadwal_flush_ada(): void
    {
        $this->assertFileExists(dirname(__DIR__, 3).'/tests/js/flush-scheduler.test.mjs');
    }

    /** Buang komentar baris & blok ⇒ yang diperiksa hanya kode. */
    private function stripComments(string $source): string
    {
        $source = preg_replace('#/\*.*?\*/#s', '', $source) ?? $source;
        $source = preg_replace('#(^|\s)//.*$#m', '$1', $source) ?? $source;

        return $source;
    }
}
