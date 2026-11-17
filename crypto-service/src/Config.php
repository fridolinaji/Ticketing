<?php

declare(strict_types=1);

namespace Ticketing\CryptoService;

/**
 * ⭐ Konfigurasi crypto-service (dari environment).
 */
final class Config
{
    public function __construct(
        /** Lokasi berkas material kunci (mode 600, di luar repo). */
        public readonly string $keyFile,
        /** Base URL server ticketing internal (penerima plaintext). */
        public readonly string $upstreamBaseUrl,
        /** Token akses ke API internal server ticketing. */
        public readonly string $upstreamToken,
        /** Timeout upstream (detik). */
        public readonly int $upstreamTimeout,
    ) {
    }

    public static function fromEnv(): self
    {
        return new self(
            keyFile: (string) (getenv('CRYPTO_KEY_FILE') ?: ''),
            upstreamBaseUrl: rtrim((string) (getenv('CRYPTO_UPSTREAM_BASE_URL') ?: ''), '/'),
            upstreamToken: (string) (getenv('CRYPTO_UPSTREAM_TOKEN') ?: ''),
            upstreamTimeout: (int) (getenv('CRYPTO_UPSTREAM_TIMEOUT') ?: 20),
        );
    }

    public function validate(): void
    {
        if ($this->keyFile === '') {
            throw new \RuntimeException('CRYPTO_KEY_FILE belum diisi');
        }

        if ($this->upstreamBaseUrl === '') {
            throw new \RuntimeException('CRYPTO_UPSTREAM_BASE_URL belum diisi');
        }
    }
}
