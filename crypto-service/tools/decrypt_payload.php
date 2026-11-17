<?php

declare(strict_types=1);

/**
 * ⭐ Helper E2E: dekripsi respons ciphertext (seperti yang dilakukan APK).
 *
 * Pakai: php tools/decrypt_payload.php <keys.json> <base64>
 */

require_once __DIR__.'/../src/Crypto/Aes.php';
require_once __DIR__.'/../src/Crypto/DeriveKey.php';
require_once __DIR__.'/../src/Crypto/KeyStore.php';

use Ticketing\CryptoService\Crypto\KeyStore;

$keystore = KeyStore::fromFile($argv[1] ?? '');
$ciphertext = $argv[2] ?? '';

echo $keystore->deriver()->decryptRequest($ciphertext);
