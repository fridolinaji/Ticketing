<?php

namespace App\Providers;

use Illuminate\Cache\RateLimiting\Limit;
use Illuminate\Http\Request;
use App\Services\Gate\KeyMaterial;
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

        // ⭐ F6.6 — saat TLS aktif, cookie sesi WAJIB `Secure`.
        //   Tanpa ini sesi bisa bocor lewat http:// (mis. bookmark lama).
        if (config('tls.enabled')) {
            config(['session.secure' => true, 'session.http_only' => true]);
        }
    }
}
