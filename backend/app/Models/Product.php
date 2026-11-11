<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\SoftDeletes;

/**
 * Produk / wahana.
 * ⭐ `price` & `rental_deposit` = integer minor unit (tidak boleh float).
 */
class Product extends Model
{
    use SoftDeletes;

    protected $table = 'products';

    protected $fillable = [
        'merchant_id', 'category_id', 'code', 'name', 'product_type',
        'price', 'rental_deposit', 'duration_minutes', 'active',
    ];

    protected function casts(): array
    {
        return [
            'price'            => 'integer',
            'rental_deposit'   => 'integer',
            'duration_minutes' => 'integer',
            'active'           => 'boolean',
        ];
    }

    public function category() { return $this->belongsTo(ProductCategory::class, 'category_id'); }
    public function prices()  { return $this->hasMany(ProductPrice::class); }
    public function sectors() { return $this->hasMany(ProductSector::class); }
}
