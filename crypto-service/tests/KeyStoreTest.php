<?php

declare(strict_types=1);

namespace Ticketing\CryptoService\Tests;

use PHPUnit\Framework\TestCase;
use Ticketing\CryptoService\Crypto\KeyStore;

/**
 * ⭐ Uji penyimpanan material kunci (aturan keamanan).
 */
final class KeyStoreTest extends TestCase
{
    private string $dir;

    protected function setUp(): void
    {
        parent::setUp();
        $this->dir = sys_get_temp_dir().'/crypto-keytest-'.bin2hex(random_bytes(4));
        mkdir($this->dir, 0700, true);
    }

    protected function tearDown(): void
    {
        foreach (glob($this->dir.'/*') ?: [] as $f) {
            unlink($f);
        }
        @rmdir($this->dir);
        parent::tearDown();
    }

    /**
     * ⭐ `getMKey()` 48 byte dipecah 3×16 byte → hex 32 char per lapisan.
     */
    public function test_from_mkey_splits_three_layers(): void
    {
        $mKey = str_repeat("\xAB", 48);
        $store = KeyStore::fromMKey('ECOPARK', $mKey);

        // ⭐ 48 byte = 3 x 16 byte -> tiap lapisan jadi 32 char ASCII hex
        self::assertSame(str_repeat('ab', 16), $this->layerOf($store, 'mk'));
        self::assertSame(str_repeat('ab', 16), $this->layerOf($store, 'mc'));
        self::assertSame(str_repeat('ab', 16), $this->layerOf($store, 'wk'));
    }

    public function test_layers_are_taken_from_the_right_offsets(): void
    {
        // 48 byte berbeda per lapisan supaya pergeseran offset terdeteksi
        $mKey = str_repeat("\x01", 16).str_repeat("\x02", 16).str_repeat("\x03", 16);
        $store = KeyStore::fromMKey('ECOPARK', $mKey);

        self::assertSame(str_repeat('01', 16), $this->layerOf($store, 'mk'));
        self::assertSame(str_repeat('02', 16), $this->layerOf($store, 'mc'));
        self::assertSame(str_repeat('03', 16), $this->layerOf($store, 'wk'));
    }

    private function layerOf(KeyStore $store, string $name): string
    {
        // ⭐ tanpa setAccessible() — deprecated di PHP 8.5, tidak berefek sejak 8.1
        $ref = new \ReflectionProperty($store, $name);

        return (string) $ref->getValue($store);
    }

    /**
     * ⭐ Panjang mKey yang salah harus ditolak.
     */
    public function test_wrong_mkey_length_is_rejected(): void
    {
        $this->expectException(\InvalidArgumentException::class);
        KeyStore::fromMKey('ECOPARK', str_repeat("\x00", 32));
    }

    /**
     * ⭐ Berkas material kunci harus ditulis dengan izin 600.
     */
    public function test_written_file_has_mode_600(): void
    {
        $path = $this->dir.'/keys.json';
        $store = KeyStore::fromMKey('ECOPARK', str_repeat("\x11", 48));
        $store->writeToFile($path);

        self::assertFileExists($path);
        self::assertSame(0600, fileperms($path) & 0777);
    }

    /**
     * ⭐ Berkas dengan izin terlalu longgar harus DITOLAK saat dimuat.
     */
    public function test_loose_permissions_are_rejected(): void
    {
        $path = $this->dir.'/loose.json';
        $store = KeyStore::fromMKey('ECOPARK', str_repeat("\x22", 48));
        $store->writeToFile($path);
        chmod($path, 0644);

        $this->expectException(\RuntimeException::class);
        KeyStore::fromFile($path);
    }

    /**
     * ⭐ Round-trip tulis → baca harus mengembalikan material yang sama.
     */
    public function test_write_then_read_round_trip(): void
    {
        $path = $this->dir.'/keys.json';
        $store = KeyStore::fromMKey('ECOPARK', str_repeat("\x33", 48));
        $store->writeToFile($path);

        $loaded = KeyStore::fromFile($path);

        self::assertSame($store->deriver()->derive(), $loaded->deriver()->derive());
    }
}
