<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

/**
 * ⭐ F5.2 — Aktivasi perangkat terhadap sebuah lisensi.
 *
 * Satu baris = satu perangkat yang teraktivasi untuk lisensi tertentu.
 * UNIQUE (license_id, device_id) → perangkat tidak bisa teraktivasi dua kali
 * pada lisensi yang sama.
 *
 * ⭐ `device_secret` = token acak per perangkat (dipakai heartbeat).
 *   Disimpan apa adanya (bukan hash) karena dipakai sebagai bearer token per
 *   perangkat; nilainya dikembalikan hanya sekali saat aktivasi.
 */
class LicenseActivation extends Model
{
    /** Tabel ini tidak memiliki created_at/updated_at. */
    public $timestamps = false;

    protected $table = 'license_activations';

    protected $fillable = [
        'license_id', 'terminal_id', 'device_id', 'imei', 'hw_fingerprint',
        'activated_at', 'last_seen_at', 'revoked_at', 'device_secret',
    ];

    protected function casts(): array
    {
        return [
            'activated_at' => 'datetime',
            'last_seen_at' => 'datetime',
            'revoked_at'   => 'datetime',
        ];
    }

    public function license(): BelongsTo
    {
        return $this->belongsTo(License::class);
    }

    public function terminal(): BelongsTo
    {
        return $this->belongsTo(Terminal::class);
    }

    /**true bila aktivasi masih berlaku (belum dicabut). */
    public function isActive(): bool
    {
        return $this->revoked_at === null;
    }
}
