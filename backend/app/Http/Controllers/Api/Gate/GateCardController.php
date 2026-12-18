<?php

namespace App\Http\Controllers\Api\Gate;

use App\Exceptions\PrepaidBusinessException;
use App\Http\Controllers\Controller;
use App\Models\Merchant;
use App\Models\Terminal;
use App\Services\Card\CardGateService;
use App\Services\Prepaid\PrepaidContext;
use App\Support\Gate\DolanResponse;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

/**
 * ⭐⭐⭐ ENDPOINT KARTU UNTUK DEVICE GATE — server-authoritative.
 *
 * ⭐ Berbeda dengan `GateWebController` (session auth, untuk panel web):
 *   controller ini memakai **device.auth** — identitas terminal & merchant
 *   diambil dari **kredensial device**, BUKAN dari payload.
 *
 * ⭐ `kode_gate` TIDAK pernah diambil dari payload device — selalu dari
 *   mapping `gate_sectors` via `CardGateService::forTerminal()`
 *   (fail-closed). Device tidak boleh memilih gate tujuan sendiri.
 *
 * ⭐ Prefix `dolan/v1` ⇒ envelope `DolanResponse`:
 *   -Sukses  ⇒ HTTP 200 + `response.code = 200` (RC_OK) + `data`
 *   -Gagal   ⇒ HTTP 200 + `response.code = <kode bisnis>` + `data` (kalau ada)
 *   -Protocol⇒ HTTP 401 (terminal tidak valid / tidak aktif)
 *
 * ⚠️ Error bisnis tetap HTTP 200 karena device hanya mem-parse body saat
 *   HTTP 200 (kontrak `PrepaidResponse` yang sama).
 */
class GateCardController extends Controller
{
    public function __construct(private readonly CardGateService $cards) {}

    /**
     * ⭐ Baca saldo bucket gate — TIDAK mengubah apa pun.
     */
    public function inquiry(Request $request): JsonResponse
    {
        $ctx = $this->context($request);
        if ($ctx === null) {
            return DolanResponse::protocol(401, 'Unknown or inactive terminal');
        }

        try {
            $data = $this->cards->inquiry($request->all(), $ctx, (int) $ctx->terminal->id);
        } catch (PrepaidBusinessException $e) {
            return DolanResponse::business($e->ticketingCode, $e->getMessage());
        }

        return DolanResponse::business(DolanResponse::RC_OK, 'OK', $data);
    }

    /**
     * ⭐⭐ Potong saldo SERVER. `may_open_barrier` = izin buka palang.
     *
     * ⭐ Gagal ⇒ `may_open_barrier = false` ⇒ palang TIDAK boleh dibuka
     *   (fail-closed, K-A1).
     */
    public function deduct(Request $request): JsonResponse
    {
        $ctx = $this->context($request);
        if ($ctx === null) {
            return DolanResponse::protocol(401, 'Unknown or inactive terminal');
        }

        try {
            $data = $this->cards->deduct($request->all(), $ctx, (int) $ctx->terminal->id);
        } catch (PrepaidBusinessException $e) {
            // ⭐ Gagal ⇒ palang TIDAK boleh dibuka.
            return DolanResponse::business($e->ticketingCode, $e->getMessage(), [
                'may_open_barrier' => false,
            ]);
        }

        return DolanResponse::business(DolanResponse::RC_OK, 'OK', $data);
    }

    /**
     * ⭐ Rollback — palang gagal dibuka ⇒ kembalikan saldo ke bucket yang sama.
     *
     * `CardGateService::rollback()` sudah idempoten per `reff_no`.
     */
    public function rollback(Request $request): JsonResponse
    {
        $ctx = $this->context($request);
        if ($ctx === null) {
            return DolanResponse::protocol(401, 'Unknown or inactive terminal');
        }

        try {
            $data = $this->cards->rollback($request->all(), $ctx, (int) $ctx->terminal->id);
        } catch (PrepaidBusinessException $e) {
            return DolanResponse::business($e->ticketingCode, $e->getMessage());
        }

        return DolanResponse::business(DolanResponse::RC_OK, 'OK', $data);
    }

    /**
     * ⭐ Konteks prepaid dari kredensial device — merchant & terminal TIDAK
     * boleh diambil dari payload (anti cross-tenant).
     */
    private function context(Request $request): ?PrepaidContext
    {
        $terminal = $request->attributes->get('gate_terminal');
        if (! $terminal instanceof Terminal || ! $terminal->active) {
            return null;
        }

        $merchant = Merchant::query()->find($terminal->merchant_id);
        if (! $merchant) {
            return null;
        }

        return new PrepaidContext($merchant, null, $terminal);
    }
}
