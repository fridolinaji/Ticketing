<?php

namespace Tests\Feature\Production;

use App\Support\Production\ProductionGuard;
use Tests\TestCase;

/**
 * ⭐ P0-2 — Penjaga konfigurasi produksi.
 *
 * Fungsinya murni ⇒ diuji tanpa perlu menjalankan app produksi.
 */
class ProductionGuardTest extends TestCase
{
    /** Konfigurasi yang aman. */
    private function safeConfig(array $override = []): array
    {
        return array_replace_recursive([
            'app' => [
                'debug' => false,
                'key'   => 'base64:abc123==',
                'url'   => 'https://ticketing.onsite.local',
            ],
            'session' => [
                'secure'    => true,
                'http_only' => true,
            ],
            'services' => [
                'internal' => ['token' => 'token-internal-xyz'],
            ],
            'logging' => [
                'default' => 'stack',
            ],
            // ⭐ P0-6 — device token WAJIB di produksi: tanpa ini API device
            //   hanya dijaga kode terminal yang bisa ditebak (mis. pos-taman-kyai-langgeng-1-0051).
            'gate' => [
                'require_device_token' => true,
            ],
        ], $override);
    }

    public function test_konfigurasi_aman_tidak_punya_violasi(): void
    {
        $guard = new ProductionGuard();

        $violations = $guard->check($this->safeConfig());

        $this->assertSame([], $violations);
        $this->assertSame([], $guard->fatals());
        $this->assertSame([], $guard->warnings());
    }

    public function test_debug_nyala_adalah_fatal(): void
    {
        $guard = new ProductionGuard();

        $guard->check($this->safeConfig(['app' => ['debug' => true]]));

        $codes = array_column($guard->fatals(), 'code');

        $this->assertContains('debug_on', $codes);
    }

    public function test_device_token_tidak_di_wajibkan_adalah_fatal(): void
    {
        $guard = new ProductionGuard();

        $guard->check($this->safeConfig(['gate' => ['require_device_token' => false]]));

        $this->assertContains('device_token_not_required', array_column($guard->fatals(), 'code'));
    }

    public function test_app_key_kosong_adalah_fatal(): void
    {
        $guard = new ProductionGuard();

        $guard->check($this->safeConfig(['app' => ['key' => '']]));

        $this->assertContains('missing_app_key', array_column($guard->fatals(), 'code'));
    }

    public function test_cookie_sesi_tanpa_secure_adalah_fatal(): void
    {
        $guard = new ProductionGuard();

        $guard->check($this->safeConfig(['session' => ['secure' => false]]));

        $this->assertContains('session_not_secure', array_column($guard->fatals(), 'code'));
    }

    public function test_cookie_sesi_tanpa_http_only_adalah_fatal(): void
    {
        $guard = new ProductionGuard();

        $guard->check($this->safeConfig(['session' => ['http_only' => false]]));

        $this->assertContains('session_not_http_only', array_column($guard->fatals(), 'code'));
    }

    public function test_token_service_internal_kosong_adalah_fatal(): void
    {
        $guard = new ProductionGuard();

        $guard->check($this->safeConfig(['services' => ['internal' => ['token' => '']]]));

        $this->assertContains('missing_internal_token', array_column($guard->fatals(), 'code'));
    }

    public function test_app_url_http_hanya_peringatan_bukan_fatal(): void
    {
        $guard = new ProductionGuard();

        $guard->check($this->safeConfig(['app' => ['url' => 'http://localhost:8137']]));

        $this->assertContains('app_url_not_https', array_column($guard->warnings(), 'code'));
        $this->assertNotContains('app_url_not_https', array_column($guard->fatals(), 'code'));
    }

    public function test_log_level_debug_hanya_peringatan(): void
    {
        $guard = new ProductionGuard();

        $guard->check($this->safeConfig(['logging' => ['default' => 'debug']]));

        $this->assertContains('log_level_debug', array_column($guard->warnings(), 'code'));
    }

    public function test_nilai_boolean_dari_string_dipakai(): void
    {
        $guard = new ProductionGuard();

        $guard->check($this->safeConfig(['app' => ['debug' => 'true']]));

        $this->assertContains('debug_on', array_column($guard->fatals(), 'code'));
    }

    public function test_guard_tidak_berjalan_di_lingkungan_non_produksi(): void
    {
        // ☐ Aplikasi lokal/preview tidak boleh gagal boot karena guard.
        $this->assertFalse($this->app->environment('production'));
        $this->assertSame('testing', $this->app->environment());
    }
}
