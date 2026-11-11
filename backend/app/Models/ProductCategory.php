<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

/**
 * Kategori produk/wahana.
 * ⭐ Tabel `product_categories` hanya punya id, merchant_id, code, name, sort_order
 *   -> tidak ada created_at/updated_at/deleted_at.
 */
class ProductCategory extends Model
{
    protected $table = 'product_categories';

    public $timestamps = false;

    protected $fillable = ['merchant_id', 'code', 'name', 'sort_order'];

    protected function casts(): array
    {
        return ['sort_order' => 'integer'];
    }

    public function products() { return $this->hasMany(Product::class, 'category_id'); }
}
