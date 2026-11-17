<?php

declare(strict_types=1);

/**
 * ⭐⭐ Front controller crypto-service (permukaan `library/v1/*`).
 *
 * ⭐ Service INDEPENDEN: punya material kunci sendiri, tidak berbagi
 * database/kunci dengan server ticketing.
 *
 * Environment:
 *   CRYPTO_KEY_FILE           path berkas material kunci (mode 600)
 *   CRYPTO_UPSTREAM_BASE_URL  base URL internal server ticketing
 *   CRYPTO_UPSTREAM_TOKEN     token akses API internal
 *   CRYPTO_UPSTREAM_TIMEOUT   timeout upstream (detik, default 20)
 */

use Ticketing\CryptoService\Config;
use Ticketing\CryptoService\Crypto\KeyStore;
use Ticketing\CryptoService\Http\HttpUpstream;
use Ticketing\CryptoService\Http\LibraryGateway;

require_once __DIR__.'/../src/Crypto/Aes.php';
require_once __DIR__.'/../src/Crypto/DeriveKey.php';
require_once __DIR__.'/../src/Crypto/KeyStore.php';
require_once __DIR__.'/../src/Config.php';
require_once __DIR__.'/../src/Http/Upstream.php';
require_once __DIR__.'/../src/Http/HttpUpstream.php';
require_once __DIR__.'/../src/Http/LibraryEndpoints.php';
require_once __DIR__.'/../src/Http/LibraryGateway.php';

header('Content-Type: text/plain; charset=utf-8');
header('X-Content-Type-Options: nosniff');

$path = parse_url($_SERVER['REQUEST_URI'] ?? '/', PHP_URL_PATH) ?: '/';
$method = strtoupper($_SERVER['REQUEST_METHOD'] ?? 'GET');

// ── health check (tidak perlu kunci) ─────────────────────────────────
if ($path === '/health') {
    http_response_code(200);
    echo 'OK';

    exit;
}

if ($method !== 'POST') {
    http_response_code(405);
    header('Allow: POST');
    echo 'Method tidak diizinkan';

    exit;
}

try {
    $config = Config::fromEnv();
    $config->validate();

    $keystore = KeyStore::fromFile($config->keyFile);

    $gateway = new LibraryGateway(
        $keystore->deriver(),
        new HttpUpstream($config->upstreamBaseUrl, $config->upstreamToken, $config->upstreamTimeout),
    );

    $body = file_get_contents('php://input') ?: '';
    $result = $gateway->handle($path, $body);

    http_response_code($result['status']);
    header('Content-Type: '.$result['content_type']);
    echo $result['body'];
} catch (Throwable $e) {
    // ⭐ JANGAN tampilkan detail exception (bisa memuat path/kunci).
    error_log('[crypto-service] '.$e->getMessage());
    http_response_code(500);
    echo 'Internal error';
}
