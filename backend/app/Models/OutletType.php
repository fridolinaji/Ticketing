<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class OutletType extends Model
{
    /** Tabel ini tidak memiliki created_at/updated_at. */
    public $timestamps = false;
    /** Tabel ini tidak memiliki created_at/updated_at. */
    protected $table = 'outlet_types';
    protected $fillable = ['merchant_id','code','name'];
    public function outlets() { return $this->hasMany(Outlet::class); }
}
