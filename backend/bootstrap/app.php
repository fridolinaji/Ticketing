<?php

use App\Http\Controllers\Api\Gate\GateController;
use App\Http\Middleware\AuthenticateDevice;
use App\Http\Middleware\EnsureLicenseIsActive;
use App\Http\Middleware\RequirePermission;
use Illuminate\Foundation\Application;
use Illuminate\Foundation\Configuration\Exceptions;
use Illuminate\Foundation\Configuration\Middleware;

return Application::configure(basePath: dirname(__DIR__))
    ->withRouting(
        web: __DIR__.'/../routes/web.php',
        api: __DIR__.'/../routes/api.php',
        commands: __DIR__.'/../routes/console.php',
        health: '/up',
        then: function () {
            // ⭐ Route device gate TANPA prefix /api (device panggil path relatif).
            Route::middleware('api')
                ->group(base_path('routes/gate.php'));
        },
    )
    ->withMiddleware(function (Middleware $middleware) {
        $middleware->alias([
            'license'    => EnsureLicenseIsActive::class,
            'permission' => RequirePermission::class,
            'device.auth'=> AuthenticateDevice::class,
        ]);


        // Halaman admin wajib login; tamu diarahkan ke route 'login'.
        $middleware->redirectGuestsTo(fn () => route('login'));
    })
    ->withExceptions(function (Exceptions $exceptions) {
        //
    })->create();
