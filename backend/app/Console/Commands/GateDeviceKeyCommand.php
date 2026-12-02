<?php

namespace App\Console\Commands;

use App\Models\DeviceCredential;
use App\Services\Audit\CryptoAuditLogger;
use App\Services\Gate\DeviceKeyService;
use Illuminate\Console\Command;

/**
 * ⭐⭐⭐ B0 — Operasi shared key PER-DEVICE (untuk provisioning device).
 *
 * ⚠️ Kenapa command ini perlu ada (2 Des 2026):
 * `DeviceKeyService::exportHex()` & `importHex()` sudah ada sejak F6.7 tapi
 * **tidak pernah dipanggil siapa pun** ⇒ tidak ada cara operasional untuk
 * memperoleh shared key device ⇒ device **tidak bisa diprovisioning**
 * ⇒ key ceremony tidak akan pernah jalan di device mana pun.
 *
 * ⚠️ Shared key **BUKAN** dari vendor:
 * - Yang dari vendor = **master key** (3DES, tertanam di `libnative-lib.so`).
 * - Shared key = kunci 24 byte **per-device** yang dibuat **server kita
 *   sendiri** (`DeviceKeyService::generateKey()`), disimpan terenkripsi di
 *   server, lalu **dipasang ke device** saat provisioning. Tidak pernah
 *   travels di jaringan.
 *
 * Perintah:
 *   php artisan gate:device-key status  --sn=TN03201E40006
 *   php artisan gate:device-key export  --sn=TN03201E40006
 *   php artisan gate:device-key import  --sn=TN03201E40006 --hex=<48 hex>
 *
 * ⭐ Aturan keras:
 *  1. Nilai shared key **tidak pernah** masuk log/audit — hanya fingerprint.
 *  2. `export` adalah operasi yang **membocorkan rahasia ke terminal** →
 *     harus disengaja (action eksplisit) & tercatat di jejak audit.
 *  3. `import` hanya menerima 48 hex (24 byte) — menolak yang lain.
 */
class GateDeviceKeyCommand extends Command
{
    protected $signature = 'gate:device-key
        {action=status : status | export | import}
        {--sn= : Nomor seri device (wajib untuk semua action)}
        {--hex= : Shared key 48 hex (wajib untuk action=import)}';

    protected $description = 'Kelola shared key per-device untuk provisioning (status/export/import)';

    public function handle(DeviceKeyService $keys, CryptoAuditLogger $audit): int
    {
        $action = (string) $this->argument('action');
        $sn = trim((string) $this->option('sn'));

        if ($action === 'status') {
            return $this->statusAction($sn, $keys);
        }

        if ($sn === '') {
            $this->error('--sn wajib diisi.');

            return self::FAILURE;
        }

        $credential = DeviceCredential::where('sn', $sn)->first();

        if ($credential === null) {
            $this->error("Device dengan SN '{$sn}' tidak terdaftar.");

            return self::FAILURE;
        }

        return match ($action) {
            'export' => $this->exportAction($credential, $keys, $audit),
            'import' => $this->importAction($credential, $keys, $audit),
            default => $this->unknownAction($action),
        };
    }

    // ── status ────────────────────────────────────────────────────────────
    private function statusAction(string $sn, DeviceKeyService $keys): int
    {
        if ($sn === '') {
            $this->error('--sn wajib diisi.');

            return self::FAILURE;
        }

        $credential = DeviceCredential::where('sn', $sn)->first();

        if ($credential === null) {
            $this->error("Device dengan SN '{$sn}' tidak terdaftar.");

            return self::FAILURE;
        }

        $existing = $keys->existingKeyFor($credential);

        $this->line('SN              : '.$credential->sn);
        $this->line('Terminal        : '.(string) ($credential->terminal_code ?? '-'));
        $this->line('Shared key      : '.($existing === null ? 'BELUM ADA' : 'TER-PROVISIONING'));
        $this->line('Versi master key: '.(int) ($credential->device_key_version ?? 0));
        $this->line('Diprovisioning  : '.(string) ($credential->device_key_provisioned_at ?? '-'));

        if ($existing !== null) {
            // ⭐ Fingerprint = SHA-256 6 hex char — non-reversible, boleh masuk audit.
            $this->line('Fingerprint     : '.strtoupper(substr(hash('sha256', $existing), 0, 6)));
            $this->line('');
            $this->line('Ambil nilainya : php artisan gate:device-key export --sn='.$credential->sn);
        } else {
            $this->line('');
            $this->line('Belum ada shared key. Jalankan: php artisan gate:device-key export --sn='.$credential->sn);
        }

        return self::SUCCESS;
    }

    // ── export ────────────────────────────────────────────────────────────
    private function exportAction(
        DeviceCredential $credential,
        DeviceKeyService $keys,
        CryptoAuditLogger $audit
    ): int {
        $hadKey = $keys->existingKeyFor($credential) !== null;

        // `exportHex()` memakai `keyFor()` → kalau belum ada, membuat baru
        // dan menyimpannya terenkripsi (at-rest) di server.
        $hex = $keys->exportHex($credential);

        $this->warn('⚠  SHARED KEY PERANGKAT — TIDAK BOLEH DIBAWA PULANG / DIFOTO.');
        $this->warn('⚠  Tempel di layar provisioning device, lalu segel.');
        $this->line('');
        $this->line($hex);
        $this->line('');
        $this->line('Fingerprint : '.strtoupper(substr(hash('sha256', hex2bin($hex)), 0, 6)));

        $audit->log(
            $hadKey
                ? CryptoAuditLogger::ACTION_DEVICE_KEY_EXPORTED
                : CryptoAuditLogger::ACTION_DEVICE_KEY_PROVISIONED,
            [
                'sn'            => (string) $credential->sn,
                'state'         => $hadKey ? 'exported' : 'provisioned',
                'source'        => 'console',
                'key_version'   => (int) ($credential->device_key_version ?? 0),
                'fingerprint'   => strtoupper(substr(hash('sha256', hex2bin($hex)), 0, 6)),
            ],
            (int) $credential->merchant_id,
        );

        return self::SUCCESS;
    }

    // ── import ────────────────────────────────────────────────────────────
    private function importAction(
        DeviceCredential $credential,
        DeviceKeyService $keys,
        CryptoAuditLogger $audit
    ): int {
        $hex = strtoupper(trim((string) $this->option('hex')));

        if (! preg_match('/^[0-9A-F]{48}$/', $hex)) {
            $this->error('Shared key harus 48 karakter hex (24 byte).');

            return self::FAILURE;
        }

        try {
            $keys->importHex($credential, $hex);
        } catch (\InvalidArgumentException $e) {
            $this->error($e->getMessage());

            return self::FAILURE;
        }

        $fingerprint = strtoupper(substr(hash('sha256', hex2bin($hex)), 0, 6));

        $this->info('Shared key device '.($credential->sn ?? '').' diperbarui.');
        $this->line('Fingerprint : '.$fingerprint);

        $audit->log(
            CryptoAuditLogger::ACTION_DEVICE_KEY_IMPORTED,
            [
                'sn'          => (string) $credential->sn,
                'state'       => 'imported',
                'source'      => 'console',
                'key_version' => (int) ($credential->device_key_version ?? 0),
                'fingerprint' => $fingerprint,
            ],
            (int) $credential->merchant_id,
        );

        return self::SUCCESS;
    }

    private function unknownAction(string $action): int
    {
        $this->error("Action '{$action}' tidak dikenal.");
        $this->line('Pilihan: status | export | import');

        return self::FAILURE;
    }
}
