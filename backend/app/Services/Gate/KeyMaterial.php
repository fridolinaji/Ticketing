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
 * Format JSON:
 *   { "key_3des_hex": "<48 hex>", "data_hex": "<hex>", "key_sha256": "..." }
 */
class KeyMaterial
{
    private ?string $key = null;

    private ?string $data = null;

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

        return $this->key;
    }

    public function data(): string
    {
        $this->load();

        return $this->data;
    }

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

        if (! is_array($json) || ! isset($json['key_3des_hex'])) {
            throw new RuntimeException('File material kunci tidak valid (butuh key_3des_hex).');
        }

        $key = hex2bin((string) $json['key_3des_hex']);
        if ($key === false || strlen($key) !== 24) {
            throw new RuntimeException('Kunci 3DES harus 24 byte.');
        }

        $this->key  = $key;
        $this->data = isset($json['data_hex']) ? (string) hex2bin((string) $json['data_hex']) : '';
        $this->loaded = true;
    }
}
