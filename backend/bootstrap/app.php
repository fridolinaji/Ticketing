<?php

use App\Exceptions\PrepaidBusinessException;
use App\Http\Controllers\Api\Gate\GateController;
use App\Http\Middleware\AuthenticateDevice;
use App\Http\Middleware\AuthenticateInternalService;
use App\Http\Middleware\AuthenticateVendorDevice;
use App\Http\Middleware\EnsureLicenseIsActive;
use App\Http\Middleware\ForceHttps;
use App\Http\Middleware\RequirePermission;
use App\Http\Middleware\TrustSiteCertificate;
use App\Support\Prepaid\PrepaidResponse;
use Illuminate\Foundation\Application;
use Illuminate\Http\Request;
use Illuminate\Foundation\Configuration\Exceptions;
use Illuminate\Foundation\Configuration\Middleware;
use Illuminate\Support\Facades\Route;

return Application::configure(basePath: dirname(__DIR__))
    ->withRouting(
        web: __DIR__.'/../routes/web.php',
        api: __DIR__.'/../routes/api.php',
        commands: __DIR__.'/../routes/console.php',
        health: '/up',
        then: function () {
            // ⭐ Route device gate TANPA prefix /api (device panggil path relatif).
            Route::middleware('api')
                ->middleware('tls.cert')
                ->group(base_path('routes/gate.php'));

            // ⭐ Route prepaid/loket
            Route::middleware('api')
                ->middleware('tls.cert')
                ->group(base_path('routes/prepaid.php'));

            // ⭐ Route sinkronisasi device (F3)
            Route::middleware('api')
                ->middleware('tls.cert')
                ->group(base_path('routes/sync.php'));

            // ⭐ Route INTERNAL (crypto-service -> server ticketing), F3b
            Route::middleware('api')
                ->group(base_path('routes/internal.php'));

            // ⭐ F4.2 — Route laporan & dashboard.
            //    Pakai middleware group `web` (SESSION) BUKAN `api` (stateless):
            //    endpoint ini dipanggil panel admin via cookie sesi.
            Route::middleware('web')
                ->prefix('api/reports')
                ->group(base_path('routes/reports.php'));

            // ⭐ F5 — Route lisensi (panel admin, SESI).
            //    Sama seperti laporan: dipanggil panel admin via cookie sesi
            //    + token CSRF, jadi butuh middleware group `web`.
            Route::middleware('web')
                ->prefix('api/license')
                ->group(base_path('routes/license.php'));

            // ⭐ F5 — Route lisensi untuk PERANGKAT (bridge native).
            //    Group `api` (stateless): bridge tidak punya cookie sesi/CSRF,
            //    otentikasi lewat `device_secret` (bearer token per perangkat).
            Route::middleware('api')
                ->prefix('api/license')
                ->group(base_path('routes/license_device.php'));
        },
    )
    ->withMiddleware(function (Middleware $middleware) {
        $middleware->alias([
            'license'    => EnsureLicenseIsActive::class,
            'permission' => RequirePermission::class,
            'device.auth'=> AuthenticateDevice::class,
            // ⭐ Device VENDOR (APK loket existing `com.mdd.dolan_tablet`) —
            //   tidak kirim device token, jadi tidak bisa pakai `device.auth`.
            //   Proteksi: `tid` WAJIB terminal aktif + merchant dari mapping
            //   server (anti cross-tenant). Lihat `AuthenticateVendorDevice`.
            'vendor.device' => AuthenticateVendorDevice::class,
            'internal.auth' => AuthenticateInternalService::class,
            'tls.cert'   => TrustSiteCertificate::class,
        ]);

        // ⭐ F6.6 — paksa HTTPS + header keamanan untuk SELURUH request.
        //    Nonaktif saat `TLS_ENABLED=false` (dev lokal http://localhost).
        $middleware->append(ForceHttps::class);

        // ⭐ F6.6 — TLS di-terminate nginx di depan app ⇒ app WAJIB percaya
        //   `X-Forwarded-Proto` dari proxy LOKAL. Tanpa ini: request https
        //   dianggap http → redirect ke https → loop (app tidak bisa diakses).
        //   ⭐ Hanya proxy lokal (127.0.0.1) — JANGAN '*' (server bisa
        //   diakses langsung di LAN → header bisa dipalsukan).
        $middleware->trustProxies(
            at: ['127.0.0.1', '::1'],
            headers: Request::HEADER_X_FORWARDED_FOR
                | Request::HEADER_X_FORWARDED_HOST
                | Request::HEADER_X_FORWARDED_PORT
                | Request::HEADER_X_FORWARDED_PROTO,
        );

        // Halaman admin wajib login; tamu diarahkan ke route 'login'.
        $middleware->redirectGuestsTo(fn () => route('login'));
    })
    ->withExceptions(function (Exceptions $exceptions) {
        // ⭐ Error BISNIS prepaid/loket -> HTTP 200 + response.code (TicketingCode).
        //    Client loket hanya mem-parse body saat HTTP 200, jadi error kartu
        //    (tidak ditemukan / expired / dana kurang) TIDAK boleh jadi 4xx/5xx.
        $exceptions->render(function (PrepaidBusinessException $e, Request $request) {
            return PrepaidResponse::business(
                $e->ticketingCode,
                $e->getMessage(),
                null,
            );
        });
    })->create();
