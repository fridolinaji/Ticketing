<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

/**
 * ⭐ F5.2 — Event lisensi (jejak audit).
 *
 * Tabel `license_events` hanya punya `created_at` (TIDAK ada `updated_at`),
 * jadi timestamps dimatikan dan `created_at` diisi manual oleh writer.
 */
class LicenseEvent extends Model
{
    /** Tabel ini hanya punya created_at (tidak ada updated_at). */
    public $timestamps = false;

    protected $table = 'license_events';

    protected $fillable = ['license_id', 'merchant_id', 'event_type', 'source', 'detail', 'created_at'];

    protected function casts(): array
    {
        return [
            'detail'     => 'array',
            'created_at' => 'datetime',
        ];
    }

    public function license(): BelongsTo
    {
        return $this->belongsTo(License::class);
    }

    public function merchant(): BelongsTo
    {
        return $this->belongsTo(Merchant::class);
    }
}
