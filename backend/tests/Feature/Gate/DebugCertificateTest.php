<?php

namespace Tests\Feature\Gate;

use App\Services\Gate\DebugCertificate;
use App\Services\Gate\KeyMaterial;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ Debug certificate (payload `debug_response` untuk key ceremony).
 *
 * Kontrak dari `MifareTicketing.initEngine(debugResponse)`:
 *   nativeLib.generateDebugCert() -> hex( 3DES-CBC(key=getKeyJNI(), data=getDataJNI()) )
 *   readerLib.activateDebug(ctx, debugResponse)
 */
class DebugCertificateTest extends TestCase
{
    use RefreshDatabase;

    private string $materialPath;

    protected function setUp(): void
    {
        parent::setUp();

        // Terminal + kredensial device (dibutuhkan middleware device.auth).
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        // Material palsu untuk TES — bukan material produksi.
        $this->materialPath = storage_path('app/private/testing-gate-material.json');
        @mkdir(dirname($this->materialPath), 0700, true);
        file_put_contents($this->materialPath, json_encode([
            'key_3des_hex' => str_repeat('414243', 8),   // 24 byte
            'data_hex'     => '303132333435363738394142434445',
        ]));
        @chmod($this->materialPath, 0600);
    }

    protected function tearDown(): void
    {
        @unlink($this->materialPath);
        parent::tearDown();
    }

    public function test_material_requires_24_byte_key(): void
    {
        $path = storage_path('app/private/testing-bad-material.json');
        @mkdir(dirname($path), 0700, true);
        file_put_contents($path, json_encode(['key_3des_hex' => '414243']));

        try {
            (new KeyMaterial($path))->key();
            $this->fail('harus lempar exception untuk kunci bukan 24 byte');
        } catch (\RuntimeException $e) {
            $this->assertStringContainsString('24 byte', $e->getMessage());
        } finally {
            @unlink($path);
        }
    }

    public function test_certificate_is_hex_and_decryptable_with_the_same_key(): void
    {
        $material = new KeyMaterial($this->materialPath);
        $cert = (new DebugCertificate($material))->generate();

        $this->assertMatchesRegularExpression('/^[0-9a-f]+$/', $cert['debug_response']);
        $this->assertNotSame('', $cert['debug_response']);

        // Dekripsi dengan kunci + IV yang sama harus mengembalikan payload asli.
        // ⚠️ openssl_decrypt() 3DES di PHP menambah satu blok -> tidak dipakai di sini.
        $plain = (new \App\Services\Gate\TripleDes($material->key()))
            ->cbcDecrypt(hex2bin($cert['debug_response']), hex2bin($cert['iv_hex']));

        // Data di-pad ke kelipatan 8 (tanpa padding) sebelum dienkripsi.
        $expected = $material->data();
        if (strlen($expected) % 8 !== 0) {
            $expected .= str_repeat("\0", 8 - strlen($expected) % 8);
        }
        $this->assertSame($expected, $plain);
    }

    public function test_certificate_uses_fresh_iv_each_time(): void
    {
        $material = new KeyMaterial($this->materialPath);
        $a = (new DebugCertificate($material))->generate();
        $b = (new DebugCertificate($material))->generate();

        $this->assertNotSame($a['iv_hex'], $b['iv_hex'], 'IV harus acak tiap pemanggilan');
        $this->assertNotSame($a['debug_response'], $b['debug_response']);
    }

    public function test_key_ceremony_returns_real_debug_response_when_material_present(): void
    {
        config(['gate.key_material_file' => $this->materialPath]);

        $body = $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token' => env('SEED_DEVICE_TOKEN'),
            'sn'          => 'SN-GATE01-0001',
        ])->assertOk()->json();

        $this->assertSame('SUCCESS', $body['data']['state']);
        $this->assertNotSame('', $body['data']['debug_response'],
            'debug_response WAJIB berisi payload kunci, bukan string kosong');
        $this->assertMatchesRegularExpression('/^[0-9a-f]+$/', $body['data']['debug_response']);
    }

    public function test_key_ceremony_is_pending_when_material_missing(): void
    {
        config(['gate.key_material_file' => storage_path('app/private/tidak-ada.json')]);

        $body = $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token' => env('SEED_DEVICE_TOKEN'),
            'sn'          => 'SN-GATE01-0001',
        ])->assertOk()->json();

        $this->assertSame('PENDING', $body['data']['state']);
        $this->assertSame('', $body['data']['debug_response']);
    }
}
