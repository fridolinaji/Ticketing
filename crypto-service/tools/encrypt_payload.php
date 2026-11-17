<?php

declare(strict_types=1);

/**
 * ⭐ Helper E2E: enkripsi payload seperti yang dilakukan APK
 * (`SecureApiRequest {data = Base64(encryptRequest(json))}`).
 *
 * Pakai: php tools/encrypt_payload.php <keys.json> <plaintext-json>
 */

require_once __DIR__.'/../src/Crypto/Aes.php';
require_once __DIR__.'/../src/Crypto/DeriveKey.php';
require_once __DIR__.'/../src/Crypto/KeyStore.php';

use Ticketing\CryptoService\Crypto\KeyStore;

$keystore = KeyStore::fromFile($argv[1] ?? '');
$plaintext = $argv[2] ?? '';

echo $keystore->deriver()->encryptRequest($plaintext);
