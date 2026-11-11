<?php

namespace Tests\Feature;

use Tests\TestCase;

/**
 * Integritas file .env.
 *
 * ⭐ Kasus nyata yang ditemukan: password mengandung `#` pada .env TANPA kutip
 * -> parser Dotenv menganggap sisanya komentar -> nilai yang dibaca Laravel lebih pendek
 * dari nilai aslinya. Login seeder & test tetap "cocok" karena keduanya membaca
 * nilai yang sama (sudah terpotong) — jadi test biasa TIDAK menangkapnya.
 *
 * Test ini membandingkan nilai **mentah file** dengan nilai yang dibaca Laravel.
 */
class EnvIntegrityTest extends TestCase
{
    public function test_seed_admin_password_is_not_truncated_by_dotenv(): void
    {
        $envPath = base_path('.env');
        $this->assertFileExists($envPath);

        $raw = null;
        foreach (file($envPath, FILE_IGNORE_NEW_LINES) as $line) {
            if (str_starts_with(trim($line), 'SEED_ADMIN_PASSWORD=')) {
                $raw = trim(substr(trim($line), strlen('SEED_ADMIN_PASSWORD=')));
                break;
            }
        }

        $this->assertNotNull($raw, 'SEED_ADMIN_PASSWORD harus ada di .env');

        // Nilai mentah harus bisa dibaca utuh oleh Laravel.
        $value = env('SEED_ADMIN_PASSWORD');
        $this->assertNotNull($value);
        $this->assertSame(
            trim($raw, '"\''),
            $value,
            'Nilai SEED_ADMIN_PASSWORD di .env terpotong (kemungkinan karakter # sebagai komentar).'
        );
        $this->assertGreaterThanOrEqual(24, strlen($value), 'password minimal 24 karakter');
    }

    public function test_no_env_value_contains_hash_comment_hazard(): void
    {
        foreach (['DB_PASSWORD', 'SEED_ADMIN_PASSWORD'] as $key) {
            $value = env($key);
            if ($value === null) {
                continue;
            }
            $this->assertStringNotContainsString('#', $value, "{$key} mengandung '#' yang bisa jadi komentar .env");
        }
    }

    public function test_env_file_is_not_world_readable(): void
    {
        $mode = substr(sprintf('%o', fileperms(base_path('.env'))), -3);
        $this->assertSame('600', $mode, ".env harus mode 600, sekarang {$mode}");
    }
}
