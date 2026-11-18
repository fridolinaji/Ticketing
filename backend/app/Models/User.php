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

    /**
     * ⭐ Role EFEKTIF user — satu-satunya sumber kebenaran untuk otorisasi.
     *
     * Tabel `users` punya DUA representasi role:
     *   - `role_id`   : foreign key ke tabel `roles`
     *   - `role_name` : kode role pada wire contract (Operator|Finance|Outlet|SuperAdmin)
     *
     * Keduanya WAJIB sepakat. Kalau tidak, resolution-nya GAGAL TERTUTUP (null),
     * TIDAK boleh memilih representation yang lebih longgar — kalau tidak,
     * `role_id` yang menunjuk role berizin akan tetap memberi akses despite
     * `role_name` yang sudah tidak dikenal/diubah.
     *
     * @see hasPermission() dan isSuperAdmin()
     */
    public function effectiveRole(): ?Role
    {
        if ($this->role_id === null) {
            return null;
        }

        $role = $this->role()->first();

        if (! $role) {
            return null;
        }

        // ⭐ Mismatch antara FK dan kode wire -> gagal tertutup.
        if ($this->role_name === null || $this->role_name !== $role->code) {
            return null;
        }

        return $role;
    }

    public function hasPermission(string $code): bool
    {
        $role = $this->effectiveRole();

        if (! $role) {
            return false;
        }

        return $role->permissions()->where('permissions.code', $code)->exists();
    }

    /** ⭐ SuperAdmin ditentukan dari role efektif, bukan dari `role_name` mentah. */
    public function isSuperAdmin(): bool
    {
        return $this->effectiveRole()?->code === 'SuperAdmin';
    }

    /** Halaman tujuan setelah login (perilaku terverifikasi di admin existing). */
    public function landingRoute(): string
    {
        return $this->role?->landing_route ?: '/dashboard';
    }
}
