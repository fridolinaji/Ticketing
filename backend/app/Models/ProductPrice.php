<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

/**
 * Harga produk per periode (effective_from / effective_to).
 * ⭐ Harga = integer minor unit.
 */
class ProductPrice extends Model
{
    protected $table = 'product_prices';

    public $timestamps = false;

    protected $fillable = [
        'merchant_id', 'product_id', 'price_type', 'price',
        'effective_from', 'effective_to',
    ];

    protected function casts(): array
    {
        return [
            'price'          => 'integer',
            'effective_from' => 'date',
            'effective_to'   => 'date',
        ];
    }

    public function product() { return $this->belongsTo(Product::class); }
}
