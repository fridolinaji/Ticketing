<?php

namespace App\Services\License;

/**
 * Status lisensi. NILAI HARUS PERSIS dengan CHECK constraint di tabel `licenses`:
 * active | warning | locked | perpetual | expired
 *
 * Semantik (keputusan Aji, Sesi 9 & 24):
 * - ACTIVE    : semua fitur, tanpa batas transaksi
 * - WARNING  : H-3 s/d periode berakhir, fitur tetap jalan
 * - LOCKED   : write/top-up/transaksi/konfigurasi/login operasional DITOLAK;
 *               read & export tetap tersedia; saldo residual kartu dihormati
 * - PERPETUAL: not_after NULL, tanpa batas waktu
 * - EXPIRED  : periode habis (diturunkan dari not_after)
 */
enum LicenseStatus: string
{
    case Active    = 'active';
    case Warning   = 'warning';
    case Locked    = 'locked';
    case Perpetual = 'perpetual';
    case Expired   = 'expired';

    /** Status ini masih mengizinkan seluruh operasi tulis. */
    public function allowsWrite(): bool
    {
        return in_array($this, [self::Active, self::Warning, self::Perpetual], true);
    }

    /** Baca & export selalu boleh, apa pun statusnya. */
    public function allowsRead(): bool
    {
        return true;
    }

    /** Label untuk UI (Indonesia). */
    public function label(): string
    {
        return match ($this) {
            self::Active    => 'Aktif',
            self::Warning   => 'Peringatan',
            self::Locked    => 'Terkunci',
            self::Perpetual => 'Perpetual',
            self::Expired   => 'Kedaluwarsa',
        };
    }
}
