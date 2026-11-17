<?php

namespace App\Services\Library;

use App\Exceptions\PrepaidBusinessException;
use App\Models\Merchant;
use App\Models\Outlet;
use App\Models\Terminal;
use App\Support\Prepaid\TicketingCode;

/**
 * ⭐ Konteks merchant/outlet/terminal untuk surface `library/v1/*`.
 *
 * ⭐ Surface library dipanggil oleh CRYPTO SERVICE (bukan device langsung),
 * jadi payload-nya berisi `mid`/`bid` + `tid` dari device asal.
 *
 * ⭐ Aturan ketat: bila payload menyebut merchant, merchant WAJIB ditemukan —
 * JANGAN fallback ke tenant lain (mencegah kebocoran data antar-merchant).
 */
class LibraryContext
{
    public function __construct(
        public readonly Merchant $merchant,
        public readonly ?Outlet $outlet = null,
        public readonly ?Terminal $terminal = null,
    ) {}

    /**
     * @param  array<string, mixed>  $payload
     */
    public static function fromPayload(array $payload): self
    {
        // ⭐ `bid` = alias `mid` (kontrak device existing).
        $mid   = $payload['mid'] ?? $payload['bid'] ?? null;
        $tid   = $payload['tid'] ?? null;
        $outId = $payload['outlet_id'] ?? $payload['outletId'] ?? null;

        $merchantRequested = is_string($mid) && trim($mid) !== ''
            ? true
            : (is_numeric($mid) && (int) $mid > 0);

        $merchant = null;

        if (is_string($mid) && trim($mid) !== '') {
            $merchant = Merchant::query()->where('code', trim($mid))->first();
        }

        if (! $merchant && is_numeric($mid)) {
            $merchant = Merchant::query()->find((int) $mid);
        }

        if (! $merchant && ! $merchantRequested) {
            // Tidak ada identitas merchant -> merchant default (deployment lokal).
            $merchant = Merchant::query()->orderBy('id')->first();
        }

        if (! $merchant) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_UNKNOWN,
                'Merchant tidak ditemukan: '.((string) $mid)
            );
        }

        $terminal = null;

        if (is_numeric($tid) && (int) $tid > 0) {
            $terminal = Terminal::query()
                ->where('merchant_id', $merchant->id)
                ->whereKey((int) $tid)
                ->first();
        }

        $outlet = null;

        if (is_numeric($outId) && (int) $outId > 0) {
            $outlet = Outlet::query()
                ->where('merchant_id', $merchant->id)
                ->whereKey((int) $outId)
                ->first();
        }

        return new self($merchant, $outlet, $terminal);
    }
}
