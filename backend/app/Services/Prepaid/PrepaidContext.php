<?php

namespace App\Services\Prepaid;

use App\Exceptions\PrepaidBusinessException;
use App\Models\Merchant;
use App\Models\Outlet;
use App\Models\Terminal;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Http\Request;

/**
 * Resolusi konteks merchant/outlet/terminal dari payload device.
 *
 * Device loket mengirim: `mid` (merchant), `outletId`, `tid` (terminal).
 * Fallback merchant tunggal dipakai untuk deployment lokal (site-local server).
 */
class PrepaidContext
{
    public function __construct(
        public readonly Merchant $merchant,
        public readonly ?Outlet $outlet = null,
        public readonly ?Terminal $terminal = null,
    ) {}

    public static function fromRequest(Request $request): self
    {
        $payload = $request->all();

        // ⭐⭐ `bid` = alias `mid`.
        //    Kontrak device existing (dari DEX): `topup-inquiry` mengirim
        //    `bid`, sedangkan endpoint lain mengirim `mid`. Keduanya harus
        //    diterima — kalau hanya `mid`, top-up dari device existing
        //    TIDAK akan menemukan merchant.
        $mid   = $payload['mid'] ?? $payload['bid'] ?? null;
        $tid   = $payload['tid'] ?? null;
        $outId = $payload['outlet_id'] ?? $payload['outletId'] ?? null;

        // ⭐ Identitas merchant ADRATAS di payload? Kalau YA, merchant WAJIB
        //   ditemukan — JANGAN diam-diam jatuh ke merchant lain.
        $merchantRequested = is_string($mid) ? trim($mid) !== '' : (is_numeric($mid) && (int) $mid > 0);

        $merchant = null;
        if (is_string($mid) && $mid !== '') {
            $merchant = Merchant::query()->where('code', $mid)->first();
        }
        if (! $merchant && is_numeric($mid)) {
            $merchant = Merchant::query()->find($mid);
        }

        if (! $merchant && ! $merchantRequested) {
            // Tidak ada identitas merchant di payload (mis. hanya test/CLI)
            // -> pakai merchant default. ⭐ HANYA untuk kasus ini.
            $merchant = Merchant::query()->orderBy('id')->first();
        }

        if (! $merchant) {
            // ⭐ Merchant yang diminta ada di payload tapi TIDAK ditemukan
            //   -> error JELAS, jangan fallback ke merchant lain.
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Merchant tidak ditemukan: ' . (is_scalar($mid) ? (string) $mid : '-')
            );
        }

        $terminal = null;
        if (is_string($tid) && $tid !== '') {
            $terminal = Terminal::query()
                ->where('merchant_id', $merchant->id)
                ->where('terminal_code', $tid)
                ->first();
        }
        if (! $terminal && is_numeric($tid)) {
            $terminal = Terminal::query()->where('merchant_id', $merchant->id)->find($tid);
        }

        $outlet = null;
        if (is_string($outId) && $outId !== '') {
            $outlet = Outlet::query()->where('merchant_id', $merchant->id)->where('code', $outId)->first();
        }
        if (! $outlet && is_numeric($outId)) {
            $outlet = Outlet::query()->where('merchant_id', $merchant->id)->find($outId);
        }
        if (! $outlet && $terminal?->outlet_id) {
            $outlet = Outlet::query()->find($terminal->outlet_id);
        }

        return new self($merchant, $outlet, $terminal);
    }
}
