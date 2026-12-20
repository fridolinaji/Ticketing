<?php

namespace App\Services\License;

/**
 * Status lisensi. NILAI HARUS PERSIS dengan CHECK constraint di tabel `licenses`:
 * active | warning | locked | perpetual | expired
 *
 * ⭐ F8.3 — `Invalid` sengaja TIDAK ada di CHECK constraint: status ini
 *   **dihitung di runtime**, tidak pernah disimpan di DB. Artinya: tidak ada
 *   baris DB bertuliskan 'invalid' ⇒ klien tidak bisa memaksakan status ini
 *   lewat SQL.
 *
 * Semantik (keputusan Aji, Sesi 9 & 24):
 * - ACTIVE    : semua fitur, tanpa batas transaksi
 * - WARNING  : H-3 s/d periode berakhir, fitur tetap jalan
 * - LOCKED   : write/top-up/transaksi/konfigurasi/login operasional DITOLAK;
 *               read & export tetap tersedia; saldo residual kartu dihormati
 * - PERPETUAL: not_after NULL, tanpa batas waktu
 * - EXPIRED  : periode habis (diturunkan dari not_after)
 * - INVALID  : F8.3 — tidak ada grant bertanda tangan yang valid (lisensi
 *               belum diaktivasi, atau grant dirusak/diubah di DB)
 */
enum LicenseStatus: string
{
    case Active    = 'active';
    case Warning   = 'warning';
    case Locked    = 'locked';
    case Perpetual = 'perpetual';
    case Expired   = 'expired';
    case Invalid   = 'invalid';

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
            self::Invalid   => 'Tidak Valid',
        };
    }
}
