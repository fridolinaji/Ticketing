<?php

namespace App\Http\Controllers\Api\Gate;

use App\Exceptions\PrepaidBusinessException;
use App\Http\Controllers\Controller;
use App\Models\Merchant;
use App\Models\Outlet;
use App\Models\Terminal;
use App\Services\Card\CardGateService;
use App\Services\Prepaid\PrepaidContext;
use App\Services\Sync\SyncBatchService;
use App\Support\Prepaid\PrepaidResponse;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

/**
 * ⭐ F6.12 — API gate untuk **WEB APP** (PWA), bukan device.
 *
 * Kenapa perlu endpoint terpisah:
 *  - Endpoint device (`/dolan/v1/ticket/*`) dilindungi `device.auth` (token
 *    perangkat). Browser tablet **tidak boleh** memegang token device.
 *  - Web app pakai **sesi staf** (login) + permission → RBAC server-driven.
 *
 * ⭐ Logika bisnis **TIDAK diduplikasi**: request diteruskan ke
 *   `TicketController` (device API) yang sudah terverifikasi —/device API
 *   byte-per-byte tidak berubah.
 */
class GateWebController extends Controller
{
    /** Validasi tiket (tanpa memotong kuota). */
    public function inquiry(Request $request): JsonResponse
    {
        return $this->delegate($request, 'inquiry');
    }

    /** Redeem tiket (potong kuota) — ATOMIK di sisi service. */
    public function redeem(Request $request): JsonResponse
    {
        return $this->delegate($request, 'redeem');
    }

    /** Keluar dari wahana (exit). */
    public function exitTicket(Request $request): JsonResponse
    {
        return $this->delegate($request, 'exit');
    }

    /**
     * ⭐ F6.13 — Terima antrean validasi offline dari web app gate.
     *
     * ⭐ Memakai kontrak F3 yang sudah ada (`device_sync_batches` +
     *   `SyncBatchService`) — TIDAK kontrak baru. Batch dengan `batch_ref`
     *   sama tidak diproses dua kali (idempotensi).
     *
     * ⭐ Tenant berasal dari **sesi staf**, bukan dari body ⇒ halaman gate
     *   tenant A tidak bisa menyinkronkan tiket tenant B.
     */
    public function syncBatch(Request $request): JsonResponse
    {
        $user = $request->user();

        if (! $user) {
            return response()->json([
                'response' => ['code' => 401, 'message' => 'Belum login'],
                'data'     => null,
            ], 401);
        }

        $terminal = $this->resolveTerminal($request, (int) $user->merchant_id);

        if (! $terminal) {
            return response()->json([
                'response' => ['code' => 600, 'message' => 'Terminal tidak valid atau tidak aktif'],
                'data'     => null,
            ], 400);
        }

        $payload = $request->all();

        try {
            $data = app(SyncBatchService::class)->apply(
                $payload,
                (int) $user->merchant_id,
                (int) $terminal->id,
                (string) ($payload['device_id'] ?? $terminal->terminal_code),
            );
        } catch (\App\Exceptions\PrepaidBusinessException $e) {
            return response()->json([
                'response' => ['code' => $e->ticketingCode, 'message' => $e->getMessage()],
                'data'     => null,
            ], 422);
        }

        return PrepaidResponse::make(TicketingCode::NO_ERROR, null, $data);
    }

    // ══════════════════════════════════════════════════════════════════
    // ⭐ F8.4 — MODE KARTU di gerbang (jalur terpisah; tiket tidak disentuh)
    // ══════════════════════════════════════════════════════════════════

    /**
     * ⭐ Tap kartu — inquiry: baca saldo + hitung fee. **Tidak mengubah saldo.**
     */
    public function cardInquiry(Request $request): JsonResponse
    {
        $ctx = $this->cardContext($request);

        if ($ctx === null) {
            return $this->cardError(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Terminal tidak valid atau tidak aktif'
            );
        }

        try {
            $data = app(CardGateService::class)->inquiry(
                $request->all(),
                $ctx,
                (int) $ctx->terminal->id,
            );
        } catch (PrepaidBusinessException $e) {
            return $this->cardError($e->ticketingCode, $e->getMessage());
        }

        return PrepaidResponse::business(TicketingCode::NO_ERROR, null, $data);
    }

