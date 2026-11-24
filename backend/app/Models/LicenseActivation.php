<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Casts\Attribute;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Support\Facades\Crypt;

/**
 * ⭐ F5.2 — Aktivasi perangkat terhadap sebuah lisensi.
 *
 * Satu baris = satu perangkat yang teraktivasi untuk lisensi tertentu.
 * UNIQUE (license_id, device_id) → perangkat tidak bisa teraktivasi dua kali
 * pada lisensi yang sama.
 *
 * ⭐ `device_secret` = token acak per perangkat (dipakai heartbeat).
 *   **TIDAK** disimpan sebagai hash karena dipakai sebagai bearer token per
 *   perangkat (server harus bisa membandingkannya) ⇒ harus bisa dibaca
 *   ulang ⇒ disimpan **terenkripsi** (AES-256-GCM, kunci APP_KEY).
 *
 * ⭐ P0-6 — Audit keamanan: semula disimpan **plaintext** di database ⇒
 *  jika DB bocor, seluruh secret perangkat bocor. Sekarang terenkripsi
 *   saat ditulis; baris lama (plaintext) tetap terbaca & di-migrate naik
 *   otomatis saat dibaca (backward compatible, tanpa downtime).
 */
class LicenseActivation extends Model
{
    /** Tabel ini tidak memiliki created_at/updated_at. */
    public $timestamps = false;

    protected $table = 'license_activations';

    protected $fillable = [
        'license_id', 'terminal_id', 'device_id', 'imei', 'hw_fingerprint',
        'activated_at', 'last_seen_at', 'revoked_at', 'device_secret',
    ];

    protected function casts(): array
    {
        return [
            'activated_at' => 'datetime',
            'last_seen_at' => 'datetime',
            'revoked_at'   => 'datetime',
        ];
    }

    /**
     * ⭐ P0-6 — `device_secret` dienkripsi saat ditulis, didekripsi saat dibaca.
     *
     * Prefix `enc:v1:` menandai nilai terenkripsi ⇒ baris lama yang masih
     * plaintext tetap terbaca (fallback), lalu otomatis ditulis ulang dalam
     * bentuk terenkripsi pada pembaruan berikutnya.
     */
    protected function deviceSecret(): Attribute
    {
        return Attribute::make(
            get: function (?string $value): ?string {
                if ($value === null || $value === '') {
                    return $value;
                }

                if (str_starts_with($value, self::SECRET_PREFIX)) {
                    try {
                        return Crypt::decryptString(substr($value, strlen(self::SECRET_PREFIX)));
                    } catch (\Throwable) {
                        return null;
                    }
                }

                // ⭐ Baris lama (plaintext) — tetap dikembalikan apa adanya.
                return $value;
            },
            set: function (?string $value): ?string {
                if ($value === null || $value === '') {
                    return $value;
                }

                if (str_starts_with($value, self::SECRET_PREFIX)) {
                    return $value;
                }

                return self::SECRET_PREFIX.Crypt::encryptString($value);
            },
        );
    }

    /** Prefix penanda nilai terenkripsi. */
    public const SECRET_PREFIX = 'enc:v1:';

    /** True bila nilai tersimpan dalam bentuk terenkripsi. */
    public function deviceSecretIsEncrypted(): bool
    {
        return str_starts_with((string) $this->getRawOriginal('device_secret'), self::SECRET_PREFIX);
    }

    public function license(): BelongsTo
    {
        return $this->belongsTo(License::class);
    }

    public function terminal(): BelongsTo
    {
        return $this->belongsTo(Terminal::class);
    }

    /**true bila aktivasi masih berlaku (belum dicabut). */
    public function isActive(): bool
    {
        return $this->revoked_at === null;
    }
}
