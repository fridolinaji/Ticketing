<?php

namespace Tests\Feature\Security;

use App\Models\LicenseActivation;
use Illuminate\Support\Facades\Crypt;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ P0-6 — AUDIT KEAMANAN pra-go-live.
 *
 * Semua test di sini **mengunci temuan audit** supaya celah yang sudah
 * ditutup tidak bisa TERBUKA LAGI tanpa sengaja (regresi diam-diam).
 *
 * Temuan yang ditutup:
 *  1. 🔴 `routes/api/v1/sync/*` **tanpa middleware** ⇒ master data bocor
 *     + batch bisa disuntik item redeem palsu.
 *  2. 🔴 `(bool) env('APP_DEBUG', false)` ⇒ di produksi `APP_DEBUG=false`
 *     terbaca **TRUE** ⇒ app jalan dalam mode debug (stack trace bocor).
 *  3. 🟠 Device token tidak diwajibkan ⇒ cukup tahu kode terminal
 *     (mis. pos-taman-kyai-langgeng-1-0051, mudah ditebak) untuk memanggil API device.
 *  4. 🟠 Route login tanpa rate limit ⇒ brute force password.
 *  5. 🟠 Header keamanan kurang: tanpa `Permissions-Policy` kamera
 *     diblokir browser (PWA gate mati), tanpa CSP.
 *  6. 🟠 `device_secret` (bearer token perangkat) tersimpan **plaintext**.
 *  7. 🟡 Halaman welcome bawaan Laravel (& `dd()`) masih ada.
 *  8. 🟡 `X-Powered-By: PHP/x.y.z` membocorkan versi PHP.
 */
class P0SecurityAuditTest extends TestCase
{
    protected function setUp(): void
    {
        parent::setUp();

        // ⭐ Seed data referensi ⇒ kredensial device (pos-taman-kyai-langgeng-1-0051) benar-benar ada.
        //   Tanpa ini, test "tanpa token harus 401" akan hijau karena
        //   kredensialnya tidak ada — bukan karena tokennya ditolak ✓.
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
    }

    // ─────────────────────────── 1. Route sinkron wajib ber-token ───

    public function test_endpoint_sinkron_menolak_tanpa_device_token(): void
    {
        foreach (['master', 'batch', 'status'] as $endpoint) {
            $response = $this->postJson("/api/v1/sync/{$endpoint}", [
                'mid' => 'taman-kyai-langgeng',
                'tid' => 'pos-taman-kyai-langgeng-1-0051',
            ]);

            $this->assertSame(
                401,
                $response->status(),
                "Endpoint /api/v1/sync/{$endpoint} harus menolak tanpa device token.",
            );
        }
    }

    /**
     * ⭐ P0-6 — Device token (header `X-Device-Token`) harus bisa dipakai
     *   sebagai kredensial TANPA kode terminal di body.
     *
     * Kenapa: kontrak APK mengirim device token lewat header, dan sebagian
     * endpoint (mis. `sync/status`) tidak punya field terminal. Sebelumnya
     * kredensial HANYA dicari lewat debug token / sn / terminal ⇒ request
     * seperti ini 401 walaupun tokennya benar.
     */
    public function test_device_token_header_tanpa_terminal_diterima(): void
    {
        $response = $this->withHeader('X-Device-Token', (string) env('SEED_DEVICE_TOKEN'))
            ->postJson('/api/v1/sync/status', [
                'mid'       => 'taman-kyai-langgeng',
                'device_id' => 'pos-taman-kyai-langgeng-1-0051',
            ]);

        $this->assertSame(
            200,
            $response->status(),
            'Device token di header harus cukup untuk mengidentifikasi kredensial.',
        );
    }

    public function test_device_token_salah_ditolak(): void
    {
        $response = $this->withHeader('X-Device-Token', 'token-yang-salah')
            ->postJson('/api/v1/sync/status', [
                'mid'       => 'taman-kyai-langgeng',
                'device_id' => 'pos-taman-kyai-langgeng-1-0051',
            ]);

        $this->assertSame(401, $response->status(), 'Device token salah wajib ditolak.');
    }

    public function test_semua_route_sinkron_punya_middleware_device_auth(): void
    {
        $routes = app('router')->getRoutes();

        $syncRoutes = collect($routes)->filter(fn ($r) => str_starts_with($r->uri(), 'api/v1/sync'));

        $this->assertGreaterThanOrEqual(3, $syncRoutes->count(), 'Route sinkron hilang?!');

        foreach ($syncRoutes as $route) {
            $middleware = $route->gatherMiddleware();

            $this->assertContains('device.auth', $middleware, "Route {$route->uri()} wajib device.auth.");
            $this->assertContains('throttle:device', $middleware, "Route {$route->uri()} wajib throttle.");
        }
    }

