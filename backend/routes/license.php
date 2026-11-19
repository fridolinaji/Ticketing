<?php

use App\Http\Controllers\Api\LicenseController;
use Illuminate\Support\Facades\Route;

/*
|--------------------------------------------------------------------------
| ⭐ F5 — Route API lisensi (panel admin, SESI)
|--------------------------------------------------------------------------
|
| Didaftarkan di bootstrap/app.php dengan middleware group `web` (SESSION),
| sama seperti `routes/reports.php` — endpoint ini dipanggil panel admin
| (Blade + Alpine) memakai cookie sesi + token CSRF, bukan token bearer.
|
| Prefix penuh: /api/license/*
|
| ⭐ Endpoint lisensi SENGAJA TIDAK memakai middleware `license`
|   (`EnsureLicenseIsActive`): ketika lisensi kedaluwarsa/terkunci, operator
|   justru PERLU redeem kode baru untuk memulihkan lisensi. Kalau middleware
|   itu dipasang, jalur pemulihan ikut terkunci — deadlock.
|
| ⭐ RBAC (fail-closed, dicek server-side):
|   - `license.view`   → status / perangkat / event
|   - `license.manage` → redeem kode / minta perpanjangan
|   Hanya Super Admin yang memegang kedua permission (lihat ReferenceDataSeeder).
|
*/

Route::middleware(['auth'])->group(function () {
    Route::post('/activate', [LicenseController::class, 'activate'])
        ->middleware('permission:license.manage')
        ->name('api.license.activate');
});
