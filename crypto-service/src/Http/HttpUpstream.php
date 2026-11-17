<?php

declare(strict_types=1);

namespace Ticketing\CryptoService\Http;

/**
 * ⭐ Implementasi HTTP ke API internal server ticketing.
 */
final class HttpUpstream implements Upstream
{
    public function __construct(
        private readonly string $baseUrl,
        private readonly string $token,
        private readonly int $timeout = 20,
    ) {
    }

    /**
     * ⭐ Kirim payload plaintext ke server ticketing, dapat respons plaintext.
     *
     * @param array<string, mixed> $payload
     * @return array{status:int, body:string}
     */
    public function post(string $path, array $payload): array
    {
        $body = json_encode($payload, JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE);

        if ($body === false) {
            throw new \RuntimeException('Gagal serialisasi payload upstream');
        }

        $headers = [
            'Content-Type: application/json',
            'Accept: application/json',
            'X-Crypto-Gateway: 1',
        ];

        if ($this->token !== '') {
            $headers[] = 'Authorization: Bearer '.$this->token;
        }

        $context = stream_context_create([
            'http' => [
                'method' => 'POST',
                'header' => implode("\r\n", $headers),
                'content' => $body,
                'timeout' => $this->timeout,
                'ignore_errors' => true,
            ],
        ]);

        $raw = @file_get_contents($this->baseUrl.$path, false, $context);

        if ($raw === false) {
            throw new \RuntimeException('Tidak bisa menghubungi server ticketing');
        }

        $status = 0;
        foreach ($http_response_header ?? [] as $h) {
            if (preg_match('#^HTTP/\S+\s+(\d{3})#', $h, $m) === 1) {
                $status = (int) $m[1];
            }
        }

        return ['status' => $status, 'body' => $raw];
    }
}
