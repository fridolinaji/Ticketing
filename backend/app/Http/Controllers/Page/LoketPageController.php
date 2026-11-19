<?php

namespace App\Http\Controllers\Page;

use App\Http\Controllers\Controller;
use App\Models\Terminal;
use Illuminate\Contracts\View\View;
use Illuminate\Http\Request;

/**
 * ⭐ F6.12 — Halaman LOKET (web app / PWA).
 */
class LoketPageController extends Controller
{
    public function index(Request $request): View
    {
        $user = $request->user();

        $terminals = Terminal::where('merchant_id', $user->merchant_id)
            ->where('active', true)
            ->orderBy('terminal_code')
            ->get(['id', 'terminal_code', 'name']);

        return view('loket.index', [
            'terminals'   => $terminals,
            'bridgeUrl'   => (string) config('gate.bridge_url'),
            'bridgeToken' => (string) (config('gate.bridge_token') ?? ''),
            'userName'    => (string) ($user->name ?: $user->username),
        ]);
    }
}
