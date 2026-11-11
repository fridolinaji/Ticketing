<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\SoftDeletes;

/**
 * Terminal = device gate / pos / edc / kiosk.
 * ⭐ Kolom NYATA di skema: terminal_code, bank_code, bank_mid, bank_tid, online, active.
 */
class Terminal extends Model
{
    use SoftDeletes;

    protected $table = 'terminals';

    protected $fillable = [
        'merchant_id', 'outlet_id', 'terminal_type_id', 'terminal_code',
        'name', 'bank_code', 'bank_mid', 'bank_tid', 'online', 'active',
    ];

    protected function casts(): array
    {
        return [
            'online' => 'boolean',
            'active' => 'boolean',
        ];
    }

    public function merchant()     { return $this->belongsTo(Merchant::class); }
    public function outlet()       { return $this->belongsTo(Outlet::class); }
    public function terminalType() { return $this->belongsTo(TerminalType::class); }
    public function credentials()  { return $this->hasMany(DeviceCredential::class); }
    public function gateSectors()  { return $this->hasMany(GateSector::class); }
}
