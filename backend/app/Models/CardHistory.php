<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Factories\HasFactory;
use Illuminate\Database\Eloquent\Model;

/** Riwayat ringkas untuk layar "riwayat kartu". */
class CardHistory extends Model
{
    use HasFactory;

    protected $table = 'card_histories';

    public $timestamps = false;

    protected $fillable = [
        'merchant_id', 'card_id', 'trx_desc', 'amount',
        'prev_balance', 'last_balance', 'terminal_id', 'created_at',
    ];

    protected $casts = [
        'merchant_id'  => 'integer',
        'card_id'      => 'integer',
        'amount'       => 'integer',
        'prev_balance' => 'integer',
        'last_balance' => 'integer',
        'terminal_id'  => 'integer',
        'created_at'   => 'datetime',
    ];

    public function card() { return $this->belongsTo(Card::class); }
    /** ⭐ Transaksi ledger asal riwayat ini. */
    public function transaction() { return $this->belongsTo(CardTransaction::class, 'card_transaction_id'); }
}
