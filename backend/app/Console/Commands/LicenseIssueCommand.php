<?php

namespace App\Console\Commands;

use App\Models\License;
use App\Services\License\LicenseEventWriter;
use App\Services\License\LicenseSigner;
use App\Services\License\LicenseStatus;
use Carbon\CarbonImmutable;
use Illuminate\Console\Command;
use Illuminate\Support\Str;
use RuntimeException;

/**
 * ⭐ F5.7 — CLI penerbit lisensi (SISI VENDOR / KAMI).
 *
 * Perintah:
 *   php artisan license:issue --merchant=1 --months=1 [--device=gate-01]
 *
 * ⭐ Peran: perintah ini HANYA dijalankan di mesin PENERBIT (kami), yang
 * memegang private key. Server klien TIDAK BOLEH punya private key — kalau
 * ada, klien bisa menerbitkan lisensi sendiri tanpa bayar dan nilai
 * komersial lisensi hilang.
 *
 * Yang dilakukan:
 *  1. Terbitkan kode aktivasi bertanda tangan (RSA-SHA256) berisi
 *     merchant_id, period, starts_at, not_after.
 *  2. Catat lisensi di tabel `licenses` (status `active`).
 *  3. Catat event `issued` (source `vendor`).
 *  4. Cetak kode ke stdout supaya bisa disalin ke kanal resmi ke klien.
 *
 * ⭐ Perintah ini TIDAK aman dijalankan di server klien: `private key` hanya
 * ada di mesin penerbit. Kalau private key tidak dikonfigurasi, perintah
 * berhenti dengan pesan jelas + exit code non-zero (BUKAN trace exception).
 */
class LicenseIssueCommand extends Command
{
    protected $signature = 'license:issue
        {--merchant= : ID merchant pemilik lisensi (wajib)}
        {--months=1 : Durasi lisensi dalam bulan (default 1)}
        {--device= : Device ID yang langsung diaktivasi (opsional)}';

    protected $description = 'Terbitkan lisensi + kode aktivasi (SISI VENDOR / mesin penerbit)';

    public function __construct(
        private readonly LicenseSigner $signer,
        private readonly LicenseEventWriter $events,
    ) {
        parent::__construct();
    }

    public function handle(): int
    {
        $merchantId = (int) $this->option('merchant');
        $months = (int) $this->option('months');
        $deviceId = $this->option('device');

        if ($merchantId <= 0) {
            $this->error('Opsi --merchant wajib diisi dengan ID merchant yang valid.');

            return self::FAILURE;
        }

        if ($months < 1 || $months > 120) {
            $this->error('Opsi --months harus antara 1 dan 120.');

            return self::FAILURE;
        }

        $merchant = \App\Models\Merchant::find($merchantId);
        if ($merchant === null) {
            $this->error("Merchant {$merchantId} tidak ditemukan.");

            return self::FAILURE;
        }

        // ⭐ Private key WAJIB ada di mesin penerbit. Tidak ada -> berhenti
        //   dengan pesan jelas, tanpa trace exception.
        $keyPath = config('license.issuer_private_key_path');
        if (! is_string($keyPath) || $keyPath === '' || ! is_file($keyPath)) {
            $this->error('Private key penerbit tidak dikonfigurasi di server ini (license.issuer_private_key_path).');
            $this->error('Kode lisensi hanya bisa diterbitkan dari mesin penerbit.');

            return self::FAILURE;
        }

        $startsAt = CarbonImmutable::now()->startOfDay();
        $notAfter = $startsAt->addMonths($months)->endOfDay();
        $period = $startsAt->format('Y-m');

        $payload = [
            'v'           => 1,
            'merchant_id' => $merchant->id,
            'period'      => $period,
            'starts_at'   => $startsAt->toIso8601String(),
            'not_after'   => $notAfter->toIso8601String(),
            'issued_at'   => CarbonImmutable::now()->toIso8601String(),
            'code_id'     => 'c'.Str::lower(Str::random(12)),
        ];

        try {
            $code = $this->signer->sign($payload);
        } catch (RuntimeException $e) {
            // ⭐ Kegagalan penerbitan -> pesan jelas + exit non-zero.
            $this->error('Gagal menerbitkan kode lisensi: '.$e->getMessage());

            return self::FAILURE;
        }

        // ☐ Catat lisensi (upsert per merchant + periode).
        $license = License::updateOrCreate(
            ['merchant_id' => $merchant->id, 'period' => $period],
            [
                'starts_at'        => $startsAt,
                'not_after'        => $notAfter,
                'status'           => LicenseStatus::Active,
                'token'            => hash('sha256', Str::random(64)),
                'token_expires_at' => $notAfter,
                'issued_at'        => CarbonImmutable::now(),
            ],
        );

        // ☐ Aktifkan perangkat bila diminta.
        if (is_string($deviceId) && $deviceId !== '') {
            \App\Models\LicenseActivation::updateOrCreate(
                ['license_id' => $license->id, 'device_id' => $deviceId],
                [
                    'activated_at'  => CarbonImmutable::now(),
                    'last_seen_at'  => CarbonImmutable::now(),
                    'device_secret' => bin2hex(random_bytes(32)),
                ],
            );
        }

        // ☐ Catat event `issued`.
        $this->events->record(
            licenseId: $license->id,
            merchantId: $merchant->id,
            eventType: 'issued',
            source: 'vendor',
            detail: array_filter([
                'period'    => $period,
                'months'    => $months,
                'device_id' => $deviceId ?: null,
                'code_id'   => $payload['code_id'],
            ], fn ($v) => $v !== null),
        );

        $this->line('Lisensi berhasil diterbitkan.');
        $this->line('  Merchant : '.$merchant->code.' (#'.$merchant->id.')');
        $this->line('  Periode  : '.$period);
        $this->line('  Berlaku  : '.$startsAt->toIso8601String().' → '.$notAfter->toIso8601String());
        $this->line('  Kode     : '.$code);

        return self::SUCCESS;
    }
}
