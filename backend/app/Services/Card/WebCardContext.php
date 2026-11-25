<?php

namespace App\Services\Card;

use App\Exceptions\PrepaidBusinessException;
use App\Models\Card;
use App\Models\Merchant;
use App\Models\Outlet;
use App\Models\Terminal;
use App\Services\Prepaid\PrepaidContext;
use App\Support\Prepaid\TicketingCode;

/**
 * ⭐ F8.4 — Penyesuaian konteks web (sesi staf) → `PrepaidContext`.
 *
 * ⭐ **Kenapa perlu:** `PrepaidContext::fromRequest()` mengambil merchant dari
 *   **body** (`mid`/`bid`) — itu untuk device API. Untuk **web app** tenant
 *   datang dari **sesi staf**, bukan dari input bebas. Kalau tenant diambil
 *   dari body, halaman loket tenant A bisa membaca kartu tenant B.
 *
 * ⭐ Adaptasi ini **hanya** mengubah cara menentukan tenant + terminal;
 *   aturan domain tetap hidup di service yang sama (`CardLedger`,
 *   `TopupService`, `CardGateService`).
 */
class WebCardContext
{
    /**
     * Bangun konteks dari user yang sedang login + terminal pilihan.
     *
     * @throws PrepaidBusinessException kalau terminal tidak valid / tenant lain.
     */
    public static function fromSession(
        int $merchantId,
        ?int $outletId,
        string $terminalCode,
        ?int $terminalId = null,
    ): PrepaidContext {
        $merchant = Merchant::query()->find($merchantId);
        if (! $merchant) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Merchant tidak ditemukan'
            );
        }

        $outlet = $outletId ? Outlet::query()->find($outletId) : null;

        $terminal = null;
        if ($terminalId !== null) {
            $terminal = Terminal::query()
                ->where('merchant_id', $merchantId)
                ->find($terminalId);
        } elseif ($terminalCode !== '') {
            $terminal = Terminal::query()
                ->where('merchant_id', $merchantId)
                ->where('terminal_code', $terminalCode)
                ->first();
        }

        if (! $terminal) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Terminal tidak valid atau tidak aktif'
            );
        }

        if (! $terminal->active) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Terminal tidak aktif'
            );
        }

        return new PrepaidContext($merchant, $outlet, $terminal);
    }

    /**
     * Cari kartu milik tenant — dipakai layar "cari kartu" di loket.
     *
     * @throws PrepaidBusinessException kalau tidak ditemukan.
     */
    public static function findCard(int $merchantId, string $cardUid, string $cardNumber): Card
    {
        $cardUid = trim($cardUid);
        $cardNumber = trim($cardNumber);

        if ($cardUid === '' && $cardNumber === '') {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_INVALID_CARD,
                'card_uid atau card_number wajib diisi'
            );
        }

        $card = Card::query()
            ->where('merchant_id', $merchantId)
            ->where(function ($q) use ($cardUid, $cardNumber) {
                if ($cardUid !== '') {
                    $q->where('card_uid', $cardUid);
                }
                if ($cardNumber !== '') {
                    $q->orWhere('card_number', $cardNumber);
                }
            })
            ->first();

        if (! $card) {
            throw PrepaidBusinessException::cardNotFound();
        }

        return $card;
    }
}
