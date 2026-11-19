<?php

namespace App\Services\License;

use Carbon\CarbonImmutable;
use RuntimeException;

/**
 * ⭐ F5.1 — Penandatanganan & verifikasi kode aktivasi.
 *
 * Format kode: `LIC1.<base64url(payload_json)>.<base64url(signature)>`
 *
 * ⭐ Keamanan (Design-Doc v2.2 §v2.2-J):
 *  - `sign()`  → sisi PENERBIT (kita). Butuh private key; TIDAK boleh ada di server klien.
 *  - `verify()` → sisi SERVER KLIEN. Butuh public key saja.
 * Server klien karena itu tidak bisa menerbitkan lisensi untuk dirinya sendiri.
 *
 * ⭐ Tanda tangan dihitung atas **byte payload mentah** (hasil base64url-decode),
 * bukan atas JSON yang di-re-encode → tidak ada risiko canonicalisasi:
 * byte yang ditandatangani persis sama dengan byte yang diverifikasi.
 */
class LicenseSigner
{
    private const PREFIX = 'LIC1';

    /** true = urutan argumen openssl_sign() versi PHP >= 8.5. */
    private static ?bool $newSignArgOrder = null;

    public function __construct(private readonly TrustedKeyStore $keys) {}

    // ── Sisi penerbit ──────────────────────────────────────────────────────

    /**
     * Terbitkan kode aktivasi (sisi penerbit/vendor).
     *
     * @param  array<string,mixed>  $payload
     */
    public function sign(array $payload, ?string $keyId = null): string
    {
        $keyId ??= (string) config('license.issuer_key_id');

        // ⭐ key_id dari payload TIDAK ditimpa — penerbit boleh menandatangani dengan
        //   key_id tertentu (mis. saat rotasi), dan test "key tak dikenal" butuh ini.
        if (! array_key_exists('key_id', $payload)) {
            $payload['key_id'] = $keyId;
        }

        $raw = json_encode($payload, JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE);
        if ($raw === false) {
            throw new RuntimeException('Payload lisensi tidak dapat diserialisasi.');
        }

        $privateKey = $this->issuerPrivateKey();
        $signature = '';
        if (! $this->signRaw($raw, $privateKey, $signature)) {
            throw new RuntimeException('Penandatanganan kode lisensi gagal.');
        }

        return self::PREFIX.'.'.$this->b64uEncode($raw).'.'.$this->b64uEncode($signature);
    }

    // ── Sisi server klien ─────────────────────────────────────────────────

    /**
     * Verifikasi kode & kembalikan payload-nya.
     *
     * ⭐ Urutan verifikasi (penting):
     *   1. decode base64 → cek bentuk
     *   2. **VERIFIKASI TANDA TANGAN lebih dulu** — payload adalah input tak
     *      dipercaya, jadi tidak boleh di-interpretasi (json_decode) sebelum
     *      otentiknya terjamin.
     *   3. baru boleh baca payload & cek kelengkapan field.
     *
     * @return array<string,mixed>
     *
     * @throws InvalidActivationCodeException
     */
    public function verify(string $code): array
    {
        $parts = explode('.', trim($code));
        if (count($parts) !== 3 || $parts[0] !== self::PREFIX) {
            throw new InvalidActivationCodeException('malformed', 'Kode aktivasi tidak valid.');
        }

        $raw = $this->b64uDecode($parts[1]);
        $signature = $this->b64uDecode($parts[2]);
        if ($raw === null || $signature === null) {
            throw new InvalidActivationCodeException('malformed', 'Kode aktivasi tidak valid.');
        }

        $matched = null;
        foreach ($this->keys->all() as $key) {
            $publicKey = openssl_pkey_get_public($key['pem']);
            if ($publicKey === false) {
                continue;
            }

            if (openssl_verify($raw, $signature, $publicKey, 'sha256') !== 1) {
                continue;
            }

            // Tanda tangan cocok -> cek masa berlaku kunci (rotasi).
            if ($key['valid_to'] !== null && CarbonImmutable::now()->greaterThan(CarbonImmutable::parse($key['valid_to']))) {
                throw new InvalidActivationCodeException('key_expired', 'Kode aktivasi ditolak: kunci penerbit sudah tidak berlaku.');
            }

            $matched = $key;

            break;
        }

        if ($matched === null) {
            throw new InvalidActivationCodeException('bad_signature', 'Kode aktivasi ditolak: tanda tangan tidak cocok.');
        }

        // Baru setelah tanda tangan terbukti benar, payload boleh dibaca.
        $payload = json_decode($raw, true);
        if (! is_array($payload)) {
            throw new InvalidActivationCodeException('payload_invalid', 'Isi kode aktivasi tidak valid.');
        }

        if ((string) ($payload['key_id'] ?? '') !== $matched['key_id']) {
            throw new InvalidActivationCodeException('unknown_key', 'Kode aktivasi ditolak: kunci penerbit tidak dikenal.');
        }

        foreach (['v', 'merchant_id', 'period', 'starts_at', 'not_after'] as $field) {
            if (! array_key_exists($field, $payload)) {
                throw new InvalidActivationCodeException('payload_invalid', 'Isi kode aktivasi tidak lengkap.');
            }
        }

        return $payload;
    }

