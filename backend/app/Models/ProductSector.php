<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

/**
 * ⭐ Sesi/kapasitas wahana di sistem existing:
 * satu produk pada satu kode_gate dengan quota_number.
 * Dipasangkan dengan `gate_sectors` (terminal mana yang punya akses + kuota).
 */
class ProductSector extends Model
{
    protected $table = 'product_sectors';

    protected $fillable = [
        'merchant_id', 'product_id', 'kode_gate', 'quota_number',
        'sector_name', 'active',
    ];

    protected $casts = [
        'kode_gate'     => 'integer',
        'quota_number'  => 'integer',
        'active'        => 'boolean',
    ];

    public function product() { return $this->belongsTo(Product::class); }
    public function gates()   { return $this->hasMany(GateSector::class, 'product_sector_id'); }
}
