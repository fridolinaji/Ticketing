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

        $mid   = $payload['mid'] ?? null;
        $tid   = $payload['tid'] ?? null;
        $outId = $payload['outlet_id'] ?? $payload['outletId'] ?? null;

        $merchant = null;
        if (is_string($mid) && $mid !== '') {
            $merchant = Merchant::query()->where('code', $mid)->first();
        }
        if (! $merchant && is_numeric($mid)) {
            $merchant = Merchant::query()->find($mid);
        }
        if (! $merchant) {
            $merchant = Merchant::query()->orderBy('id')->first();
        }

        if (! $merchant) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_HOST_VALIDATION_FAILED, 'Merchant not configured');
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