    // ─────────────────────────── 2. Jebakan (bool) env() ───────────

    /**
     * ⭐ (bool) "false" === true di PHP. Kalau dipakai untuk env, maka
     *   APP_DEBUG=false di produksi justru **menyalakan** debug.
     */
    public function test_tidak_ada_jebakan_bool_env_di_seluruh_config(): void
    {
        $configDir = dirname(__DIR__, 3).'/config';

        foreach (glob($configDir.'/*.php') as $file) {
            $source = (string) file_get_contents($file);

            // Buang komentar baris agar dokumentasi tidak ikut dihitung.
            $code = preg_replace('#(^|\s)//.*$#m', '$1', $source) ?? $source;

            $this->assertDoesNotMatchRegularExpression(
                '/\(bool\)\s*env\(/',
                $code,
                basename($file).' masih memakai (bool) env() — nilai "false" akan terbaca TRUE.',
            );
        }
    }

    public function test_app_debug_false_dibaca_sebagai_false(): void
    {
        // Env key produksi tidak boleh menyalakan debug.
        putenv('APP_DEBUG=false');
        $_ENV['APP_DEBUG'] = 'false';
        $_SERVER['APP_DEBUG'] = 'false';

        $value = filter_var(env('APP_DEBUG', false), FILTER_VALIDATE_BOOL, FILTER_NULL_ON_FAILURE);

        $this->assertFalse($value, 'APP_DEBUG=false harus terbaca sebagai false.');

        putenv('APP_DEBUG');
        unset($_ENV['APP_DEBUG'], $_SERVER['APP_DEBUG']);
    }

    public function test_gate_require_device_token_false_dibaca_false(): void
    {
        // ⭐ Laravel membaca env dari $_SERVER (ServerConstAdapter), bukan $_ENV.
        $_SERVER['GATE_REQUIRE_DEVICE_TOKEN'] = 'false';

        $value = filter_var(env('GATE_REQUIRE_DEVICE_TOKEN', true), FILTER_VALIDATE_BOOL, FILTER_NULL_ON_FAILURE);

        $this->assertFalse($value, 'GATE_REQUIRE_DEVICE_TOKEN=false harus terbaca sebagai false.');

        unset($_SERVER['GATE_REQUIRE_DEVICE_TOKEN']);
    }

    // ─────────────────────────── 3. Device token diwajibkan ─────────

    public function test_production_guard_menolak_bila_device_token_tidak_wajib(): void
    {
        $guard = new \App\Support\Production\ProductionGuard();

        $guard->check([
            'app'      => ['debug' => false, 'key' => 'base64:abc123==', 'url' => 'https://onsite.local'],
            'session'  => ['secure' => true, 'http_only' => true],
            'services' => ['internal' => ['token' => 'token-internal']],
            'logging'  => ['default' => 'stack'],
            'gate'     => ['require_device_token' => false],
        ]);

        $this->assertContains('device_token_not_required', array_column($guard->fatals(), 'code'));
    }

    // ─────────────────────────── 4. Rate limit login ────────────────

    public function test_login_dibatasi_rate_limit(): void
    {
        $route = collect(app('router')->getRoutes())->first(fn ($r) => $r->uri() === 'login' && in_array('POST', $r->methods()));

        $this->assertNotNull($route, 'Route POST /login tidak ditemukan.');
        $this->assertContains('throttle:login', $route->gatherMiddleware(), 'Login wajib throttled.');
    }

    public function test_rate_limiter_login_terdaftar(): void
    {
        $limiter = app(\Illuminate\Cache\RateLimiter::class);

        $this->assertNotNull(
            $limiter->limiter('login'),
            'Rate limiter "login" tidak terdaftar.',
        );
    }

    // ─────────────────────────── 5. Header keamanan ─────────────────

    public function test_header_keamanan_lengkap(): void
    {
        $headers = config('tls.headers');

        foreach (['X-Content-Type-Options', 'X-Frame-Options', 'Referrer-Policy', 'Permissions-Policy', 'Content-Security-Policy'] as $key) {
            $this->assertArrayHasKey($key, $headers, "Header {$key} wajib ada.");
        }

        $this->assertStringContainsString('camera=(self)', $headers['Permissions-Policy'], 'Kamera harus diizinkan untuk PWA gate.');
        $this->assertStringContainsString("default-src 'self'", $headers['Content-Security-Policy']);
    }

