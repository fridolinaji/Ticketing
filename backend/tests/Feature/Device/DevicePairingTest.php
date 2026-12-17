<?php

namespace Tests\Feature\Device;

use App\Models\DevicePairingCode;
use App\Models\Merchant;
use App\Models\Terminal;
use App\Models\TerminalType;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Schema;
use Tests\TestCase;

/**
 * ⭐ Provisioning Gerbang Sederhana (Opsi A) — tabel + model pairing code.
 *
 * Plan: `Plan-Provisioning-Gerbang-Sederhana-2026-12-17.md` Fase 1.
 *
 * Fase 1 hanya covers tabel + model. Sifat pairing (hash, kedaluwarsa, sekali
 * dipakai) diuji di Fase 2 (DevicePairingService).
 */
class DevicePairingTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
    }

    // ═══════════════════════════════════════════════════════════════════
    // 1. Tabel ada
    // ═══════════════════════════════════════════════════════════════════

    public function test_tabel_pairing_code_ada(): void
    {
        $this->assertTrue(Schema::hasTable('device_pairing_codes'));
    }

    public function test_tabel_pairing_code_punya_kolom_wajib(): void
    {
        foreach ([
            'merchant_id', 'terminal_id', 'kode_gate', 'code_hash',
            'expires_at', 'consumed_at', 'consumed_by_sn', 'created_by',
        ] as $column) {
            $this->assertTrue(
                Schema::hasColumn('device_pairing_codes', $column),
                "Kolom {$column} harus ada di device_pairing_codes"
            );
        }
    }

    public function test_index_pairing_code_terpasang(): void
    {
        $indexes = DB::select("
            SELECT indexname FROM pg_indexes
            WHERE tablename = 'device_pairing_codes'
        ");
        $names = array_column($indexes, 'indexname');

        $this->assertContains('ix_device_pairing_code_hash', $names);
        $this->assertContains('ix_device_pairing_terminal', $names);
        $this->assertContains('ix_device_pairing_expires', $names);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 2. Model
    // ═══════════════════════════════════════════════════════════════════

    public function test_model_fillable_dan_casts(): void
    {
        $model = new DevicePairingCode();

        $this->assertSame('device_pairing_codes', $model->getTable());

        foreach ([
            'merchant_id', 'terminal_id', 'kode_gate', 'code_hash',
            'expires_at', 'consumed_at', 'consumed_by_sn', 'created_by',
        ] as $field) {
            $this->assertContains($field, $model->getFillable(), "{$field} harus fillable");
        }

        $this->assertSame('datetime', $model->getCasts()['expires_at']);
        $this->assertSame('datetime', $model->getCasts()['consumed_at']);
    }

    public function test_scope_active_hanya_yang_belum_dipakai_dan_belum_kedaluwarsa(): void
    {
        $terminal = $this->gateTerminal('gate-pairing-scope-1');

        // 1) pairing aktif (belum dipakai, belum kedaluwarsa)
        $aktif = DevicePairingCode::create([
            'merchant_id' => $this->merchant->id,
            'terminal_id' => $terminal->id,
            'kode_gate'   => 1,
            'code_hash'   => bcrypt('111111'),
            'expires_at'  => now()->addMinutes(15),
        ]);

        // 2) sudah dipakai
        $dipakai = DevicePairingCode::create([
            'merchant_id' => $this->merchant->id,
            'terminal_id' => $terminal->id,
            'kode_gate'   => 1,
            'code_hash'   => bcrypt('222222'),
            'expires_at'  => now()->addMinutes(15),
            'consumed_at' => now(),
        ]);

        // 3) kedaluwarsa
        $kedaluwarsa = DevicePairingCode::create([
            'merchant_id' => $this->merchant->id,
            'terminal_id' => $terminal->id,
            'kode_gate'   => 1,
            'code_hash'   => bcrypt('333333'),
            'expires_at'  => now()->subMinute(),
        ]);

        $ids = DevicePairingCode::active()->pluck('id')->all();

        $this->assertContains($aktif->id, $ids);
        $this->assertNotContains($dipakai->id, $ids);
        $this->assertNotContains($kedaluwarsa->id, $ids);
    }

    // ── helper ──────────────────────────────────────────────────────────

    /** Terminal bertipe `Gate` (code '2' = Gate di wire contract existing). */
    private function gateTerminal(string $code): Terminal
    {
        $type = TerminalType::where('code', '2')->firstOrFail();

        return Terminal::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_code' => $code],
            [
                'terminal_type_id' => $type->id,
                'name'             => 'Gerbang Pairing Test',
                'bank_code'        => 'BCA',
                'bank_mid'         => 'taman-kyai-langgeng',
                'bank_tid'         => $code,
                'online'           => false,
                'active'           => true,
            ]
        );
    }
}
