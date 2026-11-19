<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use Illuminate\Contracts\View\View;

/**
 * ⭐ F5.8 — Panel lisensi.
 *
 * Halaman ini TIDAK punya angka sendiri: status, perangkat, dan event diambil
 * dari endpoint API lisensi (sumber tunggal, F5.2–F5.7). Blade hanya menyiapkan
 * shell + config; data dirender Alpine.
 */
class LicenseController extends Controller
{
    public function index(): View
    {
        return view('admin.license.index');
    }
}
