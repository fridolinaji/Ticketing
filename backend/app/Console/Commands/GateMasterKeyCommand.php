<?php

namespace App\Console\Commands;

use App\Models\DeviceCredential;
use App\Services\Gate\DeviceKeyService;
use App\Services\Gate\KeyMaterial;
use Illuminate\Console\Command;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ F6.7 — Operasi keyring master key (rotasi).
 *
 * Perintah:
 *   php artisan gate:master-key status
 *   php artisan gate:master-key add --to=2            # tambah versi baru (status retiring)
 *   php artisan gate:master-key rotate --to=2          # rotasi device ke versi 2
 *   php artisan gate:master-key rotate --to=2 --dry-run
 *   php artisan gate:master-key activate --to=2        # jadikan versi 2 sebagai AKTIF
 *   php artisan gate:master-key retire --to=1          # kunci versi lama (dekripsi ditolak)
 *
 * ⭐ Urutan yang benar (overlap, tanpa memutus device):
 *   1. `add --to=2`        → versi 2 masuk sebagai `retiring`
 *   2. `rotate --to=2`     → semua device di-enkripsi ulang dengan versi 2
 *      (plaintext shared key TIDAK berubah → device tidak perlu disentuh)
 *   3. `activate --to=2`   → versi 2 jadi AKTIF (dipakai untuk enkripsi baru)
 *   4. `retire --to=1`     → versi 1 ditutup (hanya setelah semua device selesai dirotasi)
 */
class GateMasterKeyCommand extends Command
{
    protected $signature = 'gate:master-key
        {action : status | add | rotate | activate | retire}
        {--to= : Nomor versi master key yang dipakai}
        {--dry-run : Tampilkan rencana tanpa mengubah data}';

    protected $description = 'Kelola keyring master key gate (status/tambah versi/rotasi/aktifkan/retire)';

    public function handle(): int
    {
        $material = KeyMaterial::fromConfig();

        if (! $material->isAvailable()) {
            $this->error('File material kunci tidak ditemukan: '.(string) $material->path());
            $this->line('  Lihat: tools/gate/card_engine.py extract');

            return self::FAILURE;
        }

        $action = (string) $this->argument('action');
        $dryRun = (bool) $this->option('dry-run');
        $to = $this->option('to') !== null ? (int) $this->option('to') : null;

        return match ($action) {
            'status'   => $this->status($material),
            'add'      => $this->add($material, $to, $dryRun),
            'rotate'   => $this->rotate($material, $to, $dryRun),
            'activate' => $this->activate($material, $to, $dryRun),
            'retire'   => $this->retire($material, $to, $dryRun),
            default    => $this->unknown($action),
        };
    }

    private function status(KeyMaterial $material): int
    {
        $this->line('Keyring master key: '.(string) $material->path());
        $this->line('Versi aktif: '.$material->activeVersion());
        $this->line('');
        $this->table(
            ['Versi', 'Status', 'Dibuat', 'Fingerprint'],
            array_map(fn ($v) => [
                $v['version'],
                $v['status'],
                $v['created_at'] ?? '-',
                $v['fingerprint'],
            ], $material->versions()),
        );

        $counts = DeviceCredential::selectRaw('device_key_version, COUNT(*) as total')
            ->whereNotNull('device_key_ciphertext')
            ->groupBy('device_key_version')
            ->orderBy('device_key_version')
            ->get();

        $this->line('Device terenkripsi per versi:');
        if ($counts->isEmpty()) {
            $this->line('  (belum ada device key)');
        }
        foreach ($counts as $row) {
            $this->line('  v'.$row->device_key_version.': '.$row->total.' device');
        }

        return self::SUCCESS;
    }

    private function add(KeyMaterial $material, ?int $to, bool $dryRun): int
    {
        if ($to === null || $to < 1) {
            $this->error('Nomor versi wajib diisi (--to=N, N >= 1).');

            return self::FAILURE;
        }

        if ($material->hasVersion($to)) {
            $this->error("Versi {$to} sudah ada.");

            return self::FAILURE;
        }

        if ($dryRun) {
            $this->line("[dry-run] Akan menambah versi {$to} dengan kunci acak 24 byte (status retiring).");

            return self::SUCCESS;
        }

        $material->addVersion($to, random_bytes(24), null, KeyMaterial::STATUS_RETIRING);
        $material->persist();

        $this->info("Versi {$to} ditambahkan (status retiring).");
        $this->line('Langkah berikutnya: php artisan gate:master-key rotate --to='.$to);

        return self::SUCCESS;
    }

