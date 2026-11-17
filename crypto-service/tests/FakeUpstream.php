<?php

declare(strict_types=1);

namespace Ticketing\CryptoService\Tests;

use Ticketing\CryptoService\Http\Upstream;

/**
 * ⭐ Fake upstream untuk test gateway (tanpa HTTP).
 */
final class FakeUpstream implements Upstream
{
    /** @var array<int, array{path:string, payload:array<string, mixed>}> */
    public array $calls = [];

    public function __construct(
        private readonly string $responseBody = '{"ok":true}',
        private readonly int $status = 200,
    ) {
    }

    public function post(string $path, array $payload): array
    {
        $this->calls[] = ['path' => $path, 'payload' => $payload];

        return ['status' => $this->status, 'body' => $this->responseBody];
    }
}
