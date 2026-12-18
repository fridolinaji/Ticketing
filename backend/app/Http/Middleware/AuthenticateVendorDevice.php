<?php

namespace App\Http\Middleware;

use App\Models\Merchant;
use App\Models\Terminal;
use Closure;
use Illuminate\Http\Request;
use Symfony\Component\HttpFoundation\Response;

/**
 * ⭐⭐⭐ AUTENTIKASI DEVICE VENDOR (APK loket existing) — `api/v1/*`.
 *
 * ⭐ LATAR (temuan keamanan P0, 17 Des 2026):
 *   `POST /api/v1/deduct` tanpa kredensial diproses sampai "Card not found"
 *   (HTTP 200, `code=65488`) ⇒ auth TIDAK dicek sama sekali.
 *   `PrepaidContext::fromRequest()` mengambil merchant dari payload
 *   `mid`/`bid` ⇒ cross-tenant antar merchant.
 *
 * ⭐ MENGAPA BUKAN `device.auth` (AuthenticateDevice):
 *   APK loket existing di lapangan (`com.mdd.dolan_tablet` v2.0.54)
 *   **TIDAK** mengirim device token. Bukti dari DEX vendor (17 Des 2026):
 *     - `TopupInquiryRequest` field = `amount, bid, cardNumber,
 *       deviceTimestamp, outletId, persoReff, prevBalance, reffNo,
 *       requestTimestamp, tid, username` — TIDAK ADA `debug_token`.
 *     - `DeductPrepaidRequest` field = `amount, bid, cardNumber,
 *       deviceTimestamp, lastBalance, mid, prevBalance, reffNo,
 *       requestTimestamp, samReport, tid` — TIDAK ADA `debug_token`.
 *     - `X-Device-Token` tidak ada di kedua DEX vendor.
 *   ⇒ `device.auth` di sini **PASTI break** perangkat yang dipakai pelanggan.
 *
 * ⭐ STRATEGI — proteksi yang KOMPATIBEL:
 *   1. `tid` WAJIB diisi dan terminal WAJIB terdaftar + AKTIF (fail-closed).
 *   2. Merchant WAJIB berasal dari terminal (mapping server) — bukan dari
 *      payload `mid`/`bid` ⇒ cross-tenant mustahil terjadi.
 *   3. Kalau payload menyebut `mid`/`bid` yang **berbeda** dari merchant
 *      terminal ⇒ DITOLAK (percobaan cross-tenant).
 *   4. `username` (login vendor) wajib ada ⇒ jejak audit ada.
 *
 * ⭐ Menghentikan `PrepaidContext::fromRequest()` memakai payload merchant:
 *   middleware ini menaruh merchant terminal ke atribut request
 *   `prepaid_merchant`, dan `PrepaidContext::fromRequest()` memprioritaskan
 *   atribut itu.
 */
class AuthenticateVendorDevice
{
    public function handle(Request $request, Closure $next): Response
    {
        $payload = $request->all();

        $tid = $payload['tid'] ?? null;
        $tid = is_string($tid) ? trim($tid) : '';

        if ($tid === '') {
            return $this->reject($request, 'terminal_identifier_required');
        }

        /** @var Terminal|null $terminal */
        $terminal = Terminal::query()
            ->where('terminal_code', $tid)
            ->first();

        if (! $terminal || ! $terminal->active) {
            return $this->reject($request, 'unknown_or_inactive_terminal');
        }

        /** @var Merchant|null $merchant */
        $merchant = Merchant::query()->find($terminal->merchant_id);
        if (! $merchant) {
            return $this->reject($request, 'merchant_not_found');
        }

        // ⭐⭐ Anti cross-tenant: merchant di payload HARUS sama dengan
        //   merchant terminal. Kalau berbeda ⇒ percobaan ⇒ tolak.
        $requestedMid = $payload['mid'] ?? $payload['bid'] ?? null;
        if (is_string($requestedMid) && trim($requestedMid) !== '') {
            $requested = trim($requestedMid);

            $matchesCode = strcasecmp($requested, (string) $merchant->code) === 0;
            $matchesId = is_numeric($requested) && (int) $requested === (int) $merchant->id;

            if (! $matchesCode && ! $matchesId) {
                return $this->reject($request, 'merchant_mismatch');
            }
        }

        // ⭐ Login vendor (username) wajib ada → ada jejak audit.
        $username = $payload['username'] ?? null;
        if (! is_string($username) || trim($username) === '') {
            return $this->reject($request, 'username_required');
        }

        $request->attributes->set('vendor_terminal', $terminal);
        $request->attributes->set('prepaid_merchant', $merchant);

        return $next($request);
    }

    /**
     * ⭐ Tolak + jejak audit. Percobaan gagal = kejadian keamanan.
     */
    private function reject(Request $request, string $reason): Response
    {
        try {
            $terminal = $request->attributes->get('vendor_terminal');

            app(\App\Services\Audit\CryptoAuditLogger::class)->log(
                \App\Services\Audit\CryptoAuditLogger::ACTION_KEY_CEREMONY_FAILED,
                [
                    'state'         => 'REJECTED',
                    'reason'        => $reason,
                    'source'        => 'vendor_device_auth',
                    'terminal_code' => (string) ($request->input('tid') ?? ''),
                    'sn'            => (string) ($request->input('sn') ?? ''),
                ],
                merchantId: $terminal instanceof Terminal ? (int) $terminal->merchant_id : null,
                actorType: 'device',
                ip: $request->ip(),
            );
        } catch (\Throwable) {
            // Audit tidak boleh menambah masalah baru.
        }

        return \App\Support\Prepaid\PrepaidResponse::make(
            \App\Support\Prepaid\TicketingCode::ERROR_HOST_VALIDATION_FAILED,
            'Perangkat tidak dikenali atau tidak aktif.',
            null,
            $request,
            401,
        );
    }
}
