<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Models\License;
use App\Models\Terminal;
use App\Services\License\LicenseGuard;
use App\Support\Report\DashboardRegistry;
use Illuminate\Http\Request;
use Illuminate\View\View;

/** Shell admin panel — halaman dashboard ringkas (F0.10) + widget laporan (F4.7). */
class DashboardController extends Controller
{
    public function __construct(private readonly LicenseGuard $guard) {}

    public function __invoke(Request $request): View
    {
        $user = $request->user();
        $merchantId = $user?->merchant_id;

        $license = License::where('merchant_id', $merchantId)->latest('id')->first();
        $status  = $license ? $this->guard->status($license) : null;

        // ⭐ F4.7 — 9 widget dashboard (8 endpoint F4.2 + panel pendapatan harian).
        $widgets = array_map(function (array $w) {
            $w['parsed_columns'] = DashboardRegistry::parse($w['columns']);
            $w['parsed_kpis']    = DashboardRegistry::parse($w['kpis']);

            return $w;
        }, DashboardRegistry::visibleTo($user));

        return view('admin.dashboard', [
            'license'        => $license,
            'licenseStatus'  => $status,
            'remainingDays'  => $license ? $this->guard->remainingDays($license) : null,
            'terminalCount'  => $merchantId ? Terminal::where('merchant_id', $merchantId)->count() : 0,
            'userName'       => $user?->full_name ?: $user?->username,
            'roleName'       => $user?->role_name,
            'widgets'        => $widgets,
        ]);
    }
}
