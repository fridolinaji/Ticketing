<?php

declare(strict_types=1);

namespace Ticketing\CryptoService\Http;

use Ticketing\CryptoService\Crypto\DeriveKey;

/**
 * ⭐⭐ Gateway kripto permukaan `library/v1/*`.
 *
 * Alur satu request:
 * ```
 * body {data: "<base64>"}  ->  dekripsi (DK)  ->  JSON plaintext
 *                          ->  forward ke server ticketing (JSON biasa)
 *                          ->  enkripsi respons  ->  ciphertext Base64 MENTAH
 * ```
 *
 * ⭐ Respons **ciphertext mentah** (bukan JSON) — sesuai kontrak APK
 * existing yang mendekripsi sendiri responsnya.
 */
final class LibraryGateway
{
    public function __construct(
        private readonly DeriveKey $deriver,
        private readonly Upstream $upstream,
    ) {
    }

    /**
     * @return array{status:int, body:string, content_type:string}
     */
    public function handle(string $path, string $rawBody): array
    {
        if (! LibraryEndpoints::supports($path)) {
            return $this->text(404, 'Endpoint tidak dikenal');
        }

        try {
            $ciphertext = $this->decodeEnvelope($rawBody);
        } catch (\InvalidArgumentException $e) {
            return $this->text(400, $e->getMessage());
        }

        try {
            $plaintext = $this->deriver->decryptRequest($ciphertext);
        } catch (\InvalidArgumentException | \RuntimeException $e) {
            // ⭐ Base64 rusak (InvalidArgumentException) dan payload salah
            //   kunci / korup (RuntimeException) KEDUA-nya = kesalahan klien
            //   -> 400, BUKAN 500.
            //   ⭐ Jangan bocorkan detail (kunci/IV) ke klien.
            return $this->text(400, 'Payload tidak dapat didekripsi');
        }

        $decoded = json_decode($plaintext, true);

        if (! is_array($decoded)) {
            return $this->text(400, 'Payload bukan JSON yang valid');
        }

        try {
            $upstream = $this->upstream->post(
                LibraryEndpoints::upstreamPath($path),
                $decoded,
            );
        } catch (\RuntimeException $e) {
            return $this->text(502, 'Server ticketing tidak dapat dihubungi');
        }

        // ⭐ Respons upstream dikembalikan apa adanya (status ikut diteruskan).
        $encrypted = $this->deriver->encryptRequest($upstream['body']);

        return [
            'status' => $upstream['status'] !== 0 ? $upstream['status'] : 200,
            'body' => $encrypted,
            'content_type' => 'text/plain; charset=utf-8',
        ];
    }

    /**
     * ⭐ Ambil ciphertext Base64 dari envelope `{"data": "<base64>"}`.
     *
     * @return string
     */
    private function decodeEnvelope(string $rawBody): string
    {
        $raw = trim($rawBody);

        if ($raw === '') {
            throw new \InvalidArgumentException('Body kosong');
        }

        $decoded = json_decode($raw, true);

        if (! is_array($decoded)) {
            throw new \InvalidArgumentException('Body harus JSON {"_": "<base64>"}');
        }

        // ⭐⭐ KONTRAK WIRE ASLI: `SecureApiRequest` di APK memakai
        // @SerializedName("_") => field JSON-nya "_" (BUKAN "data").
        //   Sumber: DEX id.mdd.mifare_mdd_lib.model.api.SecureApiRequest
        // ⭐ "data" tetap diterima sebagai alias supaya tooling internal
        //   (dan APK baru kita) boleh memakai nama yang lebih jelas.
        $ciphertext = null;

        foreach (['_', 'data'] as $key) {
            if (isset($decoded[$key]) && is_string($decoded[$key])) {
                $ciphertext = $decoded[$key];
                break;
            }
        }

        if ($ciphertext === null || $ciphertext === '') {
            throw new \InvalidArgumentException('Body harus {"_": "<base64>"}');
        }

        return $ciphertext;
    }

    /**
     * @return array{status:int, body:string, content_type:string}
     */
    private function text(int $status, string $message): array
    {
        return [
            'status' => $status,
            'body' => $message,
            'content_type' => 'text/plain; charset=utf-8',
        ];
    }
}
