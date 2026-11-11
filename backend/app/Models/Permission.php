<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsToMany;

class Permission extends Model
{
    /** Tabel ini tidak memiliki created_at/updated_at. */
    public $timestamps = false;
    /** Tabel ini tidak memiliki created_at/updated_at. */
    protected $table = 'permissions';
    protected $fillable = ['merchant_id','code','name','module'];
    public function merchant() { return $this->belongsTo(Merchant::class); }
    public function roles(): BelongsToMany
    {
        return $this->belongsToMany(Role::class, 'role_permissions', 'permission_id', 'role_id');
    }
}
