<?php

namespace Tests\Feature\Gate;

use App\Models\DeviceCredential;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;
use Tests\TestCase;

/**
 * ⭐ F6.7 (item 5 `Key-Ceremony-Native.md` §7) — `debug_token` TIDAK lagi plaintext.
 *
 * Kenapa: `debug_token` adalah kredensial device. Kalau tersimpan plaintext,
 * bocornya isi DB = seluruh device bisa diautentikasi sebagai device.
 *
 * Aturan:
 *  - Device yang token-nya sudah di-hash → tetap bisa auth (bcrypt, `Hash::check`).
 *  - Device lama yang token-nya masih plaintext → **tetap bisa auth** (tanpa downtime)
 *    dan langsung di-upgrade ke hash saat pertama kali dipakai (lazy re-hash).
 *  - Setelah di-hash, plaintext **tidak lagi** tersimpan di DB.
 *  - Token salah → ditolak.
 */
class DebugTokenHashTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
    }

    private function credential(): DeviceCredential
    {
        return DeviceCredential::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();
    }

    /**
     * Token asli device.
     *
     * ⭐ sejak F6.7 seeder menyimpan `debug_token` sebagai HASH → nilai
     *   plaintext tidak ada di DB. Test skenario legacy harus mem-PRAWAY
     *   kondisi lama (plaintext) secara eksplisit.
     */
    private function token(): string
    {
        return (string) env('SEED_DEVICE_TOKEN');
    }

    /**
     * Simulasikan device LAMA: `debug_token` masih plaintext.
     */
    private function makeLegacyPlaintext(): DeviceCredential
    {
        $credential = $this->credential();
        $credential->forceFill([
            'debug_token'      => $this->token(),
            'debug_token_hash' => null,
        ])->save();

        return $credential;
    }

    public function test_debug_token_sudah_di_hash_tetap_bisa_auth(): void
    {
        $credential = $this->credential();
        $token = $this->token();

        // Simulasikan kondisi SETELAH migrasi: hanya hash yang tersimpan.
        $credential->forceFill([
            'debug_token_hash' => Hash::make($token),
            'debug_token'      => null,
        ])->save();

        $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token'     => $token,
            'sn'              => 'TN03201E40006',
            'enable_mdd_card' => 1,
        ])->assertOk();
    }

    public function test_debug_token_plaintext_lama_tetak_bisa_auth(): void
    {
        $this->makeLegacyPlaintext();
        $token = $this->token();

        $this->assertNotSame('', $token, 'Token device harus ada.');

        $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token'     => $token,
            'sn'              => 'TN03201E40006',
            'enable_mdd_card' => 1,
        ])->assertOk();
    }

    public function test_plaintext_di_hapus_setelah_dipakai_lazy_rehash(): void
    {
        $credential = $this->makeLegacyPlaintext();
        $token = $this->token();

        $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token' => $token,
            'sn'          => 'TN03201E40006',
        ])->assertOk();

        $fresh = $credential->fresh();

        $this->assertNull($fresh->debug_token, '⭐ Plaintext debug_token tidak boleh tersisa setelah dipakai.');
        $this->assertNotNull($fresh->debug_token_hash, 'Hash harus tersimpan.');
        $this->assertTrue(Hash::check($token, $fresh->debug_token_hash), 'Hash harus cocok dengan token asli.');
    }

    public function test_token_salah_ditolak(): void
    {
        $credential = $this->credential();
        $token = $this->token();

        $credential->forceFill([
            'debug_token_hash' => Hash::make($token),
            'debug_token'      => null,
        ])->save();

        $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token' => 'token-yang-salah',
            'sn'          => 'TN03201E40006',
        ])->assertUnauthorized();
    }

    public function test_lookup_hanya_dengan_token_tanpa_sn_tetap_berhasil(): void
    {
        $credential = $this->credential();
        $token = $this->token();

        $credential->forceFill([
            'debug_token_hash' => Hash::make($token),
            'debug_token'      => null,
        ])->save();

        // Tanpa `sn` → device harus tetap ditemukan lewat token.
        $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token' => $token,
        ])->assertOk();
    }

    public function test_migrasi_men_backfill_plaintext_lama(): void
    {
        // INSERT baris seperti kondisi SEBELUM migrasi (plaintext, tanpa hash).
        DB::table('device_credentials')->insert([
            'merchant_id'   => $this->credential()->merchant_id,
            'terminal_code' => 'GATE-LEGACY-01',
            'sn'            => 'SN-LEGACY-01',
            'debug_token'   => 'token-legacy-plaintext',
            'token_hash'    => hash('sha256', 'x'),
            'created_at'    => now(),
            'updated_at'    => now(),
        ]);

        $row = DB::table('device_credentials')->where('terminal_code', 'GATE-LEGACY-01')->first();
        $this->assertNotNull($row->debug_token);
        $this->assertNull($row->debug_token_hash);

        // Jalankan logika backfill yang sama dengan migrasi.
        // (Device hasil seeder juga masih plaintext → ikut ter-backfill.)
        $count = (new \App\Services\Gate\DebugTokenHasher())->backfill();
        $this->assertGreaterThanOrEqual(1, $count, 'Backfill harus memproses baris legacy.');

        $row = DB::table('device_credentials')->where('terminal_code', 'GATE-LEGACY-01')->first();

        $this->assertNull($row->debug_token, 'Plaintext harus dibersihkan oleh backfill.');
        $this->assertNotNull($row->debug_token_hash);
        $this->assertTrue(Hash::check('token-legacy-plaintext', $row->debug_token_hash));
    }
}
