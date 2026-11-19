<?php

use App\Http\Controllers\Admin\DashboardController;
use App\Http\Controllers\Admin\LicenseController;
use App\Http\Controllers\Admin\ReportPageController;
use App\Http\Controllers\Admin\SettingsController;
use App\Http\Controllers\Api\Master\ProductImportController;
use App\Http\Controllers\Auth\AuthController;
use Illuminate\Support\Facades\Route;

Route::redirect('/', '/dashboard');

Route::middleware('guest')->group(function () {
    Route::get('/login', [AuthController::class, 'showLogin'])->name('login');
    Route::post('/login', [AuthController::class, 'login'])->name('login.attempt');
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
