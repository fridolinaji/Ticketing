<?php

namespace App\Providers;

use Illuminate\Cache\RateLimiting\Limit;
use Illuminate\Http\Request;
use App\Services\Gate\KeyMaterial;
use App\Support\Production\ProductionGuard;
use Illuminate\Support\Facades\Log;
use Illuminate\Support\Facades\RateLimiter;
use Illuminate\Support\ServiceProvider;

class AppServiceProvider extends ServiceProvider
{
    /**
     * Register any application services.
     */
    public function register(): void
    {
        // ⭐ Material kunci card engine dimuat dari file rahasia (di luar git).
        $this->app->singleton(KeyMaterial::class, fn () => KeyMaterial::fromConfig());
    }

    /**
     * Bootstrap any application services.
     */
    public function boot(): void
    {
        // ⭐ Rate limiter device gate: 120 request/menit per terminal.
        RateLimiter::for('device', function (Request $request) {
            $key = 'device:'.($request->input('terminal') ?: $request->ip());

            return Limit::perMinute(120)->by($key);
        });

        // ⭐ Provisioning gerbang (Opsi A) — pairing device.
        //   5 percobaan/menit per IP: kode pairing cuma 6 digit ⇒ tanpa
        //   limiter, kodenya bisa ditebak (1 juta kombinasi).
        //   ⭐ JANGAN reuse `throttle:device` (120/menit per terminal) —
        //   itu terlalu longgar untuk endpoint ini.
        RateLimiter::for('pairing', function (Request $request) {
            return Limit::perMinute(5)->by('pairing:'.$request->ip());
        });

        // ⭐ Claim device (P-A) — 5 percobaan/menit per (terminal_code + IP).
        //   Kunci per terminal ⇒ satu terminal tak bisa dikunci dari IP lain.
        RateLimiter::for('claim', function (Request $request) {
            $key = 'claim:'.strtoupper((string) $request->input('terminal_code')).'|'.$request->ip();

            return Limit::perMinute(5)->by($key);
        });

        // ⭐ P0-6 — AUDIT KEAMANAN: route login TIDAK punya rate limit
        //   ⇒ brute force password tak terbatas. Batasi 5 percobaan/menit
        //   per (IP + username) ✓.
        RateLimiter::for('login', function (Request $request) {
            $key = 'login:'.strtolower((string) $request->input('username')).'|'.$request->ip();

            return Limit::perMinute(5)->by($key);
        });

        // ⭐ F6.6 — saat TLS aktif, cookie sesi WAJIB `Secure`.
        //   Tanpa ini sesi bisa bocor lewat http:// (mis. bookmark lama).
        if (config('tls.enabled')) {
            config(['session.secure' => true, 'session.http_only' => true]);
        }

        // ⭐ P0-2 — penjaga konfigurasi produksi (setelah blok TLS di atas,
        //   supaya nilai `Secure` yang dipaksakan ikut terhitung ✓).
        $this->guardProductionConfig();
    }

    /**
     * ⭐ P0-2 — Gagal cepat kalau konfigurasi produksi tidak aman.
     *
     * Lebih baik app tidak boot daripada boot dengan `APP_DEBUG=true`
     * atau cookie sesi tanpa `Secure` ✓.
     */
    private function guardProductionConfig(): void
    {
        if (! $this->app->environment('production')) {
            return;
        }

        $guard = new ProductionGuard();

        $violations = $guard->check([
            'app' => [
                'debug' => config('app.debug'),
                'key'   => config('app.key'),
                'url'   => config('app.url'),
            ],
            'session' => [
                'secure'    => config('session.secure'),
                'http_only' => config('session.http_only'),
            ],
            'services' => [
                'internal' => ['token' => config('services.internal.token')],
            ],
            'logging' => [
                'default' => config('logging.default'),
            ],
            'gate' => [
                'require_device_token' => config('gate.require_device_token'),
            ],
        ]);

        foreach ($guard->warnings() as $warning) {
            Log::warning('[production-guard] '.$warning['code'].': '.$warning['message']);
        }

        $fatals = $guard->fatals();

        if ($fatals !== []) {
            $summary = implode(' | ', array_map(
                fn (array $v) => $v['code'].': '.$v['message'],
                $fatals,
            ));

            Log::critical('[production-guard] konfigurasi produksi tidak aman: '.$summary);

            throw new \RuntimeException('Konfigurasi produksi tidak aman: '.$summary);
        }
    }
}
