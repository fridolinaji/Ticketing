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
 *
 * ⭐ F8.3 — Bedanya dengan baris DB:
 *   - `notAfter` bisa berasal dari **payload bertanda tangan** (bukan dari
 *     kolom `licenses.not_after` yang bisa diedit klien).
 *   - `stored` = status dari DB — dipakai **HANYA** sebagai kill switch
 *     (`locked`: kita bisa mengunci klien tanpa izin mereka).
 *   - `trusted` = apakah keadaan ini bertumpu pada grant bertanda tangan yang
 *     valid. `false` ⇒ di production lisensi dianggap tidak valid.
 */
final readonly class LicenseState
{
    public function __construct(
        public ?CarbonImmutable $notAfter,
        public LicenseStatus $stored = LicenseStatus::Active,
        /** ⭐ true = berasal dari grant bertanda tangan yang valid. */
        public bool $trusted = true,
    ) {}

    /**
     * ⭐ Keadaan dari baris DB (jalur legacy).
     *
     * ⚠️ Nilai `not_after` & `status` di sini **RAW dari DB** — tidak diverifikasi.
     *    Hanya boleh dipakai kalau `license.require_signed_grant` = false
     *    (dev/test). Di production, `LicenseGuard` memverifikasi grant dulu.
     */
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

    /**
     * ⭐ Keadaan dari GRANT bertanda tangan yang sudah diverifikasi.
     *
     * @param  array<string,mixed>  $payload  payload hasil `LicenseSigner::verify()`
     */
    public static function fromSignedPayload(array $payload): self
    {
        $raw = $payload['not_after'] ?? null;
        $notAfter = null;
        if (is_string($raw) && trim($raw) !== '') {
            try {
                $notAfter = CarbonImmutable::parse($raw);
            } catch (\Throwable) {
                $notAfter = null;
            }
        }

        // ⭐ Perpetual HANYA sah bila payload menyatakan begitu (not_after null).
        return new self($notAfter, LicenseStatus::Active, true);
    }

    /**
     * ⭐ Keadaan "tidak bisa dibuktikan" — grant hilang atau tanda tangannya
     *   tidak cocok. Di production ini = lisensi tidak valid.
     */
    public static function untrusted(?CarbonImmutable $notAfter = null, LicenseStatus $stored = LicenseStatus::Active): self
    {
        return new self($notAfter, $stored, false);
    }
}
