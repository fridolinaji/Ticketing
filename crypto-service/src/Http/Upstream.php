<?php

declare(strict_types=1);

namespace Ticketing\CryptoService\Http;

/**
 * ⭐⭐ Antarmuka ke server ticketing.
 *
 * ⭐⭐ Prinsip isolasi: **kunci tidak pernah ada di server ticketing**, dan
 * server ticketing **tidak pernah** melihat ciphertext. Yang lewat di sini
 * adalah plaintext hasil dekripsi.
 *
 * ⭐ Dipisah sebagai interface supaya test bisa memakai fake tanpa HTTP.
 */
interface Upstream
{
    /**
     * @param array<string, mixed> $payload
     * @return array{status:int, body:string}
     */
    public function post(string $path, array $payload): array;
}
