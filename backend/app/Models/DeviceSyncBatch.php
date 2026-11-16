<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Factories\HasFactory;
use Illuminate\Database\Eloquent\Model;

/**
 * ⭐ Batch antrean offline dari device.
 *
 * ⭐ UNIQUE (merchant_id, batch_ref) ⇒ idempotensi level batch.
 * `detail` JSONB menyimpan hasil per item.
 */
class DeviceSyncBatch extends Model
{
    use HasFactory;

    protected $table = 'device_sync_batches';

    public $timestamps = false;

    protected $fillable = [
        'merchant_id', 'device_id', 'terminal_id', 'batch_ref',
        'item_count', 'status', 'detail', 'received_at', 'applied_at',
    ];

    protected $casts = [
        'merchant_id' => 'integer',
        'terminal_id' => 'integer',
        'item_count'  => 'integer',
        'detail'      => 'array',
        'received_at' => 'datetime',
        'applied_at'  => 'datetime',
    ];

    public function merchant() { return $this->belongsTo(Merchant::class); }
    public function terminal() { return $this->belongsTo(Terminal::class); }
}