    /**
     * ⭐ REGRESSION GUARD — CSP wajib tetap kompatibel dengan Alpine v3.
     *
     * Dua symtom yang membuat panel admin mati total (server klien, 30 Des 2026):
     *  1. `script-src` tanpa `'unsafe-eval'` → Alpine v3 (evaluasi ekspresi
     *     memakai `new Function()`) melempar EvalError → tidak ada satupun
     *     interaktivitas yang jalan.
     *  2. `script-src` tanpa nonce → CSP memblokir SELURUH <script> inline
     *     → helper Alpine (licensePanel, formatDate) tidak terdefinisi →
     *     `x-data` gagal → panel Lisensi tidak bisa dipakai.
     *
     * JANGAN dihapus/diubah tanpa menguji ulang panel Lisensi di browser.
     */
    public function test_csp_kompatibel_alpine_v3(): void
    {
        $csp = config('tls.headers')['Content-Security-Policy'] ?? '';

        $this->assertStringContainsString(
            "'unsafe-eval'",
            $csp,
            "CSP butuh 'unsafe-eval' — Alpine v3 mengevaluasi ekspresi via new Function().",
        );

        $this->assertStringContainsString(
            "'nonce-{nonce}'",
            $csp,
            "CSP butuh placeholder nonce — tanpa itu <script> inline diblokir dan helper Alpine hilang.",
        );

        // script-src sendiri tidak boleh longgar ke 'unsafe-inline'.
        preg_match('/script-src([^;]*)/', $csp, $m);
        $this->assertStringNotContainsString(
            "'unsafe-inline'",
            $m[1] ?? '',
            "script-src tidak boleh 'unsafe-inline' — pakai nonce.",
        );

        // ⭐ Setiap <script> inline di seluruh blade WAJIB membawa nonce,
        //    kalau tidak browser memblokirnya (helper Alpine hilang).
        $bad = [];
        $views = base_path('resources/views');
        $it = new \RecursiveIteratorIterator(new \RecursiveDirectoryIterator($views));
        foreach ($it as $file) {
            if (! $file->isFile() || ! str_ends_with($file->getFilename(), '.blade.php')) {
                continue;
            }
            $content = (string) file_get_contents($file->getPathname());
            preg_match_all('/<script\b([^>]*)>/i', $content, $tags);
            foreach ($tags[1] as $attrs) {
                if (preg_match('/\bsrc=/i', $attrs)) {
                    continue; // eksternal → diizinkan 'self'
                }
                if (preg_match('/\btype=/i', $attrs)) {
                    continue; // mis. application/json → bukan skrip
                }
                if (! preg_match('/\bnonce=/i', $attrs)) {
                    $bad[] = $file->getFilename();
                }
            }
        }
        $this->assertSame(
            [],
            $bad,
            'Semua <script> inline wajib punya nonce (CSP memblokirnya kalau tidak). File: '.implode(', ', array_unique($bad)),
        );
    }

    // ─────────────────────────── 6. device_secret terenkripsi ───────

    public function test_device_secret_disimpan_terenkripsi_di_database(): void
    {
        $licenseId = $this->insertLicense('P0-AUDIT-');

        $activation = LicenseActivation::create([
            'license_id'    => $licenseId,
            'device_id'     => 'P0-AUDIT-DEVICE',
            'device_secret' => 'rahasia-panjang-untuk-ditesting-123456',
            'activated_at'  => now(),
        ]);

        $raw = DB::table('license_activations')->where('id', $activation->id)->value('device_secret');

        $this->assertNotSame('rahasia-panjang-untuk-ditesting-123456', $raw, 'device_secret TIDAK boleh plaintext di DB.');
        $this->assertStringStartsWith(LicenseActivation::SECRET_PREFIX, (string) $raw, 'device_secret harus berprefix enkripsi.');

        // Nilai yang dikembalikan ke client tetap plaintext (dipakai bearer).
        $this->assertSame('rahasia-panjang-untuk-ditesting-123456', $activation->fresh()->device_secret);

        // Prefix tidak boleh bocor ke client.
        $this->assertStringNotContainsString(LicenseActivation::SECRET_PREFIX, $activation->fresh()->device_secret);


    }

    public function test_device_secret_lama_plaintext_masih_terbaca(): void
    {
        $licenseId = $this->insertLicense('P0-LEGACY-');

        $id = (int) DB::table('license_activations')->insertGetId([
            'license_id'    => $licenseId,
            'device_id'     => 'P0-LEGACY-DEVICE',
            'device_secret' => 'secret-lama-plaintext-abcdefghij',
            'activated_at'  => now(),
        ]);

        $model = LicenseActivation::find($id);

        $this->assertNotNull($model, 'Baris lama harus ditemukan.');
        $this->assertSame('secret-lama-plaintext-abcdefghij', $model->device_secret, 'Baris lama harus tetap terbaca.');


    }

