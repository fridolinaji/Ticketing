<?php

use App\Http\Controllers\Api\LicenseController;
use Illuminate\Support\Facades\Route;

/*
|--------------------------------------------------------------------------
| ⭐ F5 — Route lisensi untuk PERANGKAT (bridge native)
|--------------------------------------------------------------------------
|
| Didaftarkan di bootstrap/app.php dengan middleware group `api` (STATELESS),
| sama seperti `routes/gate.php`, `routes/sync.php`, `routes/internal.php` —
| semua endpoint devices-to-server memakai group `api`.
|
| Prefix penuh: /api/license/*
|
| ⭐ Kenapa group `api` dan bukan `web`:
|   Group `web` membawa `PreventRequestForgery` (CSRF). Bridge native tidak
|   punya cookie sesi dan tidak bisa membawa token CSRF, jadi endpointnya
|   harus stateless. Autentikasi heartbeat memakai `device_secret` (bearer
|   token per perangkat), bukan sesi.
|
| ⭐ Endpoint ini juga TIDAK memakai middleware `license`: heartbeat adalah
|   laporan "perangkat masih hidup" — harus tetap diterima walau lisensi
|   kedaluwarsa, justru di saat itu diagnosesnya paling dibutuhkan.
|
*/

Route::post('/heartbeat', [LicenseController::class, 'heartbeat'])
    ->name('api.license.heartbeat');
