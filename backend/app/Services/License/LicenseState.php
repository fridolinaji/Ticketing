<?php

namespace App\Services\License;

use App\Models\License;
use Carbon\CarbonImmutable;
use DateTimeInterface;

/**
 * Keadaan lisensi sebagai nilai murni (tidak bergantung Eloquent/DB).
 *
 * Dipisah dari model supaya aturan lisensi bisa diuji tanpa database —
 * LicenseGuard adalah inti bisnis yang harus terisolasi.
 */
final readonly class LicenseState
{
    public function __construct(
        public ?CarbonImmutable $notAfter,
        public LicenseStatus $stored = LicenseStatus::Active,
    ) {}

    public static function fromModel(License $license): self
    {
        $notAfter = $license->not_after;
        $notAfter = $notAfter instanceof DateTimeInterface
            ? CarbonImmutable::instance($notAfter)
            : null;

        $stored = $license->status;
        if (! $stored instanceof LicenseStatus) {
            $stored = LicenseStatus::tryFrom((string) $stored) ?? LicenseStatus::Active;
        }

        return new self($notAfter, $stored);
    }
}