    /**
     * ⭐ Potong saldo kartu.
     *
     * ⭐ `may_open_barrier` hanya `true` kalau potong saldo **berhasil**.
     *   Web app WAJIB membuka palang **setelah** endpoint ini sukses —
     *   itu yang menjamin urutan "potong → catat → buka" (aturan §1).
     */
    public function cardDeduct(Request $request): JsonResponse
    {
        $ctx = $this->cardContext($request);

        if ($ctx === null) {
            return $this->cardError(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Terminal tidak valid atau tidak aktif'
            );
        }

        try {
            $data = app(CardGateService::class)->deduct(
                $request->all(),
                $ctx,
                (int) $ctx->terminal->id,
            );
        } catch (PrepaidBusinessException $e) {
            // ⭐ Gagal ⇒ palang TIDAK boleh dibuka.
            return $this->cardError($e->ticketingCode, $e->getMessage(), false);
        }

        return PrepaidResponse::business(TicketingCode::NO_ERROR, null, $data + [
            'may_open_barrier' => true,
        ]);
    }

    /**
     * ⭐ Rollback: kembalikan saldo ke kartu kalau palang gagal dibuka.
     *
     * ⭐ 2 baris (deduct lalu refund) — bukan 1 baris void (keputusan audit).
     */
    public function cardRollback(Request $request): JsonResponse
    {
        $ctx = $this->cardContext($request);

        if ($ctx === null) {
            return $this->cardError(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Terminal tidak valid atau tidak aktif'
            );
        }

        try {
            $data = app(CardGateService::class)->rollback(
                $request->all(),
                $ctx,
                (int) $ctx->terminal->id,
            );
        } catch (PrepaidBusinessException $e) {
            return $this->cardError($e->ticketingCode, $e->getMessage());
        }

        return PrepaidResponse::business(TicketingCode::NO_ERROR, 'Saldo dikembalikan ke kartu', $data);
    }

    /**
     * Bangun konteks prepaid dari SESI + terminal milik tenant yang sama.
     */
    private function cardContext(Request $request): ?PrepaidContext
    {
        $user = $request->user();

        if (! $user) {
            return null;
        }

        $terminal = $this->resolveTerminal($request, (int) $user->merchant_id);

        if (! $terminal) {
            return null;
        }

        return new PrepaidContext(
            Merchant::query()->findOrFail((int) $user->merchant_id),
            $user->outlet_id ? Outlet::query()->find((int) $user->outlet_id) : null,
            $terminal,
        );
    }

    /**
     * Error bisnis kartu ⇒ HTTP 200 + `response.code` (kontrak PrepaidResponse).
     *
     * @param bool $mayOpenBarrier Selalu `false` untuk error.
     */
    private function cardError(int $code, string $message, bool $mayOpenBarrier = false): JsonResponse
    {
        return PrepaidResponse::business($code, $message, [
            'may_open_barrier' => $mayOpenBarrier,
        ]);
    }

    /**
     * Siapkan konteks terminal lalu delegasikan ke controller device.
     */
    private function delegate(Request $request, string $method): JsonResponse
    {
        $user = $request->user();

        if (! $user) {
            return response()->json([
                'response' => ['code' => 401, 'message' => 'Belum login'],
                'data'     => null,
            ], 401);
        }

        $terminal = $this->resolveTerminal($request, (int) $user->merchant_id);

        if (! $terminal) {
            return response()->json([
                'response' => ['code' => 600, 'message' => 'Terminal tidak valid atau tidak aktif'],
                'data'     => null,
            ], 400);
        }

        // ⭐ Atribut yang sama dengan yang dipakai `TicketController` device API.
        $request->attributes->set('gate_terminal', $terminal);
        $request->attributes->set('gate_credential', null);

        return app(TicketController::class)->{$method}($request);
    }

    /**
     * Resolve terminal milik tenant pemanggil.
     *
     * ⭐ Isolasi tenant: terminal milik merchant lain → `null` (jangan sampai
     *   halaman gate milik tenant A bisa memvalidasi tiket tenant B).
     */
    private function resolveTerminal(Request $request, int $merchantId): ?Terminal
    {
        $code = (string) ($request->input('terminal') ?? $request->header('X-Terminal') ?? '');
        $code = trim($code);

        if ($code === '') {
            return null;
        }

        $terminal = Terminal::where('terminal_code', $code)->first();

        if (! $terminal) {
            return null;
        }

        if ((int) $terminal->merchant_id !== $merchantId) {
            return null;
        }

        if (! $terminal->active) {
            return null;
        }

        return $terminal;
    }
}
