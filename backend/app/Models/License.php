<?php

namespace App\Models;

use App\Services\License\LicenseStatus;
use Illuminate\Database\Eloquent\Model;

/**
 * Lisensi durasi bulanan (TANPA kuota transaksi).
 * - `not_after` NULL = PERPETUAL
 * - `period` = kode periode (mis. 'monthly')
 */
class License extends Model
{
    /** Tabel ini tidak memiliki created_at/updated_at. */
    public $timestamps = false;
    /** Tabel ini tidak memiliki created_at/updated_at. */
    protected $table = 'licenses';
    protected $fillable = ['merchant_id','period','starts_at','not_after','status','token','token_expires_at','issued_at','revoked_at'];
    protected function casts(): array {
        return [
            'starts_at'        => 'datetime',
            'not_after'        => 'datetime',
            'token_expires_at' => 'datetime',
            'issued_at'        => 'datetime',
            'revoked_at'       => 'datetime',
            'status'           => LicenseStatus::class,
        ];
    }
    public function merchant() { return $this->belongsTo(Merchant::class); }
}
