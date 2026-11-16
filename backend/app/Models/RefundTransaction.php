<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Factories\HasFactory;
use Illuminate\Database\Eloquent\Model;

/**
 * Refund. ⭐ `refund_type` memisahkan refund sewa/deposit dari refund ride balance.
 */
class RefundTransaction extends Model
{
    use HasFactory;

    protected $table = 'refund_transactions';

    public $timestamps = false;

    protected $fillable = [
        'merchant_id', 'card_id', 'reff_no', 'refund_type', 'amount',
        'prev_balance', 'last_balance', 'reason', 'terminal_id',
        'idempotency_key', 'created_at',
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
}
