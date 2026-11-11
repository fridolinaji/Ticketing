<?php

namespace App\Services\License;

use App\Models\License;
use Carbon\CarbonImmutable;

/**
 * Penjaga lisensi — SATU-SATUNYA sumber kebenaran status lisensi.
 *
 * Aturan:
 *  - `not_after` NULL           -> PERPETUAL
 *  - now > not_after            -> EXPIRED (read/export boleh, write tidak)
 *  - now > not_after - 3 hari   -> WARNING (semua fitur tetap jalan)
 *  - selain itu                 -> ACTIVE
 *  - status tersimpan `locked`  -> tetap LOCKED (kunci eksplisit tidak dibuka otomatis waktu)
 *
 * Durasi bulanan, TANPA kuota transaksi.
 */
class LicenseGuard
{
    /** Jumlah hari sebelum berakhir agar status menjadi WARNING. */
    public const WARNING_DAYS = 3;

    public function status(License|LicenseState $license, ?CarbonImmutable $now = null): LicenseStatus
    {
        $state = $license instanceof License ? LicenseState::fromModel($license) : $license;
        $now ??= CarbonImmutable::now();

        // Kunci eksplisit menang — tidak dibuka otomatis oleh waktu.
        if ($state->stored === LicenseStatus::Locked) {
            return LicenseStatus::Locked;
        }

        if ($state->notAfter === null) {
            return LicenseStatus::Perpetual;
        }

        if ($now->greaterThan($state->notAfter)) {
            return LicenseStatus::Expired;
        }

        // Batas bawah inklusif: tepat H-3 sudah WARNING (keputusan Aji: "H-3 sampai periode berakhir").
        if ($now->greaterThanOrEqualTo($state->notAfter->subDays(self::WARNING_DAYS))) {
            return LicenseStatus::Warning;
        }

        return LicenseStatus::Active;
    }

    /** true bila operasi tulis (top-up, transaksi, redeem, konfigurasi) boleh. */
    public function allowsWrite(License|LicenseState $license, ?CarbonImmutable $now = null): bool
    {
        return $this->status($license, $now)->allowsWrite();
    }

    /** true bila baca/export boleh — selalu true. */
    public function allowsRead(License|LicenseState $license, ?CarbonImmutable $now = null): bool
    {
        return $this->status($license, $now)->allowsRead();
    }

    /** Lempar exception bila operasi tulis tidak diizinkan. */
    public function assertCanWrite(License|LicenseState $license, ?CarbonImmutable $now = null): void
    {
        $status = $this->status($license, $now);
        if (! $status->allowsWrite()) {
            throw new LicenseLockedException($status, match ($status) {
                LicenseStatus::Expired => 'Lisensi kedaluwarsa. Transaksi dan top-up dinonaktifkan.',
                LicenseStatus::Locked  => 'Lisensi terkunci. Transaksi dan top-up dinonaktifkan.',
                default                => 'Lisensi tidak mengizinkan operasi tulis.',
            });
        }
    }

    /** Sisa hari lisensi; null untuk perpetual, negatif bila sudah habis. */
    public function remainingDays(License|LicenseState $license, ?CarbonImmutable $now = null): ?int
    {
        $state = $license instanceof License ? LicenseState::fromModel($license) : $license;
        if ($state->notAfter === null) {
            return null;
        }
        $now ??= CarbonImmutable::now();
        return (int) $now->diffInDays($state->notAfter, false);
    }
}
