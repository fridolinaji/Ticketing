<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use Illuminate\Http\RedirectResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\View\View;

/**
 * Pengaturan tenant (scope merchant) & outlet.
 * Ini juga route WRITE sungguhan untuk menguji middleware lisensi.
 */
class SettingsController extends Controller
{
    public function index(Request $request): View
    {
        $merchantId = $request->user()?->merchant_id;

        $settings = DB::table('settings')
            ->where('merchant_id', $merchantId)
            ->where('scope', 'merchant')
            ->orderBy('key')
            ->get()
            ->keyBy('key');

        return view('admin.settings', [
            'settings' => $settings,
            'userName' => $request->user()?->full_name ?: $request->user()?->username,
            'roleName' => $request->user()?->role_name,
        ]);
    }

    public function update(Request $request): RedirectResponse
    {
        $data = $request->validate([
            'grace_period_day'  => ['nullable','integer','min:0','max:365'],
            'purchase_time_limit'=> ['nullable','integer','min:0','max:1440'],
        ]);

        $merchantId = $request->user()->merchant_id;

        foreach ($data as $key => $value) {
            if ($value === null) {
                continue;
            }
            DB::table('settings')->updateOrInsert(
                ['merchant_id' => $merchantId, 'scope' => 'merchant', 'key' => $key],
                ['value' => json_encode(['v' => $value]), 'updated_at' => now()]
            );
        }

        return back()->with('status', 'Pengaturan berhasil disimpan.');
    }
}
