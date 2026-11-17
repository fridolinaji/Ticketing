<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Factories\HasFactory;
use Illuminate\Database\Eloquent\Model;

/** Ledger transaksi kartu — sumber kebenaran saldo. */
class CardTransaction extends Model
{
    use HasFactory;

    protected $table = 'card_transactions';

    public $timestamps = false;

    protected $fillable = [
        'merchant_id', 'card_id', 'terminal_id', 'outlet_id', 'transaction_type',
        'kode_gate', 'amount', 'prev_balance', 'last_balance', 'diff',
        'reff_no', 'acak', 'idempotency_key', 'device_id', 'created_at',
    ];

    protected $casts = [
        'merchant_id'   => 'integer',
        'card_id'       => 'integer',
        'terminal_id'   => 'integer',
        'outlet_id'     => 'integer',
        'kode_gate'     => 'integer',
        'amount'        => 'integer',
        'prev_balance'  => 'integer',
        'last_balance'  => 'integer',
        'diff'          => 'integer',
        'acak'          => 'integer',
        'created_at'    => 'datetime',
    ];

    public function card()     { return $this->belongsTo(Card::class); }
    /** ⭐ Riwayat kartu untuk transaksi ini (satu-ke-satu). */
    public function history() { return $this->hasOne(CardHistory::class, 'card_transaction_id'); }
    public function terminal() { return $this->belongsTo(Terminal::class); }
}
