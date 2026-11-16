<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Factories\HasFactory;
use Illuminate\Database\Eloquent\Model;

/** Transaksi top-up yang SUDAH terkonfirmasi (fase 2). */
class TopupTransaction extends Model
{
    use HasFactory;

    protected $table = 'topup_transactions';

    public $timestamps = false;

    protected $fillable = [
        'merchant_id', 'topup_intent_id', 'card_id', 'approval_code', 'amount',
        'deduct_amount', 'prev_balance', 'last_balance', 'reff_no', 'terminal_id',
        'outlet_id', 'payment_method', 'payment_ref', 'idempotency_key', 'created_at',
    ];

    protected $casts = [
        'merchant_id'     => 'integer',
        'topup_intent_id' => 'integer',
        'card_id'         => 'integer',
        'amount'          => 'integer',
        'deduct_amount'   => 'integer',
        'prev_balance'    => 'integer',
        'last_balance'    => 'integer',
        'terminal_id'     => 'integer',
        'outlet_id'       => 'integer',
        'created_at'      => 'datetime',
    ];

    public function card()  { return $this->belongsTo(Card::class); }
    public function intent(){ return $this->belongsTo(TopupIntent::class, 'topup_intent_id'); }
}
