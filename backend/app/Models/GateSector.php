<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

/** Mapping terminal (gerbang) ke product_sector + kuota yang diizinkan. */
class GateSector extends Model
{
    protected $table = 'gate_sectors';

    // ⭐ Tabel `gate_sectors` hanya punya created_at (tanpa updated_at).
    public $timestamps = false;

    protected $fillable = ['merchant_id', 'terminal_id', 'product_sector_id', 'quota_number'];

    protected $casts = ['quota_number' => 'integer'];

    public function terminal()      { return $this->belongsTo(Terminal::class); }
    public function productSector() { return $this->belongsTo(ProductSector::class, 'product_sector_id'); }
}
