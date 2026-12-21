<?php

namespace App\Console\Commands;

use App\Models\License;
use App\Models\Merchant;
use App\Services\License\LicenseGuard;
use App\Services\License\LicenseStatus;
use Illuminate\Console\Command;

/**
 * ⭐ F8.3 — `license:status` (dipakai deploy script verify + panduan).
 *
 * ⭐ Menampilkan status lisensi REAL — dihitung dari grant bertanda tangan
 *   (payload), bukan dari kolom `status` / `not_after` mentah di DB.
 *   Ini penting: di server lokal milik klien, kolom DB bisa diedit langsung.
 */
class LicenseStatusCommand extends Command
{
    protected $signature = 'license:status
        {--merchant= : ID merchant (default: merchant dengan lisensi pertama)}';

    protected $description = 'Tampilkan status lisensi aktif (dihitung dari grant bertanda tangan)';

    public function handle(LicenseGuard $guard): int
    {
        $merchantId = (int) ($this->option('merchant') ?: 0);

        $query = License::query()->orderByDesc('id');
        if ($merchantId > 0) {
            $query->where('merchant_id', $merchantId);
        }

        /** @var License|null $license */
        $license = $query->first();

        if ($license === null) {
            $this->error('tidak ada lisensi untuk merchant ini.');
            $this->line('  Jalankan: php artisan license:redeem <KODE>');

            return self::FAILURE;
        }

        $status  = $guard->status($license);
        $days    = $guard->remainingDays($license);
        $notAfter = $license->not_after;

        $merchant = Merchant::query()->find($license->merchant_id);
        $merchantName = $merchant?->name ?? '(tidak-known)';

        $this->line('Status lisensi');
        $this->line('  merchant    : #'.$license->merchant_id.' ('.$merchantName.')');
        $this->line('  status      : '.$status->value.' — '.$status->label());

        if ($notAfter !== null) {
            $periode = 'berlaku s/d '.$notAfter->toIso8601String();
            if ($days !== null) {
                $periode .= ' ('.$days.' hari lagi)';
            }
        } else {
            $periode = 'berlaku tanpa batas waktu (perpetual)';
        }
        $this->line('  periode     : '.$periode);

        $this->line('  boleh tulis : '.($status->allowsWrite() ? 'ya' : 'tidak'));
        $this->line('  boleh baca  : '.($status->allowsRead() ? 'ya' : 'tidak'));

        $this->line('  key id      : '.($license->grant_key_id ?: '(tidak ada)'));
        $this->line('  grant       : '.(is_string($license->grant_code) && $license->grant_code !== ''
            ? 'terverifikasi dari file public key'
            : 'tidak ada (lisensi tidak bisa dibuktikan)'));

        if ($status === LicenseStatus::Expired) {
            $this->warn('Lisensi kedaluwarsa — top-up & transaksi DITOLAK (HTTP 403).');
        } elseif ($status === LicenseStatus::Invalid) {
            $this->warn('Grant tidak valid / belum diaktivasi — hubungi vendor untuk kode aktivasi.');
        } elseif ($status === LicenseStatus::Locked) {
            $this->warn('Lisensi terkunci (kill switch vendor).');
        }

        return self::SUCCESS;
    }
}