    private function rotate(KeyMaterial $material, ?int $to, bool $dryRun): int
    {
        if ($to === null || $to < 1) {
            $this->error('Nomor versi wajib diisi (--to=N).');

            return self::FAILURE;
        }

        if (! $material->hasVersion($to)) {
            $this->error("Versi {$to} tidak ada di keyring. Tambahkan dulu: gate:master-key add --to={$to}");

            return self::FAILURE;
        }

        $service = app(DeviceKeyService::class);
        $total = DeviceCredential::whereNotNull('device_key_ciphertext')
            ->where('device_key_ciphertext', '!=', '')
            ->count();

        if ($dryRun) {
            $this->line("[dry-run] Akan meng-enkripsi ulang {$total} device key ke versi {$to}.");
            $this->line('  Plaintext shared key TIDAK berubah → device tidak perlu disentuh.');

            return self::SUCCESS;
        }

        $report = $service->rotateAll($to);

        $this->info("Rotasi selesai: {$report['rotated']} device dirotasi, {$report['failed']} gagal, {$report['skipped']} tanpa key.");
        foreach ($report['errors'] as $error) {
            $this->line('  ! '.$error);
        }

        // ⭐ Jejak audit — TIDAK memuat materi kunci, hanya metadata.
        //   `audit_logs.merchant_id` NOT NULL → audit ditulis per tenant yang
        //   device-nya benar-benar dirotasi (atribusi yang benar).
        $merchants = $report['merchants'] ?? [];
        if ($merchants === []) {
            $merchants = [\App\Models\Merchant::query()->orderBy('id')->value('id')];
            $merchants = $merchants === null ? [] : [(int) $merchants];
        }

        foreach ($merchants as $merchantId) {
            DB::table('audit_logs')->insert([
                'merchant_id'  => $merchantId,
                'actor_id'     => null,
                'actor_type'   => 'system',
                'action'       => 'crypto.master_key_rotated',
                'entity_type'  => 'keyring',
                'entity_id'    => null,
                'before_data'  => json_encode(['target_version' => $to, 'rotated' => $report['rotated'], 'failed' => $report['failed']]),
                'after_data'   => json_encode(['target_version' => $to, 'active_version' => $material->activeVersion()]),
                'ip_address'   => null,
                'created_at'   => now(),
            ]);
        }

        if ($merchants !== []) {
            $this->line('Jejak audit tercatat (action: crypto.master_key_rotated).');
        }

        return $report['failed'] > 0 ? self::FAILURE : self::SUCCESS;
    }

    private function activate(KeyMaterial $material, ?int $to, bool $dryRun): int
    {
        if ($to === null || ! $material->hasVersion($to)) {
            $this->error('Versi tidak ada di keyring.');

            return self::FAILURE;
        }

        if ($dryRun) {
            $this->line("[dry-run] Versi {$to} akan menjadi AKTIF (dipakai untuk enkripsi baru).");

            return self::SUCCESS;
        }

        $material->setStatus($to, KeyMaterial::STATUS_ACTIVE);
        $material->persist();

        $this->info("Versi {$to} sekarang AKTIF.");

        return self::SUCCESS;
    }

    private function retire(KeyMaterial $material, ?int $to, bool $dryRun): int
    {
        if ($to === null || ! $material->hasVersion($to)) {
            $this->error('Versi tidak ada di keyring.');

            return self::FAILURE;
        }

        $remaining = DeviceCredential::where('device_key_version', $to)
            ->whereNotNull('device_key_ciphertext')
            ->count();

        if ($remaining > 0 && ! $dryRun) {
            $this->error("Masih ada {$remaining} device terenkripsi dengan versi {$to}. Putar dulu sebelum retire.");

            return self::FAILURE;
        }

        if ($dryRun) {
            $this->line("[dry-run] Versi {$to} akan di-retire (tidak bisa didekripsi lagi).");

            return self::SUCCESS;
        }

        $material->setStatus($to, KeyMaterial::STATUS_RETIRED);
        $material->persist();

        $this->info("Versi {$to} di-retire.");

        return self::SUCCESS;
    }

    private function unknown(string $action): int
    {
        $this->error("Aksi tidak dikenal: {$action}");
        $this->line('  Pilihan: status | add | rotate | activate | retire');

        return self::FAILURE;
    }
}
