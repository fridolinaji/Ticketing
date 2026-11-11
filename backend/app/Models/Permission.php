<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class Permission extends Model
{
    /** Tabel ini tidak memiliki created_at/updated_at. */
    public $timestamps = false;
    /** Tabel ini tidak memiliki created_at/updated_at. */
    protected $table = 'permissions';
    protected $fillable = ['merchant_id','code','name','module'];
    public function merchant() { return $this->belongsTo(Merchant::class); }
}