    public function test_rahasia_tidak_boleh_ada_di_repositori(): void
    {
        $root = dirname(__DIR__, 3);

        // ⭐ Yang dilarang bukan file-nya (wajib ada di mesin), tapi file itu
        //   tidak boleh TER-TRACK git ⇒ tidak boleh bocor ke repo ✓.
        foreach (['.env', '.env.testing'] as $file) {
            $ignore = (string) file_get_contents($root.'/.gitignore');

            $this->assertMatchesRegularExpression(
                '#^'.preg_quote($file, '#').'$#m',
                $ignore,
                "{$file} wajib ada di .gitignore.",
            );
        }
    }

    /** Merchant + lisensi uji (mengikuti skema `merchants` & `licenses`). */
    private function insertLicense(string $prefix): int
    {
        $merchantId = (int) DB::table('merchants')->insertGetId([
            'code'       => strtoupper($prefix).'M'.substr(uniqid(), -6),
            'name'       => 'Merchant Uji P0-6',
            'active'     => true,
            'created_at' => now(),
            'updated_at' => now(),
        ]);

        $licenseId = (int) DB::table('licenses')->insertGetId([
            'merchant_id'      => $merchantId,
            'period'           => '2026-11',
            'starts_at'        => now()->subDay(),
            'not_after'        => now()->addMonth(),
            'status'           => 'active',
            'token'            => $prefix.uniqid(),
            'token_expires_at' => now()->addMonth(),
            'issued_at'        => now(),
        ]);

        $this->merchantIds[] = $merchantId;
        $this->licenseIds[]   = $licenseId;

        return $licenseId;
    }

    /** @var array<int> */
    private array $merchantIds = [];

    /** @var array<int> */
    private array $licenseIds = [];

    protected function tearDown(): void
    {
        foreach ($this->licenseIds as $id) {
            DB::table('license_activations')->where('license_id', $id)->delete();
            DB::table('licenses')->where('id', $id)->delete();
        }

        foreach ($this->merchantIds as $id) {
            DB::table('merchants')->where('id', $id)->delete();
        }

        parent::tearDown();
    }

    // ─────────────────────────── 7. Sisa jejak debug ────────────────

    public function test_halaman_welcome_bawaan_laravel_dihapus(): void
    {
        $this->assertFileDoesNotExist(
            dirname(__DIR__, 3).'/resources/views/welcome.blade.php',
            'Halaman welcome bawaan Laravel harus dihapus (membocorkan versi framework).',
        );
    }

    public function test_tidak_ada_helper_debug_di_kode_aplikasi(): void
    {
        $appDir = dirname(__DIR__, 3).'/app';

        $files = new \RecursiveIteratorIterator(new \RecursiveDirectoryIterator($appDir));

        foreach ($files as $file) {
            if (! $file->isFile() || $file->getExtension() !== 'php') {
                continue;
            }

            $source = (string) file_get_contents($file->getPathname());
            $code = preg_replace('#/\*.*?\*/#s', '', $source) ?? $source;
            $code = preg_replace('#(^|\s)//.*$#m', '$1', $code) ?? $code;

            $this->assertDoesNotMatchRegularExpression(
                '/(?<![\w>])dd\(|\bdump\(|\bvar_dump\(|\bprint_r\(/',
                $code,
                'Helper debug ditemukan di '.$file->getPathname(),
            );
        }
    }

    public function test_tidak_ada_query_sql_dengan_konkatenasi_nilai(): void
    {
        $appDir = dirname(__DIR__, 3).'/app';

        $files = new \RecursiveIteratorIterator(new \RecursiveDirectoryIterator($appDir));

        foreach ($files as $file) {
            if (! $file->isFile() || $file->getExtension() !== 'php') {
                continue;
            }

            $source = (string) file_get_contents($file->getPathname());

            $rawInterpolated = (bool) preg_match(
                '/(whereRaw|selectRaw|orderByRaw|havingRaw)\s*\(\s*["\'][^"\']*(\{\$|\.\s*\$)/',
                $source,
            );

            if (! $rawInterpolated) {
                continue;
            }

            // ⭐ Pola seperti ini HANYA boleh kalau nama kolomnya divalidasi
            //   terhadap allowlist lebih dulu (ReportService ✓).
            $this->assertMatchesRegularExpression(
                '/(assertColumn|assertDateColumn|isWhitelisted|ALLOWED_COLUMNS)/',
                $source,
                'SQL mentah dengan interpolasi tanpa allowlist di '.$file->getPathname(),
            );
        }
    }
}
