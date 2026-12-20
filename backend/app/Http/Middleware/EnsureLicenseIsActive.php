<?php

namespace App\Http\Middleware;

use App\Models\License;
use App\Models\Merchant;
use App\Services\License\LicenseGuard;
use App\Services\License\LicenseStatus;
use Closure;
use Illuminate\Http\Request;
use Symfony\Component\HttpFoundation\Response;

/**
 * Menegakkan lisensi pada halaman admin **dan** endpoint device.
 *
 * ⭐ Aturan (keputusan Aji):
 *  - LOCKED / EXPIRED / INVALID -> blokir **write**; **read & export tetap boleh**.
 *  - WARNING -> tetap jalan, hanya tampilkan banner.
 *  - ⭐ F8.3 — tanpa lisensi yang valid (production) -> blokir write.
 *
 * Middleware ini hanya menahan write; read dibiarkan lewat supaya data klien
 * tetap bisa diekspor.
 *
 * ⭐ F8.3 — resolution merchant untuk endpoint device:
 *   Permintaan dari APK/Loket tidak punya admin yang login. Merchant-nya
 *   datang dari middleware `vendor.device` (atribut `prepaid_merchant`) —
 *   yang diambil dari mapping terminal di server, bukan dari payload.
 */
class EnsureLicenseIsActive
{
    public function __construct(private readonly LicenseGuard $guard) {}

    public function handle(Request $request, Closure $next): Response
    {
        $isWrite = $request->isMethod('POST') || $request->isMethod('PUT') || $request->isMethod('PATCH') || $request->isMethod('DELETE');

        $license = $this->currentLicense($request);

        // ⭐ F8.3 — production: tanpa lisensi ⇒ write diblokir.
        if ($license === null) {
            if ($isWrite && $this->requiresSignedGrant()) {
                return $this->blocked(
                    $request,
                    'Lisensi belum diaktivasi. Hubungi vendor untuk kode aktivasi.'
                );
            }

            return $next($request);
        }

        $status = $this->guard->status($license);
        $request->attributes->set('license_status', $status->value);

        if ($isWrite && ! $status->allowsWrite()) {
            return $this->blocked($request, $this->messageFor($status));
        }

        return $next($request);
    }

    private function messageFor(LicenseStatus $status): string
    {
        return match ($status) {
            LicenseStatus::Expired => 'Lisensi kedaluwarsa. Transaksi dan top-up dinonaktifkan.',
            LicenseStatus::Locked  => 'Lisensi terkunci. Transaksi dan top-up dinonaktifkan.',
            LicenseStatus::Invalid => 'Lisensi belum diaktivasi atau tidak valid. Hubungi vendor untuk kode aktivasi.',
            default                => 'Lisensi tidak mengizinkan operasi tulis.',
        };
    }

    /**
     * @param  string  $message
     */
    private function blocked(Request $request, string $message): Response
    {
        if ($request->expectsJson()) {
            return response()->json([
                'response' => ['code' => 403, 'message' => $message],
                'data' => null,
            ], 403);
        }

        return back()->with('license_error', $message);
    }

    private function currentLicense(Request $request): ?License
    {
        $merchantId = $this->merchantId($request);
        if (! $merchantId) {
            return null;
        }

        return License::where('merchant_id', $merchantId)->latest('id')->first();
    }

    /**
     * ⭐ Merchant untuk permintaan ini.
     *
     * Prioritas:
     *  1. Atribut `prepaid_merchant` (middleware `vendor.device`) — untuk
     *     endpoint device. Merchant dari mapping terminal server.
     *  2. User yang login (panel admin).
     *  3. `session('merchant_id')`.
     */
    private function merchantId(Request $request): ?int
    {
        $serverMerchant = $request->attributes->get('prepaid_merchant');
        if ($serverMerchant instanceof Merchant) {
            return (int) $serverMerchant->id;
        }

        $user = $request->user();
        if ($user !== null && isset($user->merchant_id)) {
            return (int) $user->merchant_id;
        }

        $session = session('merchant_id');

        return $session !== null && $session !== '' ? (int) $session : null;
    }

    private function requiresSignedGrant(): bool
    {
        return (bool) config('license.require_signed_grant', false);
    }
}
