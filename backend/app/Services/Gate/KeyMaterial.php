<?php

namespace App\Services\Gate;

use RuntimeException;

/**
 * ⭐ Material kunci card engine (3DES) — Dimuat dari file RAHASIA di luar git.
 *
 * ⚠️ Hard rule: NO SECRETS IN CODE. Kunci TIDAK pernah ada di repository.
 * Sumber awal = `libnative-lib.so` (vendor MDD) via `tools/gate/card_engine.py extract`.
 * File material harus mode 600 dan berada di lokasi yang tidak di-commit.
 *
 * Format JSON (LAMA — 1 versi, masih didukung penuh):
 *   { "key_3des_hex": "<48 hex>", "data_hex": "<hex>", "key_sha256": "..." }
 *
 * Format JSON (BARU — keyring multi-versi, F6.7):
 *   {
 *     "key_3des_hex": "<48 hex>",        // KUNCI VERSI AKTIF (kompatibilitas ke pembaca lama)
 *     "data_hex": "<hex>",
 *     "key_sha256": "...",
 *     "versions": [
 *       { "version": 1, "key_3des_hex": "<48 hex>", "status": "retiring", "created_at": "..." },
 *       { "version": 2, "key_3des_hex": "<48 hex>", "status": "active",   "created_at": "..." }
 *     ]
 *   }
 *
 * ⭐ Rotasi (F6.7):
 *  - Tambah versi baru → status `retiring` (belum dipakai untuk enkripsi baru).
 *  - Rotasi device → device key di-enkripsi ulang dengan versi baru.
 *  - Versi lama tetap **bisa didekripsi** selama transisi (overlap), lalu ditandai `retired`.
 *  - Field lain di file asli (`source_so`, `key_entropy`, `note`, …) **dipertahankan** saat menulis.
 */
class KeyMaterial
{
    public const STATUS_ACTIVE = 'active';

    public const STATUS_RETIRING = 'retiring';

    public const STATUS_RETIRED = 'retired';

    /** @var array<int, array{version:int,key:string,data:string,status:string,created_at:?string}> */
    private array $versions = [];

    /** @var array<string,mixed> field lain dari file asli (provenance). */
    private array $extra = [];

    private bool $loaded = false;

    public function __construct(private readonly ?string $path = null) {}

    public static function fromConfig(): self
    {
        return new self(config('gate.key_material_file'));
    }

    public function path(): ?string
    {
        return $this->path;
    }

    public function isAvailable(): bool
    {
        return $this->path !== null && is_file($this->path);
    }

    /** @throws RuntimeException bila material tidak ada / rusak */
    public function key(): string
    {
        $this->load();

        return $this->versions[$this->activeVersion()]['key'];
    }

    public function data(): string
    {
        $this->load();

        return $this->versions[$this->activeVersion()]['data'];
    }

    // ── Keyring (F6.7) ───────────────────────────────────────────────────

    /** Versi aktif = versi dengan status `active` bernomor tertinggi. */
    public function activeVersion(): int
    {
        $this->load();

        $active = array_keys(array_filter($this->versions, fn ($v) => $v['status'] === self::STATUS_ACTIVE));

        if ($active === []) {
            // Tidak ada yang ditandai aktif → pakai versi tertinggi.
            return max(array_keys($this->versions));
        }

        return max($active);
    }

    public function hasVersion(int $version): bool
    {
        $this->load();

        return isset($this->versions[$version]);
    }

    /** Kunci untuk versi tertentu (dipakai saat dekripsi device key lama). */
    public function keyForVersion(int $version): string
    {
        $this->load();

        if (! isset($this->versions[$version])) {
            throw new RuntimeException("Material kunci versi {$version} tidak ada.");
        }

        return $this->versions[$version]['key'];
    }

    public function dataForVersion(int $version): string
    {
        $this->load();

        if (! isset($this->versions[$version])) {
            throw new RuntimeException("Material kunci versi {$version} tidak ada.");
        }

        return $this->versions[$version]['data'];
    }

    /**
     * Metadata versi TANPA materi kunci (aman ditampilkan / dilog).
     *
     * @return array<int, array{version:int,status:string,created_at:?string,fingerprint:string}>
     */
    public function versions(): array
    {
        $this->load();

        $out = [];
        foreach ($this->versions as $version => $data) {
            $out[] = [
                'version'     => $version,
                'status'      => $data['status'],
                'created_at'  => $data['created_at'],
                // sidik jari bukan kunci — aman untuk ditampilkan
                'fingerprint' => substr(hash('sha256', $data['key']), 0, 12),
            ];
        }

        return $out;
    }

    public function statusOf(int $version): ?string
    {
        $this->load();

        return $this->versions[$version]['status'] ?? null;
    }

