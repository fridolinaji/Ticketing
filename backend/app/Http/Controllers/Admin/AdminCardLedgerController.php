<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Models\CardTransaction;
use Illuminate\Http\Request;
use Illuminate\View\View;

/**
 * ⭐ F8.5 — Riwayat Top-up & Refund kartu (ledger).
 *
 * Padanan existing (Dolan): `/card-transaction-report`, `/topup-refund-report`,
 * `/void-report`.
 *
 * ⭐ **Read-only.** Mutasi saldo kartu HANYA boleh lewat `TopupService` /
 *   `CardLedger` (dengan idempotency key + auth gate). Halaman admin ini
 *   hanya membaca `card_transactions` — supaya tidak ada jalur kedua yang
 *   bisa mengubah saldo tanpa jejak.
 *
 *  topup / refund dipisah jadi 2 menu agar kasir tak salah pilih.
 */
class AdminCardLedgerController extends Controller
{
    public function topup(Request $request): View
    {
        return $this->ledger($request, 'topup', 'Top-up');
    }

    public function refund(Request $request): View
    {
        return $this->ledger($request, 'refund', 'Refund');
    }

    private function ledger(Request $request, string $type, string $title): View
    {
        $user = $request->user();
        $merchantId = (int) $user->merchant_id;

        $transactions = CardTransaction::query()
            ->where('merchant_id', $merchantId)
            ->where('transaction_type', $type)
            ->with(['card'])
            ->orderByDesc('created_at')
            ->orderByDesc('id')
            ->limit(200)
            ->get();

        // ⭐ Ringkasan dari dataset yang sama — bukan query terpisah, supaya
        //   angka di header pasti cocok dengan baris yang tampil.
        $totalNominal = (int) $transactions->sum('amount');
        $count        = $transactions->count();

        return view('admin.card-ledger', [
            'title'        => $title,
            'type'         => $type,
            'transactions' => $transactions,
            'totalNominal' => $totalNominal,
            'count'        => $count,
            'userName'     => (string) ($user->name ?: $user->username),
            'roleName'     => (string) ($user->role_name ?? ''),
        ]);
    }
}
