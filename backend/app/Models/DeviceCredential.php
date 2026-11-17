<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Support\Facades\Hash;

/**
 * Kredensial device per terminal.
 * ⭐ Token disimpan HASH (bcrypt/argon). `debug_token` disimpan apa adanya
 * karena device membutuhkannya saat provisioning & konfirmasi.
 */
class DeviceCredential extends Model
{
    protected $table = 'device_credentials';

    protected $fillable = [
        'merchant_id', 'terminal_id', 'terminal_code',
        'token_hash', 'debug_token', 'sn', 'imei',
        'enable_mdd_card', 'last_seen_at',
        'device_key_ciphertext',
        'device_key_provisioned_at',
    ];

    protected $casts = [
        'enable_mdd_card' => 'boolean',
        'last_seen_at'    => 'datetime',
    ];

    public function terminal() { return $this->belongsTo(Terminal::class); }

    public function verifyToken(?string $token): bool
    {
        if ($token === null || $token === '' || $this->token_hash === null) {
            return false;
        }

        return Hash::check($token, $this->token_hash);
    }

    public static function hashToken(string $token): string
    {
        return Hash::make($token);
    }
}
