<?php

declare(strict_types=1);

namespace Ticketing\CryptoService\Crypto;

/**
 * ⭐ Penyimpanan material kunci per-situs.
 *
 * ⭐⭐ ATURAN (dari hard rule proyek):
 *  · Tidak ada secret di dalam version control
 *  · Berkas privat mode 600, di luar repo
 *  · Tidak ada secret di log/exception message
 *
 * Format berkas JSON (di luar repo):
 * ```json
 * {
 *   "site": "ECOPARK",
 *   "mk": "<32 char hex>",
 *   "mc": "<32 char hex>",
 *   "wk": "<32 char hex>"
 * }
 * ```
 * ⭐ `mk`/`mc`/`wk` = **16 byte masing-masing** (32 char ASCII hex), hasil
 * `readerLib.getMKey()` (48 byte) yang dipecah 3×16 byte lalu di-hex-kan
 * — persis seperti `initApiKey()` di APK existing.
 */
final class KeyStore
{
    private function __construct(
        public readonly string $site,
        private readonly string $mk,
        private readonly string $mc,
        private readonly string $wk,
    ) {
    }

    /**
     * ⭐ Muat dari berkas JSON privat.
     *
     * @throws \RuntimeException bila berkas hilang / tidak bisa dibaca / izin salah.
     */
    public static function fromFile(string $path): self
    {
        if (! is_file($path)) {
            throw new \RuntimeException('Berkas material kunci tidak ditemukan');
        }

        $perms = fileperms($path) & 0777;
        if ($perms !== 0600 && $perms !== 0400) {
            throw new \RuntimeException(
                sprintf('Izin berkas material kunci harus 600 atau 400, Found %o', $perms)
            );
        }

        $raw = file_get_contents($path);
        if ($raw === false) {
            throw new \RuntimeException('Gagal membaca berkas material kunci');
        }

        $data = json_decode($raw, true);
        if (! is_array($data)) {
            throw new \RuntimeException('Format berkas material kunci tidak valid');
        }

        foreach (['site', 'mk', 'mc', 'wk'] as $key) {
            if (! isset($data[$key]) || ! is_string($data[$key]) || $data[$key] === '') {
                throw new \RuntimeException(sprintf('Berkas material kunci tidak punya "%s"', $key));
            }
        }

        $self = new self($data['site'], $data['mk'], $data['mc'], $data['wk']);

        // ⭐ Validasi panjang: tiap lapisan = 16 byte -> 32 char ASCII hex.
        //    (Sesuai `initApiKey()` di APK: mKey[0..15] -> ByteArrayToHexString
        //     -> 32 char -> SecretKeySpec(..., "AES")).
        foreach (['mk' => $self->mk, 'mc' => $self->mc, 'wk' => $self->wk] as $name => $value) {
            if (strlen($value) !== 32 || ! ctype_xdigit($value)) {
                throw new \RuntimeException(sprintf('Material %s harus 32 char hex (16 byte)', $name));
            }
        }

        return $self;
    }

    /**
     * ⭐ Pecah `getMKey()` (48 byte) menjadi MK/MC/WK (16 byte masing-masing),
     * lalu ubah ke bentuk ASCII hex 32 char (sesuai `initApiKey()` di APK).
     *
     * ⭐ APK: `mKey[0..15]` -> hex 32 char -> `SecretKeySpec(..., "AES")` -> MK
     */
    public static function fromMKey(string $site, string $mKey48): self
    {
        if (strlen($mKey48) !== 48) {
            throw new \InvalidArgumentException('getMKey() harus 48 byte (3 x 16)');
        }

        $mk = bin2hex(substr($mKey48, 0, 16));
        $mc = bin2hex(substr($mKey48, 16, 16));
        $wk = bin2hex(substr($mKey48, 32, 16));

        return new self($site, $mk, $mc, $wk);
    }

    /**
     * ⭐ Bangun objek turunan kunci (`DK`) untuk dipakai encrypt/decrypt payload.
     */
    public function deriver(): DeriveKey
    {
        return new DeriveKey($this->mk, $this->mc, $this->wk);
    }

    /**
     * ⭐ Tulis berkas privat (mode 600) — untuk tooling provisioning.
     */
    public function writeToFile(string $path): void
    {
        $dir = dirname($path);
        if (! is_dir($dir) && ! mkdir($dir, 0700, true) && ! is_dir($dir)) {
            throw new \RuntimeException('Gagal membuat direktori material kunci');
        }

        $payload = json_encode([
            'site' => $this->site,
            'mk' => $this->mk,
            'mc' => $this->mc,
            'wk' => $this->wk,
        ], JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES);

        if ($payload === false || file_put_contents($path, $payload."\n", LOCK_EX) === false) {
            throw new \RuntimeException('Gagal menulis berkas material kunci');
        }

        chmod($path, 0600);
    }
}
