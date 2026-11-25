<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Models\DeviceCredential;
use Illuminate\Http\Request;
use Illuminate\View\View;

/**
 * ⭐ F8.5 — Halaman Device (tablet/bridge yang terdaftar).
 *
 * Padanan existing (Dolan): `/terminal/terminal-user` + `/user-management`.
 *
 * ⭐ **Read-only.** Device di-provision saat tablet.register / bridge
 *   daftarkan diri ke server (device_key, token). Admin **memantau** status,
 *   bukan mengedit kredensial perangkat dari web — mengedit token dari UI
 *   admin adalah jalur bypass yang berisiko.
 *
 *   Revoke device dilakukan di Lisensi (panel aktivasi), di sana sudah ada
 *   alur revoke/restore + event history.
 */
class AdminDeviceController extends Controller
{
    public function index(Request $request): View
    {
        $user = $request->user();
        $merchantId = (int) $user->merchant_id;

        $devices = DeviceCredential::query()
            ->where('merchant_id', $merchantId)
            ->with('terminal')
            ->orderByDesc('last_seen_at')
            ->get();

        // ⭐ "Online" = pernah heartbeat < 5 menit terakhir.
        $onlineThreshold = now()->subMinutes(5);

        return view('admin.device', [
            'devices' => $devices,
            'onlineThreshold' => $onlineThreshold,
            'userName' => (string) ($user->name ?: $user->username),
            'roleName' => (string) ($user->role_name ?? ''),
        ]);
    }
}
