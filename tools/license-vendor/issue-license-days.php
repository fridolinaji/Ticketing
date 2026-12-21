<?php
/**
 * issue-license-days.php — Terbitkan kode aktivasi lisensi ber-masa HARI
 * dari MESIN PENERBIT (kita). Sisi vendor, tidak pernah jalan di server klien.
 *
 * Dipakai untuk lisensi uji/pilot berumur pendek (mis. 7 hari).
 * `license:issue` bawaan hanya mendukung --months, padahal trial perangkat
 * di lapangan butuh masa hitung hari.
 *
 * Pakai:
 *   export LICENSE_ISSUER_PRIVATE_KEY_PATH=/home/hype_amd/secrets/ticketing-license-issuer/issuer-private-k202601.pem
 *   export LICENSE_ISSUER_KEY_ID=k202601
 *   php tools/license-vendor/issue-license-days.php --merchant=1 --days=7 --out=<file>
 *
 * Output file = kode lengkap (mode 600). Kode TIDAK dicetak ke stdout.
 */

$root = dirname(__DIR__, 2);

require $root.'/backend/vendor/autoload.php';

/** @var \Illuminate\Foundation\Application $app */
$app = require $root.'/backend/bootstrap/app.php';
$app->make(\Illuminate\Contracts\Console\Kernel::class)->bootstrap();

use App\Services\License\LicenseSigner;
use Carbon\CarbonImmutable;
use Illuminate\Support\Str;

$merchant = 1;
$days     = 7;
$out      = '';
$period   = null;

foreach (array_slice($argv, 1) as $arg) {
    if (str_starts_with($arg, '--merchant=')) { $merchant = (int) substr($arg, 11); }
    elseif (str_starts_with($arg, '--days=')) { $days = (int) substr($arg, 7); }
    elseif (str_starts_with($arg, '--out=')) { $out = substr($arg, 6); }
    elseif (str_starts_with($arg, '--period=')) { $period = substr($arg, 9); }
}

if ($merchant <= 0) { fwrite(STDERR, "--merchant wajib\n"); exit(1); }
if ($days < 1 || $days > 365) { fwrite(STDERR, "--days harus 1..365\n"); exit(1); }

$keyPath = (string) config('license.issuer_private_key_path');
if ($keyPath === '' || ! is_file($keyPath)) {
    fwrite(STDERR, "LICENSE_ISSUER_PRIVATE_KEY_PATH belum diset / file tidak ada\n");
    exit(1);
}
$perm = substr(sprintf('%o', fileperms($keyPath)), -3);
if (! in_array($perm, ['600', '400'], true)) {
    fwrite(STDERR, "private key mode $perm — harus 600\n");
    exit(1);
}

$merchantRow = \App\Models\Merchant::find($merchant);
if ($merchantRow === null) { fwrite(STDERR, "merchant $merchant tidak ditemukan\n"); exit(1); }

$startsAt = CarbonImmutable::now()->startOfDay();
$notAfter = $startsAt->addDays($days)->endOfDay();
$period ??= $startsAt->format('Y-m');

$payload = [
    'v'          => 1,
    'merchant_id'=> $merchantRow->id,
    'period'     => $period,
    'starts_at'  => $startsAt->toIso8601String(),
    'not_after'  => $notAfter->toIso8601String(),
    'issued_at'  => CarbonImmutable::now()->toIso8601String(),
    'code_id'    => 'c'.Str::lower(Str::random(12)),
];

/** @var LicenseSigner $signer */
$signer = app(LicenseSigner::class);
$code = $signer->sign($payload);

if ($out === '') {
    fwrite(STDERR, "--out wajib (file tujuan, mode 600)\n");
    exit(1);
}
file_put_contents($out, $code."\n");
chmod($out, 0600);

echo "Kode lisensi terbit (".strlen($code)." karakter)\n";
echo "  merchant : #{$merchantRow->id} ({$merchantRow->code})\n";
echo "  periode  : {$period}\n";
echo "  berlaku  : {$startsAt->toIso8601String()} → {$notAfter->toIso8601String()}\n";
echo "  key_id   : ".config('license.issuer_key_id')."\n";
echo "  tersimpan: {$out} (mode 600)\n";
