<?php

use App\Http\Controllers\Admin\DashboardController;
use App\Http\Controllers\Admin\LicenseController;
use App\Http\Controllers\Admin\ReportPageController;
use App\Http\Controllers\Admin\SettingsController;
use App\Http\Controllers\Api\Gate\GateWebController;
use App\Http\Controllers\Api\Loket\LoketWebController;
use App\Http\Controllers\Api\Master\ProductImportController;
use App\Http\Controllers\Auth\AuthController;
use App\Http\Controllers\Page\GatePageController;
use App\Http\Controllers\Page\LoketPageController;
use Illuminate\Support\Facades\Route;

Route::redirect('/', '/dashboard');

Route::middleware('guest')->group(function () {
    Route::get('/login', [AuthController::class, 'showLogin'])->name('login');
    // ⭐ P0-6 — rate limit login (anti brute force) ✓
    Route::post('/login', [AuthController::class, 'login'])
        ->middleware('throttle:login')
        ->name('login.attempt');
});

Route::middleware('auth')->group(function () {
    Route::post('/logout', [AuthController::class, 'logout'])->name('logout');

    Route::get('/dashboard', DashboardController::class)
        ->middleware('license')
        ->name('dashboard');

    Route::middleware(['license', 'permission:settings.manage'])->group(function () {
        Route::get('/admin/settings', [SettingsController::class, 'index'])->name('admin.settings');
        Route::post('/admin/settings', [SettingsController::class, 'update'])->name('admin.settings.update');
    });

    // ⭐ F5.8 — Panel lisensi (permission `license.view`; hanya Super Admin).
    // ⭐ F6.12 — WEB APP (PWA): halaman gate & loket.
    //    UI pindah dari APK ke web; hardware ditangani bridge native (F6.9).
    //    ⭐ Halaman TIDAK memakai middleware `license` (biar operator tetap
    //    bisa membuka halaman & melihat status lisensi) — pemblokiranlisensi
    //    ditegakkan di endpoint yang MENULIS (redeem).
    Route::middleware('permission:transaction.redeem')->group(function () {
        Route::get('/gate', [GatePageController::class, 'index'])->name('gate.index');

        // ⭐ F8.4 — Gate mode KARTU (tab terpisah dari mode tiket).
        Route::get('/gate/kartu', [GatePageController::class, 'card'])->name('gate.card');
    });

    Route::middleware('permission:transaction.topup')->group(function () {
        Route::get('/loket', [LoketPageController::class, 'index'])->name('loket.index');

        // ⭐ F8.4 — layar kartu di loket.
        Route::get('/loket/kartu/registrasi', [LoketPageController::class, 'cardRegister'])
            ->name('loket.card.register');
        Route::get('/loket/kartu/topup', [LoketPageController::class, 'cardTopup'])
            ->name('loket.card.topup');
    });

    // ⭐ API web app (sesi staf, bukan token device).
    // ⭐ F6.14 — API web app LOKET (kasir): katalog + shift + penjualan.
    Route::prefix('api/web/loket')->group(function () {
        Route::middleware('permission:transaction.topup')->group(function () {
            // Read-only → tetap jalan walau lisensi kedaluwarsa.
            Route::get('/catalog', [LoketWebController::class, 'catalog']);

            // ⭐ F8.4 — MODE KARTU (read-only).
            Route::get('/card/search', [LoketWebController::class, 'searchCard']);
            Route::get('/card/list',   [LoketWebController::class, 'listCards']);

            // Menulis → butuh lisensi aktif.
            Route::middleware('license')->group(function () {
                Route::post('/session/open', [LoketWebController::class, 'openSession']);
                Route::post('/session/close', [LoketWebController::class, 'closeSession']);
                Route::post('/sale', [LoketWebController::class, 'sale']);

                // ⭐ F8.4 — registrasi kartu + top-up 2 fase.
                //   Top-up tetap 2 FASE (keputusan klien): inquiry tidak
                //   mengkreditkan saldo, baru confirm yang mengreditkan.
                Route::post('/card/register',        [LoketWebController::class, 'registerCard']);
                Route::post('/card/topup/inquiry',   [LoketWebController::class, 'cardTopupInquiry']);
                Route::post('/card/topup/confirm',   [LoketWebController::class, 'cardTopupConfirm']);
            });
        });
    });

    Route::prefix('api/web/gate')->group(function () {
        Route::middleware('permission:transaction.redeem')->group(function () {
            // Read-only → tetap jalan walau lisensi kedaluwarsa.
            Route::post('/ticket/inquiry', [GateWebController::class, 'inquiry']);

            // ⭐ F8.4 — MODE KARTU (read-only: inquiry tidak mengubah saldo).
            Route::post('/card/inquiry', [GateWebController::class, 'cardInquiry']);

            // Menulis → butuh lisensi aktif.
            Route::middleware('license')->group(function () {
                Route::post('/ticket/redeem', [GateWebController::class, 'redeem']);
                Route::post('/ticket/exit', [GateWebController::class, 'exitTicket']);

                // ⭐ F6.13 — Antrean validasi offline (kontrak F3, tabel
                //   `device_sync_batches`). Menulis ⇒ butuh lisensi aktif.
                Route::post('/sync/batch', [GateWebController::class, 'syncBatch']);

                // ⭐ F8.4 — potong saldo & rollback.
                //   `may_open_barrier` hanya true kalau deduct sukses ⇒
                //   web app membuka palang SETELAH potong (aturan §1).
                Route::post('/card/deduct',   [GateWebController::class, 'cardDeduct']);
                Route::post('/card/rollback', [GateWebController::class, 'cardRollback']);
            });
        });
    });

    Route::get('/admin/license', [LicenseController::class, 'index'])
        ->middleware(['license', 'permission:license.view'])
        ->name('admin.license.index');

    // ⭐ F4.7 — Halaman laporan generik (22 halaman dari 1 template).
    // Permission per laporan diperiksa SERVER-SIDE di ReportPageController.
    Route::get('/admin/reports/{slug}', [ReportPageController::class, 'show'])
        ->middleware('license')
        ->where('slug', '[a-z0-9\-]+')
        ->name('admin.reports.show');

    // ⭐ F4.1 — import katalog produk (master wahana/produk)
    Route::middleware(['license', 'permission:master.product'])->group(function () {
        Route::get('/admin/products/import', [ProductImportController::class, 'index'])
            ->name('admin.products.import.page');
        Route::post('/admin/products/import', [ProductImportController::class, 'store'])
            ->name('admin.products.import');
        Route::get('/admin/products/import-template', [ProductImportController::class, 'template'])
            ->name('admin.products.import-template');
    });
});
