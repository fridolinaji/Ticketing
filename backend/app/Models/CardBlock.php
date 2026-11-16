<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Factories\HasFactory;
use Illuminate\Database\Eloquent\Model;

/**
 * Daftar kartu yang diblokir. ⭐ `unblocked_at` NULL = masih diblokir.
 */
class CardBlock extends Model
{
    use HasFactory;

    protected $table = 'card_blocks';

    public $timestamps = false;

    protected $fillable = [
        'merchant_id', 'card_id', 'card_uid', 'reason', 'blocked_at', 'unblocked_at',
    ];

    protected $casts = [
        'merchant_id' => 'integer',
        'card_id'     => 'integer',
        'blocked_at'  => 'datetime',
        'unblocked_at'=> 'datetime',
    ];

    public function card() { return $this->belongsTo(Card::class); }
}
