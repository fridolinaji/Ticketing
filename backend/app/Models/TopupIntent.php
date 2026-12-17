<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Factories\HasFactory;
use Illuminate\Database\Eloquent\Model;

/**
 * Intent top-up (fase 1).
 *
 * ⭐ `approval_code` adalah kunci 2 fase: top-up TIDAK PERNAH dikreditkan
 *   ke kartu tanpa fase confirm dari server.
 */
class TopupIntent extends Model
{
    use HasFactory;

    protected $table = 'topup_intents';

    public $timestamps = false;

    protected $fillable = [
        'merchant_id', 'card_id', 'card_number', 'approval_code', 'amount',
        'prev_balance', 'kode_gate', 'terminal_id', 'outlet_id', 'status',
        'expires_at', 'created_at',
    ];

    protected $casts = [
        'merchant_id'  => 'integer',
        'card_id'      => 'integer',
        'amount'       => 'integer',
        'prev_balance' => 'integer',
        'kode_gate'    => 'integer',
        'terminal_id'  => 'integer',
        'outlet_id'    => 'integer',
        'expires_at'   => 'datetime',
        'created_at'   => 'datetime',
    ];

    public function card()     { return $this->belongsTo(Card::class); }
    public function merchant() { return $this->belongsTo(Merchant::class); }

    public function isUsable(): bool
    {
        return $this->status === 'approved' && $this->expires_at?->isFuture() === true;
    }
}
