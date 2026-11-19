<?php

namespace App\Http\Controllers\Api\Gate;

use App\Http\Controllers\Controller;
use App\Models\Terminal;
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
