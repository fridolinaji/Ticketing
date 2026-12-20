<?php

namespace App\Console\Commands;

use App\Models\Merchant;
use App\Services\License\ManualCodeProvider;
use App\Services\License\LicenseStatus;
use Illuminate\Console\Command;
use Throwable;

/**
 * ⭐ F8.3 — Redeem kode aktivasi lisensi (SISI SERVER KLIEN).
 *
 * Dipakai oleh `deploy/scripts/07-license-activate.sh`.
 *
 * ⭐ Sama persis dengan tombol "Redeem kode" di panel admin
 *   (`/admin/license`) — memanggil `ManualCodeProvider::redeem()` yang sama.
 *
 * ⭐ Command ini TIDAK butuh session admin web & TIDAK butuh HTTP —
 *   penting untuk setup awal server (belum ada admin yang login).
 */
class LicenseRedeemCommand extends Command
{
    protected $signature = 'license:redeem
        {code : Kode aktivasi (LIC1.<payload>.<signature>)}
        {--merchant= : ID merchant (default: merchant pertama)}';

    protected $description = 'Redeem kode aktivasi lisensi (kode dari vendor)';

    public function handle(ManualCodeProvider $codes): int
    {
        $code = trim((string) $this->argument('code'));

        if (! str_starts_with($code, 'LIC1.')) {
            $this->error('Format kode tidak dikenal (harus diawali "LIC1.").');

            return self::FAILURE;
        }

        $merchantId = (int) ($this->option('merchant') ?: 0);
        if ($merchantId <= 0) {
            $merchant = Merchant::query()->orderBy('id')->first();
            if ($merchant === null) {
                $this->error('Belum ada merchant. Jalankan seed data referensi lebih dulu.');

                return self::FAILURE;
            }
            $merchantId = (int) $merchant->id;
        }

        try {
            $result = $codes->redeem(code: $code, merchantId: $merchantId);
        } catch (Throwable $e) {
            $this->error('Redeem gagal: '.$e->getMessage());

            return self::FAILURE;
        }

        /** @var \App\Models\License $license */
        $license = $result['license'];
        $notAfter = $license->not_after?->toIso8601String() ?? 'tidak ada (perpetual)';

        $this->info('Lisensi berhasil diaktivasi.');
        $this->line('  Merchant : #'.$merchantId);
        $this->line('  Periode  : '.$license->period);
        $this->line('  Berlaku  : '.$notAfter);
        $this->line('  Status   : '.$license->status->value);

        if ($license->status === LicenseStatus::Expired) {
            $this->warn('Perhatian: lisensi ini sudah kedaluwarsa — top-up & transaksi tetap diblokir.');
        }

        return self::SUCCESS;
    }
}
