<?php

namespace App\Http\Controllers\Page;

use App\Http\Controllers\Controller;
use App\Models\License;
use App\Models\Terminal;
use Illuminate\Contracts\View\View;
use Illuminate\Http\Request;

/**
 * ⭐ F6.12 — Halaman GATE (web app / PWA).
 *
 * UI dipindah dari APK ke web (keputusan Aji 18 Nov 2026). Halaman ini
 * diganti bridge native untuk operasi hardware (buka gerbang).
 */
class GatePageController extends Controller
{
    public function index(Request $request): View
    {
        $user = $request->user();

        $terminals = Terminal::where('merchant_id', $user->merchant_id)
            ->where('active', true)
            ->orderBy('terminal_code')
            ->get(['id', 'terminal_code', 'name']);

        return view('gate.index', [
            'terminals'  => $terminals,
            'bridgeUrl'  => (string) config('gate.bridge_url'),
            'bridgeToken' => (string) (config('gate.bridge_token') ?? ''),
            'userName'   => (string) ($user->name ?: $user->username),
            'license'    => $this->licenseSummary((int) $user->merchant_id),
        ]);
    }

    /**
     * ⭐ F8.4 — Halaman GATE mode KARTU (tab terpisah dari mode tiket).
     *
     * ⭐ Alur "potong → catat → buka" dijaga `card-gate-flow.js` (modul murni,
     *   diuji `node --test`).
     */
    public function card(Request $request): View
    {
        $user = $request->user();

        $terminals = Terminal::where('merchant_id', $user->merchant_id)
            ->where('active', true)
            ->orderBy('terminal_code')
            ->get(['id', 'terminal_code', 'name']);

        return view('gate.card', [
            'terminals'  => $terminals,
            'bridgeUrl'  => (string) config('gate.bridge_url'),
            'bridgeToken' => (string) (config('gate.bridge_token') ?? ''),
            'userName'   => (string) ($user->name ?: $user->username),
        ]);
    }

    /**
     * Ringkasan lisensi untuk badge di header.
     *
     * @return array{status:string,label:string,days_left:?int}
     */
    private function licenseSummary(int $merchantId): array
    {
        $license = License::where('merchant_id', $merchantId)
            ->orderByDesc('id')
            ->first();

        if (! $license) {
            return ['status' => 'none', 'label' => 'Lisensi: tidak ada', 'days_left' => null];
        }

        // ⭐ Kolom periode lisensi: `not_after` (bukan `ends_at`).
        $endsAt = $license->not_after ? \Illuminate\Support\Carbon::parse($license->not_after) : null;
        $daysLeft = $endsAt ? (int) now()->startOfDay()->diffInDays($endsAt->startOfDay(), false) : null;

        $expired = $endsAt !== null && $endsAt->lt(now());

        return [
            'status'    => $expired ? 'expired' : 'active',
            'label'     => $expired ? 'Lisensi: kedaluwarsa' : 'Lisensi: aktif',
            'days_left' => $daysLeft,
        ];
    }
}
