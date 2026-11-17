<?php

declare(strict_types=1);

/**
 * ⭐⭐ Tool provisioning material kunci crypto-service.
 *
 * ⭐ Sumber kunci: `readerLib.getMKey()` — 48 byte (3 x 16 byte) yang dibaca
 * dari reader vendor. ⚠️ Tool ini hanya menulis BERKAS PRIVAT (mode 600)
 * di luar repo. Tidak pernah mencetak nilai kunci ke stdout.
 *
 * Pakai:
 *   php tools/provision_keys.php --site=ECOPARK --mkey=<96 hex> --out=/etc/ticketing/crypto/keys.json
 *
 * Alternatif: --mkey-file=<path> (berkas berisi 96 hex char / 48 byte binary)
 */

require_once __DIR__.'/../src/Crypto/Aes.php';
require_once __DIR__.'/../src/Crypto/DeriveKey.php';
require_once __DIR__.'/../src/Crypto/KeyStore.php';

use Ticketing\CryptoService\Crypto\KeyStore;

$opts = getopt('', ['site:', 'mkey:', 'mkey-file:', 'out:']);

$site = $opts['site'] ?? '';
$mkeyHex = $opts['mkey'] ?? '';
$mkeyFile = $opts['mkey-file'] ?? '';
$out = $opts['out'] ?? '';

if ($site === '' || $out === '') {
    fwrite(STDERR, "Usage: --site=<nama> --mkey=<96 hex> (atau --mkey-file=<path>) --out=<path>\n");
    exit(2);
}

if ($mkeyFile !== '') {
    $raw = @file_get_contents($mkeyFile);

    if ($raw === false) {
        fwrite(STDERR, "Gagal membaca berkas mkey\n");
        exit(1);
    }

    $raw = trim($raw);
    $mkeyHex = ctype_xdigit($raw) ? strtolower($raw) : bin2hex($raw);
} elseif ($mkeyHex !== '') {
    $mkeyHex = strtolower(trim($mkeyHex));
}

if (strlen($mkeyHex) !== 96) {
    fwrite(STDERR, "mkey harus 96 char hex (48 byte)\n");
    exit(1);
}

try {
    $store = KeyStore::fromMKey($site, (string) hex2bin($mkeyHex));
    $store->writeToFile($out);
} catch (Throwable $e) {
    fwrite(STDERR, 'Gagal: '.$e->getMessage()."\n");
    exit(1);
}

$perms = fileperms($out) & 0777;

printf("OK — material kunci ditulis ke %s (mode %o).\n", $out, $perms);
printf("Nilai kunci TIDAK dicetak ke stdout.\n");
