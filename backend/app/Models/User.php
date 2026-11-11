<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Factories\HasFactory;
use Illuminate\Database\Eloquent\Relations\BelongsToMany;
use Illuminate\Database\Eloquent\SoftDeletes;
use Illuminate\Foundation\Auth\User as Authenticatable;
use Illuminate\Notifications\Notifiable;

/**
 * User. Login memakai `username` (bukan email) — sesuai wire contract existing.
 * Password disimpan di `password_hash` (bcrypt/argon), TIDAK pernah plaintext.
 */
class User extends Authenticatable
{
    use HasFactory, Notifiable, SoftDeletes;

    protected $table = 'users';
    protected $fillable = ['merchant_id','outlet_id','user_type','username','email','password_hash',
                           'full_name','address','phone','role_id','role_name','is_active','last_login_at'];
    protected $hidden = ['password_hash'];

    protected function casts(): array
    {
        return [
            'password_hash' => 'hashed',
            'is_active'     => 'boolean',
            'last_login_at' => 'datetime',
        ];
    }

    /**
     * ⭐ Kolom password di skema = `password_hash` (bukan `password` default Laravel).
     * Tanpa override ini, EloquentUserProvider membandingkan hash dengan null
     * dan setiap login selalu gagal.
     */
    public function getAuthPasswordName(): string
    {
        return 'password_hash';
    }

    public function merchant() { return $this->belongsTo(Merchant::class); }
    public function outlet() { return $this->belongsTo(Outlet::class); }
    public function role() { return $this->belongsTo(Role::class); }

    /** Outlet tambahan yang boleh diakses user ini. */
    public function outlets(): BelongsToMany
    {
        return $this->belongsToMany(Outlet::class, 'user_outlets', 'user_id', 'outlet_id');
    }

    /** Permission milik role user ini. */
    public function permissions(): BelongsToMany
    {
        return $this->belongsToMany(Permission::class, 'role_permissions', 'role_id', 'permission_id', 'role_id', 'id');
    }

    public function hasPermission(string $code): bool
    {
        return $this->permissions()->where('permissions.code', $code)->exists();
    }

    /** Halaman tujuan setelah login (perilaku terverifikasi di admin existing). */
    public function landingRoute(): string
    {
        return $this->role?->landing_route ?: '/dashboard';
    }
}