    /**
     * Tambah versi baru.
     *
     * ⭐ Default status = `retiring` → versi baru TIDAK langsung dipakai untuk
     *   enkripsi baru; rotasi device harus dilakukan eksplisit.
     */
    public function addVersion(
        int $version,
        string $key,
        ?string $data = null,
        string $status = self::STATUS_RETIRING,
        ?string $createdAt = null,
    ): void {
        $this->load();

        if (strlen($key) !== 24) {
            throw new RuntimeException('Kunci 3DES harus 24 byte.');
        }

        if (isset($this->versions[$version])) {
            throw new RuntimeException("Versi {$version} sudah ada.");
        }

        $this->versions[$version] = [
            'version'    => $version,
            'key'        => $key,
            'data'       => $data ?? '',
            'status'     => $status,
            'created_at' => $createdAt ?? date('c'),
        ];
    }

    public function setStatus(int $version, string $status): void
    {
        $this->load();

        if (! in_array($status, [self::STATUS_ACTIVE, self::STATUS_RETIRING, self::STATUS_RETIRED], true)) {
            throw new RuntimeException("Status versi tidak dikenal: {$status}");
        }

        if (! isset($this->versions[$version])) {
            throw new RuntimeException("Versi {$version} tidak ada.");
        }

        $this->versions[$version]['status'] = $status;
    }

    /**
     * Tulis keyring ke file (mode 600).
     *
     * ⭐ `key_3des_hex` di level atas selalu berisi kunci versi AKTIF → pembaca
     *   lama (yang tidak tahu konsep versi) tetap memakai kunci yang benar.
     */
    public function persist(): void
    {
        $this->load();

        if ($this->path === null || $this->path === '') {
            throw new RuntimeException('Lokasi file material kunci tidak dikonfigurasi.');
        }

        $active = $this->activeVersion();

        $payload = $this->extra;
        $payload['key_3des_hex'] = bin2hex($this->versions[$active]['key']);
        $payload['data_hex'] = bin2hex($this->versions[$active]['data']);
        $payload['key_sha256'] = hash('sha256', $this->versions[$active]['key']);
        $payload['versions'] = array_map(fn ($v) => [
            'version'      => $v['version'],
            'key_3des_hex' => bin2hex($v['key']),
            'status'       => $v['status'],
            'created_at'   => $v['created_at'],
        ], array_values($this->versions));

        $dir = dirname($this->path);
        if (! is_dir($dir)) {
            mkdir($dir, 0700, true);
        }

        $json = json_encode($payload, JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES);
        if ($json === false) {
            throw new RuntimeException('Keyring gagal diserialisasi.');
        }

        // Tulis atomik + mode 600 (file rahasia).
        $tmp = $this->path.'.tmp';
        if (file_put_contents($tmp, $json) === false) {
            throw new RuntimeException('Keyring gagal ditulis.');
        }
        chmod($tmp, 0600);
        if (! rename($tmp, $this->path)) {
            @unlink($tmp);
            throw new RuntimeException('Keyring gagal disimpan.');
        }
        chmod($this->path, 0600);
    }

    // ── internal ─────────────────────────────────────────────────────────

    private function load(): void
    {
        if ($this->loaded) {
            return;
        }

        if (! $this->isAvailable()) {
            throw new RuntimeException(
                'Material kunci card engine tidak ditemukan. Lihat: tools/gate/card_engine.py extract'
            );
        }

        $raw = file_get_contents($this->path);
        $json = json_decode((string) $raw, true);

        if (! is_array($json)) {
            throw new RuntimeException('File material kunci tidak valid (butuh key_3des_hex).');
        }

        // Pisahkan field versi dari field lain (provenance).
        $versions = $json['versions'] ?? null;
        unset($json['versions']);
        $this->extra = $json;

        if (is_array($versions) && $versions !== []) {
            foreach ($versions as $entry) {
                $version = (int) ($entry['version'] ?? 0);
                $hex = (string) ($entry['key_3des_hex'] ?? '');
                $key = $hex === '' ? '' : (hex2bin($hex) ?: '');
                if ($version < 1 || strlen($key) !== 24) {
                    throw new RuntimeException('Entri versi pada material kunci tidak valid.');
                }

                $dataHex = (string) ($entry['data_hex'] ?? '');
                $data = $dataHex === '' ? '' : (hex2bin($dataHex) ?: '');

                $this->versions[$version] = [
                    'version'    => $version,
                    'key'        => $key,
                    'data'       => $data,
                    'status'     => (string) ($entry['status'] ?? self::STATUS_RETIRING),
                    'created_at' => $entry['created_at'] ?? null,
                ];
            }
        } else {
            // ⭐ Format LAMA (1 versi) → diperlakukan sebagai versi 1.
            $hex = (string) ($json['key_3des_hex'] ?? '');
            $key = $hex === '' ? '' : (hex2bin($hex) ?: '');

            if (strlen($key) !== 24) {
                throw new RuntimeException('Kunci 3DES harus 24 byte.');
            }

            $dataHex = (string) ($json['data_hex'] ?? '');
            $data = $dataHex === '' ? '' : (hex2bin($dataHex) ?: '');

            $this->versions[1] = [
                'version'    => 1,
                'key'        => $key,
                'data'       => $data,
                'status'     => self::STATUS_ACTIVE,
                'created_at' => $json['issued_at'] ?? null,
            ];
        }

        ksort($this->versions);
        $this->loaded = true;
    }
}
