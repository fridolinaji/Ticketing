<?php

namespace Tests\Feature\Security;

use App\Providers\AppServiceProvider;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ F6.6 — Paksa HTTPS + header keamanan.
 *
 * Kenapa ini kritikal untuk produk:
 *   - scan QR butuh `getUserMedia` → hanya jalan di **secure context**
 *     (https://) → tanpa TLS, PWA + kamera MATI di tablet gate;
 *   - token device & cookie sesi tidak boleh lewat plaintext di LAN onsite.
 */
class TlsEnforcementTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();

        config([
            'tls.enabled'      => true,
            'tls.force_https'  => true,
            'tls.hsts_max_age' => 31536000,
            'tls.exempt_paths' => ['up', 'api/health'],
            'tls.exempt_hosts' => ['localhost', '127.0.0.1'],
            // host yang dipakai test = domain onsite (bukan localhost).
        ]);
    }

    public function test_http_diredirect_ke_https(): void
    {
        $response = $this->get('http://gate.onsite.local/login');

        $response->assertStatus(301);
        $this->assertStringStartsWith('https://', $response->headers->get('Location'));
    }

    public function test_https_dapat_header_hsts(): void
    {
        $response = $this->get('https://gate.onsite.local/login');

        $response->assertStatus(200);
        $response->assertHeader('Strict-Transport-Security', 'max-age=31536000');
    }

    public function test_https_dapat_header_keamanan(): void
    {
        $response = $this->get('https://gate.onsite.local/login');

        $response->assertHeader('X-Content-Type-Options', 'nosniff');
        $response->assertHeader('X-Frame-Options', 'SAMEORIGIN');
    }

    /**
     * ⭐ REGRESSION GUARD — CSP harus memuat nonce ASLI (bukan placeholder).
     *
     * Server klien, 30 Des 2026: `script-src 'self'` tanpa nonce memblokir
     * seluruh <script> inline → helper Alpine (licensePanel) hilang →
     * panel Lisensi mati. Lihat Temuan-Redeem-Lisensi-Gagal-2026-12-30.md.
     */
    public function test_csp_memakai_nonce_asli_bukan_placeholder(): void
    {
        $response = $this->get('https://gate.onsite.local/login');

        $csp = (string) $response->headers->get('Content-Security-Policy');

        $this->assertNotSame('', $csp, 'Header CSP harus ada.');
        $this->assertStringNotContainsString(
            '{nonce}',
            $csp,
            'Placeholder {nonce} harus diganti nonce asli oleh middleware ForceHttps.',
        );
        $this->assertMatchesRegularExpression(
            "/'nonce-[A-Za-z0-9+\/=]{8,}'/",
            $csp,
            'Header CSP harus memuat nonce base64 yang valid.',
        );
        $this->assertStringContainsString(
            "'unsafe-eval'",
            $csp,
            'Alpine v3 butuh unsafe-eval di script-src.',
        );
    }

    public function test_tls_nonaktif_tidak_mengubah_perilaku(): void
    {
        config(['tls.enabled' => false]);

        $response = $this->get('http://gate.onsite.local/login');

        $response->assertStatus(200);
        $this->assertNull($response->headers->get('Location'));
    }

    public function test_health_check_tidak_diredirect(): void
    {
        $response = $this->get('http://localhost/up');

        $response->assertStatus(200);
        $this->assertNull($response->headers->get('Location'));
    }

    public function test_host_dev_lokal_tidak_diredirect(): void
    {
        // Host yang dikecualikan (localhost/127.0.0.1) → tetap http.
        $response = $this->get('http://127.0.0.1/login');

        $this->assertNull($response->headers->get('Location'));
    }

    public function test_https_menghormati_port_eksplisit(): void
    {
        $response = $this->get('http://gate.onsite.local:8080/login');

        $response->assertStatus(301);
        $this->assertStringStartsWith('https://gate.onsite.local:8080/', (string) $response->headers->get('Location'));
    }

    /**
     * ⭐ Skenario produksi: TLS di-terminate nginx di depan app.
     *
     * App WAJIB percaya `X-Forwarded-Proto` dari proxy LOKAL — tanpa itu
     * request https dianggap http → redirect ke https → **loop** (app tak bisa diakses).
     */
    public function test_x_forwarded_proto_dari_proxy_lokal_diterima(): void
    {
        $response = $this->get('http://gate.onsite.local/login', [
            'X-Forwarded-Proto' => 'https',
        ]);

        $response->assertStatus(200);
        $response->assertHeader('Strict-Transport-Security', 'max-age=31536000');
    }

    /**
     * ⭐ Keamanan: header proxy dari IP yang TIDAK dipercaya harus diabaikan.
     *
     * Kalau percaya semua proxy (`at: '*'`), siapa pun di LAN bisa memalsukan
     * `X-Forwarded-Proto` → memalsukan status TLS.
     */
    public function test_x_forwarded_proto_dari_proxy_asing_diabaikan(): void
    {
        $response = $this->withServerVariables(['REMOTE_ADDR' => '10.0.0.77'])
            ->get('http://gate.onsite.local/login', [
                'X-Forwarded-Proto' => 'https',
            ]);

        $response->assertStatus(301, 'Header proxy dari IP tak dipercaya tidak boleh dipakai.');
        $this->assertStringStartsWith('https://', (string) $response->headers->get('Location'));
    }

    public function test_cookie_sesi_secure_saat_tls_aktif(): void
    {
        // Provider dijalankan ulang supaya config terisi setelah override test.
        (new AppServiceProvider(app()))->boot();

        $this->assertTrue(config('session.secure'), '⭐ Cookie sesi wajib `secure` saat TLS aktif.');
        $this->assertTrue(config('session.http_only'));
    }
}
