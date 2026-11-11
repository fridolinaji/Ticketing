<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Factories\HasFactory;
use Illuminate\Foundation\Auth\User as Authenticatable;
use Illuminate\Notifications\Notifiable;

/**
 * Model User mengikuti skema yang sudah di-ACC (tabel `users`):
 * - `username` (bukan `name`), `password_hash` (bukan `password`)
 * - `merchant_id` wajib; `outlet_id` opsional; `role_id`/`role_name` untuk RBAC
 * - `user_type`: admin | merchant_user | pos_user | outlet_user
 */
class User extends Authenticatable
{
    use HasFactory, Notifiable;

    protected $table = 'users';

    protected $fillable = [
        'merchant_id', 'outlet_id', 'user_type', 'username', 'email',
        'full_name', 'address', 'phone', 'role_id', 'role_name', 'is_active',
    ];

    /** Password disimpan sebagai hash bcrypt/argon — TIDAK pernah plaintext. */
    protected $hidden = ['password_hash'];

    protected function casts(): array
    {
        return [
            'password_hash' => 'hashed',
            'is_active'     => 'boolean',
            'last_login_at' => 'datetime',
            'created_at'    => 'datetime',
            'updated_at'    => 'datetime',
            'deleted_at'    => 'datetime',
        ];
    }

    // Auth framework tetap memakai kolom `password`
    public function getAuthPassword(): string
    {
        return $this->password_hash;
    }

    public function setPasswordAttribute(string $value): void
    {
        $this->attributes['password_hash'] = $value;
    }

    public function merchant()
    {
        return $this->belongsTo(Merchant::class);
    }

    public function outlet()
    {
        return $this->belongsTo(Outlet::class);
    }

    public function role()
    {
        return $this->belongsTo(Role::class);
    }
}
