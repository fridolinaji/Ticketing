<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

/**
 * ⭐ Saldo kartu **global** (agregat display) — 1 baris per kartu.
 *
 * ⚠️ **PERINGATAN (D3):** tabel ini **BUKAN** sumber kebenaran di model per-gate.
 * `card_gate_balances` yang otoritatif. Kolom di sini = **sum seluruh bucket**
 * — aman untuk display/report, **DILARANG** untuk otorisasi saldo.
 *
 * ⚠️ Model ini sebelumnya **HILANG** — `Card::balances()` menunjuk `CardBalance::class`
 * yang filenya tidak ada ⇒ relasi itu akan fatal bila dipanggil.
 *_negative finding_ plan induk §2.6 (Fase 2: dibuat bersama `CardGateBalance`).
 */
class CardBalance extends Model
{
    protected $table = 'card_balances';

    public $timestamps = false;

    protected $fillable = [
        'card_id', 'prev_balance', 'last_balance', 'diff',
    ];

    protected $casts = [
        'card_id'      => 'integer',
        'prev_balance' => 'integer',
        'last_balance' => 'integer',
        'diff'         => 'integer',
    ];

    public function card() { return $this->belongsTo(Card::class); }

    /**
     * Saldo global (agregat semua bucket per-gate). 0 = belum ada.
     */
    public function balance(): int
    {
        return (int) $this->last_balance;
    }
}
