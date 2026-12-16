<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

/**
 * ⭐ Saldo kartu **per-gate** — bucket `(card_id, kode_gate)`.
 *
 * Fase 2 — `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md`.
 * Tabel: `card_gate_balances` (migration `2026_12_16_000001`).
 *
 * ⭐ Ini adalah **sumber kebenaran saldo** untuk model per-gate.
 * `cards.balance_cached` & `card_balances` = **agregat display** (D3) — jangan
 * dipakai untuk otorisasi saldo.
 *
 * ⭐ Key = `kode_gate`, bukan `terminal_id`: 1 wahana boleh punya banyak terminal
 * ⇒ semuanya fallback ke satu bucket yang sama.
 *
 * ⭐ `kode_gate = 0` = bucket "belum dialokasikan" (backfill Fase 6).
 * **Tidak boleh** dipakai untuk deduct di gate mana pun.
 *
 * ⭐ Uang = integer rupiah (Hard Rule 15).
 */
class CardGateBalance extends Model
{
    protected $table = 'card_gate_balances';

    public $timestamps = false;

    protected $fillable = [
        'merchant_id', 'card_id', 'kode_gate',
        'prev_balance', 'last_balance', 'diff',
    ];

    protected $casts = [
        'merchant_id'  => 'integer',
        'card_id'      => 'integer',
        'kode_gate'    => 'integer',
        'prev_balance' => 'integer',
        'last_balance' => 'integer',
        'diff'         => 'integer',
    ];

    public function card()     { return $this->belongsTo(Card::class); }
    public function merchant() { return $this->belongsTo(Merchant::class); }

    /**
     * ⭐ Bucket "belum dialokasikan" — bucket ini tidak boleh dipakai deduct.
     */
    public const UNALLOCATED_GATE = 0;

    /**
     * Saldo bucket ini (rupiah). 0 = belum pernah ada bucket.
     */
    public function balance(): int
    {
        return (int) $this->last_balance;
    }

    /**
     * Saldo bucket untuk 1 kartu pada 1 gate. 0 = belum ada bucket.
     */
    public static function balanceOf(int $cardId, int $kodeGate): int
    {
        return (int) static::query()
            ->where('card_id', $cardId)
            ->where('kode_gate', $kodeGate)
            ->value('last_balance');
    }
}
