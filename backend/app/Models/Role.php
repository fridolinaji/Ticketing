<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsToMany;

/**
 * Role. `landing_route` = halaman tujuan setelah login (perilaku terverifikasi di admin existing).
 * `code` untuk role_name pada wire contract: Operator | Finance | Outlet | SuperAdmin.
 */
class Role extends Model
{
    /** Tabel punya created_at saja (tanpa updated_at). */
    public const UPDATED_AT = null;
    /** Tabel ini tidak memiliki created_at/updated_at. */
    protected $table = 'roles';
    protected $fillable = ['merchant_id','code','name','landing_route','is_system'];
    protected function casts(): array { return ['is_system' => 'boolean']; }
    public function merchant() { return $this->belongsTo(Merchant::class); }
    public function users() { return $this->hasMany(User::class); }
    public function permissions(): BelongsToMany
    {
        return $this->belongsToMany(Permission::class, 'role_permissions', 'role_id', 'permission_id');
    }
}
