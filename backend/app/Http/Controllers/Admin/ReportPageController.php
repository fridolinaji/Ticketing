<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Models\Outlet;
use App\Models\Terminal;
use App\Support\Report\ReportRegistry;
use Illuminate\Http\Request;
use Illuminate\View\View;

/**
 * ⭐ F4.7 — Halaman laporan generik.
 *
 * SATU controller + SATU template untuk 22 halaman laporan. Data diambil
 * Alpine dari endpoint API yang sudah ada (F4.2–F4.6) — jadi TIDAK ADA
 * logika bisnis report yang diduplikasi di layer UI.
 *
 * ⭐ Permission diperiksa di server (bukan hanya disembunyikan di menu) —
 * halaman yang tidak diizinkan → 403, bukan sekadar menu hilang.
 */
class ReportPageController extends Controller
{
    public function show(Request $request, string $slug): View
    {
        $report = ReportRegistry::find($slug);

        if ($report === null) {
            abort(404, 'Laporan tidak dikenal.');
        }

        $user = $request->user();

        // ⭐ Fail-closed: SuperAdmin boleh semua; selain itu harus punya permission.
        if (! $user->isSuperAdmin() && ! $user->hasPermission($report['permission'])) {
            abort(403, 'Anda tidak memiliki akses ke laporan ini.');
        }

        $merchantId = $user->merchant_id;

        return view('admin.reports.show', [
            'report'   => $report,
            'slug'     => $slug,
            'columns'  => ReportRegistry::parseColumns($report['columns']),
            'outlets'  => Outlet::where('merchant_id', $merchantId)->orderBy('code')->get(['id', 'code', 'name']),
            'terminals' => Terminal::where('merchant_id', $merchantId)->orderBy('terminal_code')->get(['id', 'terminal_code', 'name']),
            'userName' => $user->full_name ?: $user->username,
            'roleName' => $user->role_name,
        ]);
    }
}
