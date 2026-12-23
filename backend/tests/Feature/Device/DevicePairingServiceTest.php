<?php

namespace Tests\Feature\Device;

use App\Exceptions\DevicePairingException;
use App\Models\DeviceCredential;
use App\Models\DevicePairingCode;
use App\Models\GateSector;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Services\Device\DevicePairingService;
use App\Services\Gate\DeviceKeyService;
use App\Services\Gate\KeyMaterial;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\Hash;
use Tests\TestCase;

/**
 * ⭐ Provisioning Gerbang Sederhana (Opsi A) — `DevicePairingService`.
 *
 * Plan: `Plan-Provisioning-Gerbang-Sederhana-2026-12-17.md` Fase 2.
 *
 * Yang dikunci di fase ini:
 *  1. ⭐ **Kode pairing disimpan HASH (bcrypt), bukan plaintext** — kode 6 digit
 *     cuma 1 juta kombinasi ⇒ hash polos bisa di-brute-force.
 *  2. ⭐ **Sekali pakai** — `consumed_at` diisi saat ditukar.
 *  3. ⭐ **Kedaluwarsa** — `expires_at` lewat ⇒ pairing ditolak.
 *  4. ⭐ **Device token BARU** di-generate saat pairing ⇒ token lama tidak
 *     dibocorkan, dan device yang baru pairing punya token sendiri.
 *  5. ⭐ **Credential dibuat otomatis** ⇒ pairing menggantikan setup manual.
 *  6. ⭐ **Kode terikat terminal** — device yang scan dengan `kode_gate` lain
 *     DITOLAK (tidak bisa memakai kode gerbang lain).
 *  7. ⭐ **Fail-closed** — mapping ambigu (1 terminal → >1 gate) ditolak.
 */
class DevicePairingServiceTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;

    private DevicePairingService $service;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(ReferenceDataSeeder::class);

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        $this->service = app(DevicePairingService::class);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 1. Terbitkan kode
    // ═══════════════════════════════════════════════════════════════════

    public function test_terbitkan_kode_menyimpan_hash_bukan_plaintext(): void
    {
        $terminal = $this->gateTerminal('gate-pair-issue-1');
        $this->mapToGate($terminal, 101);

        $result = $this->service->issue($terminal->id, (int) $this->merchant->id, 101, null);

        $this->assertMatchesRegularExpression('/^[A-Za-z0-9]{8}$/', $result['code']);
        $this->assertSame('gate-pair-issue-1', $result['terminal_code']);

        $row = DevicePairingCode::where('terminal_id', $terminal->id)->firstOrFail();

        // ⭐ Tidak boleh ada plaintext di DB.
        $this->assertNotSame($result['code'], $row->code_hash);
        $this->assertTrue(Hash::check($result['code'], $row->code_hash));

        // ⭐ Hash bcrypt (awalan $2y$).
        $this->assertStringStartsWith('$2y$', $row->code_hash);
    }

    public function test_terbitkan_kode_berlaku_24_jam(): void
    {
        $terminal = $this->gateTerminal('gate-pair-issue-2');
        $this->mapToGate($terminal, 102);

        $result = $this->service->issue($terminal->id, (int) $this->merchant->id, 102, null);

        $row = DevicePairingCode::where('terminal_id', $terminal->id)->firstOrFail();

        $this->assertTrue($row->expires_at->isFuture());

        // ⭐ Selisih waktu dihitung dari timestamp (Carbon 3 diffInMinutes
        //   bisa negatif ⇒ jangan pakai diffInMinutes langsung).
        // ⭐ 22 Des 2026: TTL 15 menit → **24 JAM** (operator tak perlu
        //   menunggu admin pada jendela 15 menit).
        $selisihDetik = $row->expires_at->getTimestamp() - now()->getTimestamp();

        $this->assertGreaterThanOrEqual(23 * 3600, $selisihDetik);
        $this->assertLessThanOrEqual(24 * 3600, $selisihDetik);
        $this->assertNull($row->consumed_at);
    }

    public function test_terbitkan_kode_gagal_bila_terminal_tidak_ada(): void
    {
        $this->expectException(DevicePairingException::class);

        $this->service->issue(999999, (int) $this->merchant->id, 103, null);
    }

    public function test_terbitkan_kode_gagal_bila_terminal_bertipe_pos(): void
    {
        $type = TerminalType::where('code', '4')->firstOrFail();
        $terminal = Terminal::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_code' => 'pos-pair-issue-3'],
            [
                'terminal_type_id' => $type->id,
                'name' => 'POS Pairing',
                'online' => false,
                'active' => true,
            ]
        );

        $this->expectException(DevicePairingException::class);

        $this->service->issue($terminal->id, (int) $this->merchant->id, 103, null);
    }

    /**
     * ⭐ 23 Des 2026 — terminal bertipe LOKET juga boleh menerbitkan kode pairing.
     *
     * Opsi B: tipe "Loket" (wire contract code 3) jadi tipe一等 untuk alat kasir.
     * Tanpa ini, terminal kasir tak bisa setup lewat panel admin sama sekali.
     */
    public function test_terbitkan_kode_berhasil_bila_terminal_bertipe_loket(): void
    {
        $type = TerminalType::where('code', '3')->firstOrFail();
        $terminal = Terminal::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_code' => 'lok-pair-issue-1'],
            [
                'terminal_type_id' => $type->id,
                'name' => 'Loket Pairing',
                'online' => false,
                'active' => true,
            ]
        );
        $this->mapToGate($terminal, 131);

        $result = $this->service->issue($terminal->id, (int) $this->merchant->id, 131, null);

        $this->assertSame('lok-pair-issue-1', $result['terminal_code']);
        $this->assertSame(131, $result['kode_gate']);
        $this->assertMatchesRegularExpression('/^[A-Za-z0-9]{8}$/', $result['code']);
    }

    public function test_terbitkan_kode_gagal_bila_terminal_belum_dipetakan_ke_gate(): void
    {
        $terminal = $this->gateTerminal('gate-pair-issue-unmapped');

        $this->expectException(DevicePairingException::class);
        $this->expectExceptionMessage('belum dipetakan');

        $this->service->issue($terminal->id, (int) $this->merchant->id, 104, null);
    }

    public function test_terbitkan_kode_gagal_bila_kode_gate_tidak_cocok_dengan_mapping(): void
    {
        $terminal = $this->gateTerminal('gate-pair-issue-mismatch');
        $this->mapToGate($terminal, 105);

        // ⭐ Admin mengetik kode gate yang salah ⇒ pairing DITOLAK (device akan
        //   scan dengan kode yang salah dan tidak akan pernah bisa redeem).
        $this->expectException(DevicePairingException::class);
        $this->expectExceptionMessage('bukan');

        $this->service->issue($terminal->id, (int) $this->merchant->id, 999, null);
    }

    public function test_terbitkan_kode_gagal_bila_mapping_ambigu(): void
    {
        $terminal = $this->gateTerminal('gate-pair-issue-ambigu');
        $this->mapToGate($terminal, 106);
        $this->mapToGate($terminal, 107);

        // ⭐ 1 terminal → 2 gate ⇒ fail-closed.
        $this->expectException(DevicePairingException::class);
        $this->expectExceptionMessage('lebih dari satu');

        $this->service->issue($terminal->id, (int) $this->merchant->id, 106, null);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 2. Tukar kode → kredensial
    // ═══════════════════════════════════════════════════════════════════

    public function test_redeem_kode_collision_gate_shared_ditolak_fail_closed(): void
    {
        $terminalA = $this->gateTerminal('gate-pair-collision-a');
        $terminalB = $this->gateTerminal('gate-pair-collision-b');
        $this->mapToGate($terminalA, 122);
        $this->mapToGate($terminalB, 122);

        $code = '410203';
        foreach ([$terminalA, $terminalB] as $terminal) {
            DevicePairingCode::create([
                'merchant_id' => $this->merchant->id,
                'terminal_id' => $terminal->id,
                'kode_gate' => 122,
                'code_hash' => Hash::make($code),
                'expires_at' => now()->addMinutes(15),
            ]);
        }

        // Collision acak tidak boleh memilih terminal pertama/terakhir.
        try {
            $this->service->redeem(122, $code, 'SN-COLLISION-001');
            $this->fail('Collision pairing harus ditolak fail-closed.');
        } catch (DevicePairingException $e) {
            $this->assertSame(600, $e->pairingCode);
        }

        $this->assertSame(
            2,
            DevicePairingCode::where('kode_gate', 122)->whereNull('consumed_at')->count(),
        );
    }

    public function test_redeem_sukses_mengembalikan_kredensial_lengkap(): void
    {
        $terminal = $this->gateTerminal('gate-pair-redeem-1');
        $this->mapToGate($terminal, 111);

        $issued = $this->service->issue($terminal->id, (int) $this->merchant->id, 111, null);

        $result = $this->service->redeem(111, $issued['code'], 'SN-TEST-001');

        $this->assertSame('gate-pair-redeem-1', $result['terminal_code']);
        $this->assertNotEmpty($result['device_token']);
        $this->assertSame(40, strlen($result['device_token']));
        $this->assertMatchesRegularExpression('/^[0-9A-F]{48}$/', $result['shared_key_hex']);
        $this->assertSame('SN-TEST-001', $result['sn']);
        $this->assertSame(111, $result['kode_gate']);
    }

    public function test_redeem_membuat_credential_otomatis_kalau_belum_ada(): void
    {
        $terminal = $this->gateTerminal('gate-pair-redeem-autocred');
        $this->mapToGate($terminal, 112);

        $this->assertSame(0, DeviceCredential::where('terminal_code', 'gate-pair-redeem-autocred')->count());

        $issued = $this->service->issue($terminal->id, (int) $this->merchant->id, 112, null);
        $result = $this->service->redeem(112, $issued['code'], 'SN-AUTO-001');

        $credential = DeviceCredential::where('terminal_code', 'gate-pair-redeem-autocred')->firstOrFail();

        // ⭐ Pairing menggantikan setup manual ⇒ credential dibuat sendiri.
        $this->assertTrue($credential->verifyToken($result['device_token']));
        $this->assertSame('SN-AUTO-001', $credential->sn);
    }

    public function test_redeem_menandai_kode_sudah_dipakai(): void
    {
        $terminal = $this->gateTerminal('gate-pair-redeem-2');
        $this->mapToGate($terminal, 113);

        $issued = $this->service->issue($terminal->id, (int) $this->merchant->id, 113, null);
        $this->service->redeem(113, $issued['code'], 'SN-TEST-002');

        $row = DevicePairingCode::where('terminal_id', $terminal->id)->firstOrFail();
        $this->assertNotNull($row->consumed_at);
        $this->assertSame('SN-TEST-002', $row->consumed_by_sn);
    }

    public function test_kegagalan_shared_key_membatalkan_consumption_dan_credential(): void
    {
        $terminal = $this->gateTerminal('gate-pair-redeem-atomic');
        $this->mapToGate($terminal, 121);
        $issued = $this->service->issue($terminal->id, (int) $this->merchant->id, 121, null);

        $keys = \Mockery::mock(DeviceKeyService::class, [app(KeyMaterial::class)]);
        $keys->shouldReceive('exportHex')->once()->andThrow(new \RuntimeException('key export failed'));
        $failingService = new DevicePairingService($keys);

        try {
            $failingService->redeem(121, $issued['code'], 'SN-ATOMIC-001');
            $this->fail('Pairing harus melempar error bila shared key gagal dibuat.');
        } catch (\RuntimeException $e) {
            $this->assertSame('key export failed', $e->getMessage());
        }

        // ⭐ Gagal di tengah jalan tidak menghabiskan kode atau meninggalkan
        //   credential/token setengah jadi.
        $row = DevicePairingCode::where('terminal_id', $terminal->id)->firstOrFail();
        $this->assertNull($row->consumed_at);
        $this->assertDatabaseMissing('device_credentials', [
            'merchant_id' => $this->merchant->id,
            'terminal_code' => $terminal->terminal_code,
        ]);
    }

    public function test_redeem_kode_sudah_dipakai_ditolak(): void
    {
        $terminal = $this->gateTerminal('gate-pair-redeem-3');
        $this->mapToGate($terminal, 114);

        $issued = $this->service->issue($terminal->id, (int) $this->merchant->id, 114, null);
        $this->service->redeem(114, $issued['code'], 'SN-TEST-003');

        // ⭐ Sekali pakai — kode yang sama DITOLAK.
        $this->expectException(DevicePairingException::class);
        $this->service->redeem(114, $issued['code'], 'SN-TEST-003');
    }

    public function test_redeem_kode_salah_ditolak(): void
    {
        $terminal = $this->gateTerminal('gate-pair-redeem-4');
        $this->mapToGate($terminal, 115);

        $this->service->issue($terminal->id, (int) $this->merchant->id, 115, null);

        $this->expectException(DevicePairingException::class);
        $this->service->redeem(115, '000000', 'SN-TEST-004');
    }

    public function test_redeem_kode_kedaluwarsa_ditolak(): void
    {
        $terminal = $this->gateTerminal('gate-pair-redeem-5');
        $this->mapToGate($terminal, 116);

        $issued = $this->service->issue($terminal->id, (int) $this->merchant->id, 116, null);

        // Paksa kedaluwarsa.
        DevicePairingCode::where('terminal_id', $terminal->id)
            ->update(['expires_at' => now()->subMinute()]);

        $this->expectException(DevicePairingException::class);
        $this->service->redeem(116, $issued['code'], 'SN-TEST-005');
    }

    public function test_redeem_dengan_kode_gate_berbeda_ditolak(): void
    {
        $terminalA = $this->gateTerminal('gate-pair-redeem-a');
        $terminalB = $this->gateTerminal('gate-pair-redeem-b');
        $this->mapToGate($terminalA, 117);
        $this->mapToGate($terminalB, 118);

        $issued = $this->service->issue($terminalA->id, (int) $this->merchant->id, 117, null);

        // ⭐ Kode terminal A dipakai device yang menycan gate B ⇒ DITOLAK.
        $this->expectException(DevicePairingException::class);
        $this->service->redeem(118, $issued['code'], 'SN-TEST-006');
    }

    public function test_redeem_membuat_token_baru_dan_tidak_membocorkan_token_lama(): void
    {
        $terminal = $this->gateTerminal('gate-pair-token-1');
        $this->mapToGate($terminal, 119);

        $credential = $this->deviceCredential($terminal, 'TOKEN-LAMA-SEKALI');

        $issued = $this->service->issue($terminal->id, (int) $this->merchant->id, 119, null);
        $result = $this->service->redeem(119, $issued['code'], 'SN-TEST-008');

        $this->assertNotSame('TOKEN-LAMA-SEKALI', $result['device_token']);

        // ⭐ Token LAMA tidak boleh berlaku lagi.
        $this->assertFalse($credential->fresh()->verifyToken('TOKEN-LAMA-SEKALI'));
        $this->assertTrue($credential->fresh()->verifyToken($result['device_token']));
    }

    public function test_shared_key_dipakai_yang_sama_dengan_device_key_service(): void
    {
        $terminal = $this->gateTerminal('gate-pair-key-1');
        $this->mapToGate($terminal, 120);

        $credential = $this->deviceCredential($terminal);

        $issued = $this->service->issue($terminal->id, (int) $this->merchant->id, 120, null);
        $result = $this->service->redeem(120, $issued['code'], 'SN-TEST-009');

        $expected = app(DeviceKeyService::class)->exportHex($credential->fresh());

        $this->assertSame($expected, $result['shared_key_hex']);
    }

    // ── helper ──────────────────────────────────────────────────────────

    private function gateTerminal(string $code): Terminal
    {
        $type = TerminalType::where('code', '2')->firstOrFail();

        return Terminal::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_code' => $code],
            [
                'terminal_type_id' => $type->id,
                'name' => 'Gerbang Pairing Test',
                'bank_code' => 'BCA',
                'bank_mid' => 'taman-kyai-langgeng',
                'bank_tid' => $code,
                'online' => false,
                'active' => true,
            ]
        );
    }

    /** Petakan terminal → sektor (kode_gate). */
    private function mapToGate(Terminal $terminal, int $kodeGate): void
    {
        $product = Product::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'code' => 'WHA-PAIR-'.$kodeGate],
            [
                'name' => 'Wahana Pairing '.$kodeGate,
                'product_type' => 'wahana',
                'price' => 50000,
                'active' => true,
            ]
        );

        ProductPrice::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'product_id' => $product->id, 'price_type' => 'default'],
            ['price' => 50000, 'effective_from' => today()]
        );

        $sector = ProductSector::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'kode_gate' => $kodeGate],
            [
                'product_id' => $product->id,
                'sector_name' => 'Sektor Pairing '.$kodeGate,
                'quota_number' => 50,
                'active' => true,
            ]
        );

        GateSector::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_id' => $terminal->id, 'product_sector_id' => $sector->id],
            ['quota_number' => 50]
        );
    }

    private function deviceCredential(Terminal $terminal, ?string $token = null): DeviceCredential
    {
        return DeviceCredential::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_code' => $terminal->terminal_code],
            [
                'terminal_id' => $terminal->id,
                'token_hash' => Hash::make($token ?? 'TOKEN-AWAL'),
                'debug_token_hash' => Hash::make($token ?? 'TOKEN-AWAL'),
                'sn' => 'SN-'.strtoupper(substr(md5($terminal->terminal_code), 0, 8)),
                'enable_mdd_card' => true,
            ]
        );
    }
}