    // ── Helper ────────────────────────────────────────────────────────────

    /**
     * ⭐ `openssl_sign()` punya DUA urutan parameter yang berbeda:
     *   PHP ≤ 8.4 : openssl_sign($data, &$signature, $algorithm, $privateKey)
     *   PHP ≥ 8.5 : openssl_sign($data, &$signature, $privateKey, $algorithm)
     *
     * Server klien bisa/shared hosting berjalan PHP 8.2 → jangan asal pakai urutan 8.5.
     * Urutan dideteksi sekali lewat reflection.
     */
    private function signRaw(string $data, mixed $privateKey, string &$signature): bool
    {
        if (self::$newSignArgOrder === null) {
            self::$newSignArgOrder = self::detectSignArgOrder();
        }

        if (self::$newSignArgOrder) {
            return openssl_sign($data, $signature, $privateKey, 'sha256');
        }

        return openssl_sign($data, $signature, 'sha256', $privateKey);
    }

    private static function detectSignArgOrder(): bool
    {
        $parameters = (new \ReflectionFunction('openssl_sign'))->getParameters();

        // posisi #2 = 'private_key' pada PHP >= 8.5, 'algorithm' pada versi lama.
        return isset($parameters[2]) && $parameters[2]->getName() === 'private_key';
    }

    /** @return \OpenSSLAsymmetricKey */
    private function issuerPrivateKey()
    {
        $path = config('license.issuer_private_key_path');
        if (! is_string($path) || $path === '' || ! is_file($path)) {
            throw new RuntimeException(
                'Private key penerbit tidak dikonfigurasi di server ini (license.issuer_private_key_path). '
                .'Kode lisensi hanya bisa diterbitkan dari mesin penerbit.'
            );
        }

        $contents = file_get_contents($path);
        if ($contents === false) {
            throw new RuntimeException('Private key penerbit tidak dapat dibaca.');
        }

        $key = openssl_pkey_get_private($contents);
        if ($key === false) {
            throw new RuntimeException('Private key penerbit tidak valid.');
        }

        return $key;
    }

    private function b64uEncode(string $raw): string
    {
        return rtrim(strtr(base64_encode($raw), '+/', '-_'), '=');
    }

    private function b64uDecode(string $encoded): ?string
    {
        $padded = strtr($encoded, '-_', '+/');
        $remainder = strlen($padded) % 4;
        if ($remainder > 0) {
            $padded .= str_repeat('=', 4 - $remainder);
        }

        $decoded = base64_decode($padded, true);

        return $decoded === false ? null : $decoded;
    }
}
