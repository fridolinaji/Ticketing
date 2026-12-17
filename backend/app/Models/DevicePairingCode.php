<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Builder;
use Illuminate\Database\Eloquent\Model;

/**
 * ⭐ Kode pairing device (Opsi A — provisioning gerbang sederhana).
 *
 * Plan: `Plan-Provisioning-Gerbang-Sederhana-2026-12-17.md` Fase 1.
 *
 * Satu baris = satu izin provisioning sekali pakai untuk 1 terminal.
 *
 * ⭐ `code_hash` = bcrypt — kode 6 digit tidak boleh disimpan plaintext
 * (1 juta kombinasi ⇒ hash polos bisa di-brute-force).
 *
 * ⭐ `consumed_at` NULL ⇒ belum dipakai. Pairing code **SEKALI PAKAI**.
 */
class DevicePairingCode extends Model
{
    protected $table = 'device_pairing_codes';

    protected $fillable = [
        'merchant_id', 'terminal_id', 'kode_gate', 'code_hash',
        'expires_at', 'consumed_at', 'consumed_by_sn', 'created_by',
    ];

    protected $casts = [
        'expires_at'  => 'datetime',
        'consumed_at' => 'datetime',
    ];

    /**
     * ⭐ Pairing code yang masih bisa dipakai: belum consumed & belum kedaluwarsa.
     */
    public function scopeActive(Builder $query): Builder
    {
        return $query
            ->whereNull('consumed_at')
            ->where('expires_at', '>', now());
    }

    public function terminal()
    {
        return $this->belongsTo(Terminal::class);
    }

    public function merchant()
    {
        return $this->belongsTo(Merchant::class);
    }

    public function isUsable(): bool
    {
        return $this->consumed_at === null && $this->expires_at !== null
            && $this->expires_at->isFuture();
    }
}
