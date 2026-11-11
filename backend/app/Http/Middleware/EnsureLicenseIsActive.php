<?php

namespace App\Http\Middleware;

use App\Models\License;
use App\Services\License\LicenseGuard;
use App\Services\License\LicenseStatus;
use Closure;
use Illuminate\Http\Request;
use Symfony\Component\HttpFoundation\Response;

/**
 * Menegakkan lisensi pada halaman admin.
 *
 * ⭐ Aturan (keputusan Aji):
 *  - LOCKED / EXPIRED -> blokir **write**; **read & export tetap boleh**.
 *  - WARNING -> tetap jalan, hanya tampilkan banner.
 *
 * Middleware ini hanya menahan write; read dibiarkan lewat supaya data klien tetap bisa diekspor.
 */
class EnsureLicenseIsActive
{
    public function __construct(private readonly LicenseGuard $guard) {}

    public function handle(Request $request, Closure $next): Response
    {
        $license = $this->currentLicense($request);
        if ($license === null) {
            return $next($request);
        }

        $status = $this->guard->status($license);
        $request->attributes->set('license_status', $status->value);

        $isWrite = $request->isMethod('POST') || $request->isMethod('PUT') || $request->isMethod('PATCH') || $request->isMethod('DELETE');

        if ($isWrite && ! $status->allowsWrite()) {
            if ($request->expectsJson()) {
                return response()->json([
                    'response' => ['code' => 403, 'message' => $status === LicenseStatus::Expired
                        ? 'Lisensi kedaluwarsa. Transaksi dan top-up dinonaktifkan.'
                        : 'Lisensi terkunci. Transaksi dan top-up dinonaktifkan.'],
                    'data' => null,
                ], 403);
            }
            return back()->with('license_error', $status === LicenseStatus::Expired
                ? 'Lisensi kedaluwarsa. Transaksi dan top-up dinonaktifkan.'
                : 'Lisensi terkunci. Transaksi dan top-up dinonaktifkan.');
        }

        return $next($request);
    }

    private function currentLicense(Request $request): ?License
    {
        $user = $request->user();
        $merchantId = $user?->merchant_id ?? session('merchant_id');
        if (! $merchantId) {
            return null;
        }
        return License::where('merchant_id', $merchantId)->latest('id')->first();
    }
}
