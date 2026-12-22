<?php

use App\Http\Controllers\Admin\AdminCardLedgerController;
use App\Http\Controllers\Admin\AdminDeviceController;
use App\Http\Controllers\Admin\AdminSetupWizardController;
use App\Http\Controllers\Admin\AdminTerminalController;
use App\Http\Controllers\Admin\AdminWahanaController;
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

    // ⭐ F8.5 — GET (lihat) butuh `settings.view`, POST (ubah) butuh
    //   `settings.manage`. Sebelumnya route GET juga minta `settings.manage`,
    //   padahal menu sidebar pakai `settings.view` ⇒ user yang boleh melihat
    //   menu tapi tetap kena 403 saat mengekliknya.
    Route::middleware(['license', 'permission:settings.view'])->group(function () {
        Route::get('/admin/settings', [SettingsController::class, 'index'])->name('admin.settings');
    });
    Route::middleware(['license', 'permission:settings.manage'])->group(function () {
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
            // ⭐ O1 — daftar wahana untuk pemilih gate di layar top-up.
            Route::get('/card/wahana',  [LoketWebController::class, 'cardWahana']);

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

    // ═══════════════════════════════════════════════════════════════════
    // ⭐ F8.5 — Master data admin panel.
    //
    // Menu sidebar sebelumnya `href="#"` → klik tidak navigate apa pun.
    // Halaman-halaman ini menutup 7 menu itu: Wahana · Terminal · Gate ·
    // Top-up · Refund · Device · (Pengaturan — route-nya sudah ada di atas).
    //
    // ⭐ **Terminal & Gate = SATU halaman.** Gate = terminal bertipe `Gate`.
    //   Route `/admin/gate` memakai controller yang sama dengan filter preset
    //   `type=gate`, supaya tidak ada CRUD dobel yang harus disinkronkan.
    //   Permission tetap terpisah (`master.terminal` vs `master.gate`).
    // ═══════════════════════════════════════════════════════════════════

    // ── Terminal ──────────────────────────────────────────────────────
    Route::middleware(['license', 'permission:master.terminal'])->group(function () {
        Route::get('/admin/terminal', [AdminTerminalController::class, 'index'])
            ->name('admin.terminal.index');
        Route::post('/admin/terminal', [AdminTerminalController::class, 'store'])
            ->name('admin.terminal.store');
        Route::put('/admin/terminal/{terminal}/update', [AdminTerminalController::class, 'update'])
            ->name('admin.terminal.update');
    });

    // ⭐ FASE 5 — writer mapping `gate_sectors` (terminal → wahana).
    //
    // ⭐ Permission: **salah satu** dari `master.terminal` / `master.gate`.
    //   Form mapping tampil di halaman Terminal **dan** Gate (view sama),
    //   jadi user yang cuma punya `master.gate` tak boleh terkunci 403 saat
    //   menyimpan dari halaman Gate.
    Route::middleware(['license', 'permission:master.terminal,master.gate'])->group(function () {
        Route::post('/admin/terminal/{terminal}/gate-sectors', [AdminTerminalController::class, 'storeGateSector'])
            ->name('admin.terminal.gate-sector.store');
        Route::delete('/admin/terminal/{terminal}/gate-sectors/{mapping}', [AdminTerminalController::class, 'destroyGateSector'])
            ->name('admin.terminal.gate-sector.destroy');

        // ⭐ FASE 4 (Opsi A) — terbitkan KODE PAIRING device (6 digit).
        //   Kode berlaku 15 menit & SEKALI PAKAI. Tampil sekali di halaman
        //   (flash) lalu hilang — di DB hanya hash-nya.
        Route::post('/admin/terminal/{terminal}/pairing-code', [AdminTerminalController::class, 'pairingCode'])
            ->name('admin.terminal.pairing-code');
    });

    // ── Gate (filter preset Terminal bertipe Gate) ────────────────────
    Route::middleware(['license', 'permission:master.gate'])->group(function () {
        Route::get('/admin/gate', [AdminTerminalController::class, 'gateIndex'])
            ->name('admin.gate.index');
    });

    // ── Wahana (produk + sektor gate + harga) ─────────────────────────
    Route::middleware(['license', 'permission:master.sector'])->group(function () {
        Route::get('/admin/wahana', [AdminWahanaController::class, 'index'])
            ->name('admin.wahana.index');
        Route::post('/admin/wahana', [AdminWahanaController::class, 'store'])
            ->name('admin.wahana.store');
        Route::put('/admin/wahana/{product}/update', [AdminWahanaController::class, 'update'])
            ->name('admin.wahana.update');
    });

    // ═══════════════════════════════════════════════════════════════════
    // ⭐ WIZARD SETUP (design doc 22 Des 2026, D2).
    //
    // ⭐ 1 wizard, 4 langkah — menggantikan form terpisah yang bikin bingung.
    //   `kode_gate` & `terminal_code` DIBUAT OTOMATIS ⇒ manusia tak pilih nomor.
    //
    // ⭐ Permission: salah satu dari master.terminal / master.gate / master.sector
    //   (satu wizard mencakup terminal, gate, dan wahana).
    // ═══════════════════════════════════════════════════════════════════
    Route::middleware(['license', 'permission:master.terminal,master.gate,master.sector'])->group(function () {
        Route::get('/admin/setup', [AdminSetupWizardController::class, 'index'])
            ->name('admin.setup');
        Route::post('/admin/setup/wahana', [AdminSetupWizardController::class, 'storeWahana'])
            ->name('admin.setup.wahana.store');
        Route::post('/admin/setup/terminal', [AdminSetupWizardController::class, 'storeTerminal'])
            ->name('admin.setup.terminal.store');
        Route::post('/admin/setup/mapping', [AdminSetupWizardController::class, 'storeMapping'])
            ->name('admin.setup.mapping.store');
    });

    // ── Device (read-only monitoring tablet/bridge) ───────────────────
    Route::middleware(['license', 'permission:device.view'])->group(function () {
        Route::get('/admin/device', [AdminDeviceController::class, 'index'])
            ->name('admin.device.index');
    });

    // ── Top-up & Refund kartu (read-only ledger) ─────────────────────
    Route::middleware(['license', 'permission:transaction.topup'])->group(function () {
        Route::get('/admin/topup', [AdminCardLedgerController::class, 'topup'])
            ->name('admin.topup.index');
    });

    Route::middleware(['license', 'permission:transaction.refund'])->group(function () {
        Route::get('/admin/refund', [AdminCardLedgerController::class, 'refund'])
            ->name('admin.refund.index');
    });
});
