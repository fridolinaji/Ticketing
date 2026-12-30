<?php

namespace Tests\Feature\Device;

use App\Http\Controllers\Api\Gate\GateBarrierController;
use App\Models\DeviceCredential;
use App\Models\Terminal;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;
use Tests\TestCase;

/**
 * ⭐⭐⭐ **Terminal WAJIB berasal dari kredensial device** (30 Des 2026).
 *
 * ⭐⭐⭐ Latar belakang (bukti, bukan asumsi):
 *
 *  1. Di DB ada kredensial **duplikat per device**: satu perangkat Gate
 *     P18Q (SN `ANDROID-3C9B993865BF28FB`) terdaftar ke **dua** terminal
 *     ⇒ id 18 `GATE_01` (terminal 27) dan id 21 `GTE-03` (terminal 44).
 *  2. `deviceTokenCandidates()` memakai `upper(sn) = upper(?)` ⇒ **dua
 *     kandidat** ⇒ token dicek bcrypt 2× ⇒ `card/deduct` butuh 3,5–4,2
 *     detik per request (terukur di access log IIS).
 *  3. `AuthenticateDevice` **mengambil terminal dari payload** dan tidak
 *     pernah memvalidasinya terhadap kredensial yang berhasil
 *     diautentikasi ⇒ device boleh deduct ke **gerbang lain** ⇒
 *     bucket saldo salah ⇒ "saldo tidak cukup" ⇒ **palang tidak terbuka**,
 *     dan itu juga **celah lintas-tenant**.
 *
 * Kontrak yang dikunci test ini:
 *  · terminal yang dipakai **harus** milik kredensial yang diautentikasi;
 *  · payload terminal yang **beda** ⇒ **401 fail-closed**;
 *  · kredensial dengan SN sama tapi terminal berbeda **tidak** boleh saling
 *    tertukar (resolve harus unik per terminal).
 */
class DeviceTerminalBindingTest extends TestCase
{
    use RefreshDatabase;

    /** Token milik kredensial A (terminal `GATE-01`). */
    private const TOKEN_A = 'uji-token-kredensial-a-9f3c1a';

    /** Token milik kredensial B (terminal `GTE-03`), SN sama & beda kapitalisasi. */
    private const TOKEN_B = 'uji-token-kredensial-b-7d5e2b';

    /** SN yang dipakai kedua kredensial (sama persis, beda kapitalisasi). */
    private const SN_GATE = 'ANDROID-3C9B993865BF28FB';

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
    }

    /**
     * ⭐ Buat terminal gate dengan kode tertentu (meniru terminal seed).
     *
     * Seeder referensi hanya membuat satu terminal
     * (`pos-taman-kyai-langgeng-1-0051`), sedangkan kasus dunia nyata punya
     * **dua** terminal untuk **satu** perangkat Gate (`GATE-01` + `GTE-03`).
     */
    private function makeTerminal(string $terminalCode, string $name): Terminal
    {
        $seed = Terminal::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();

        return Terminal::updateOrCreate(
            ['merchant_id' => $seed->merchant_id, 'terminal_code' => $terminalCode],
            [
                'outlet_id'        => $seed->outlet_id,
                'terminal_type_id' => $seed->terminal_type_id,
                'name'             => $name,
                'bank_code'        => 'BCA',
                'bank_mid'         => 'taman-kyai-langgeng',
                'bank_tid'         => $terminalCode,
                'online'           => false,
                'active'           => true,
            ],
        );
    }

    /**
     * Buat kredensial device untuk terminal tertentu.
     *
     * @param string $terminalCode Kode terminal (dibuat otomatis bila belum ada).
     */
    private function makeCredential(string $terminalCode, string $token, string $sn): DeviceCredential
    {
        $terminal = Terminal::where('terminal_code', $terminalCode)->first()
            ?? $this->makeTerminal($terminalCode, 'Gerbang '.$terminalCode);

        return DeviceCredential::updateOrCreate(
            [
                'merchant_id'   => $terminal->merchant_id,
                'terminal_code' => $terminalCode,
            ],
            [
                'terminal_id'      => $terminal->id,
                'token_hash'       => Hash::make($token),
                'debug_token_hash' => Hash::make($token),
                'debug_token'      => null,
                'sn'               => $sn,
                'imei'             => '000000000000000',
                'enable_mdd_card'  => true,
                'created_at'       => now(),
                'updated_at'       => now(),
            ],
        );
    }

    /** Endpoint Device-auth yang paling ringan untuk uji middleware. */
    private function postBarrier(string $terminal, string $token): \Illuminate\Testing\TestResponse
    {
        return $this->postJson('/dolan/v1/gate/barrier-event', [
            'debug_token' => $token,
            'terminal'    => $terminal,
            'event'       => GateBarrierController::ACTION_MANUAL_OPEN,
            'ok'          => true,
        ]);
    }

    public function test_payload_terminal_beda_dari_kredensial_ditolak_401(): void
    {
        $this->makeCredential('GATE-01', self::TOKEN_A, self::SN_GATE);
        $this->makeCredential('GTE-03', self::TOKEN_B, self::SN_GATE);

        // ⭐ Token A (kredensial GATE-01) tapi payload menyebut GTE-03.
        //
        // Kandidat kredensial untuk GTE-03 = credential GTE-03 (satu-satunya).
        // Token A bukan token itu ⇒ **token tidak valid untuk terminal ini**
        // ⇒ 401 fail-closed.
        $this->postBarrier('GTE-03', self::TOKEN_A)
            ->assertStatus(401)
            ->assertJsonPath('response.message', 'Terminal does not match device credential');

        // ⭐ Dan TIDAK boleh ada jejak palang yang bocor dari percobaan ditolak.
        $this->assertSame(
            0,
            DB::table('audit_logs')->where('action', GateBarrierController::ACTION_MANUAL_OPEN)->count(),
        );
    }

    /**
     * ⭐⭐⭐ Terminal yang diklaim **tidak punya kredensial untuk perangkat ini**
     * ⇒ 401 dengan pesan "terminal tidak cocok" (30 Des 2026).
     *
     * Ini kondisi nyata di Gate P18Q: satu perangkat punya 2 kredensial
     * (`GATE-01` id 18 + `GTE-03` id 21). Kalau perangkat mengklaim terminal
     * yang tidak terdaftar padanya, server harus menolak dengan pesan yang
     * JELAS — bukan "token salah" (yang membuat teknisi mengira tokennya
     * rusak).
     */
    public function test_terminal_tanpa_kredensial_untuk_sn_ditolak(): void
    {
        $this->makeCredential('GATE-01', self::TOKEN_A, self::SN_GATE);
        // Terminal YU-99 dibuat TANPA kredensial.
        $this->makeTerminal('YU-99', 'Gerbang Tanpa Kredensial');

        $resp = $this->postJson('/dolan/v1/gate/barrier-event', [
            'debug_token' => self::TOKEN_A,
            'terminal'    => 'YU-99',
            'sn'          => self::SN_GATE,
            'event'       => GateBarrierController::ACTION_MANUAL_OPEN,
            'ok'          => true,
        ])->assertStatus(401);

        $this->assertSame(
            'Terminal does not match device credential',
            (string) $resp->json('response.message'),
        );
    }

    public function test_terminal_sesuai_kredensial_diterima(): void
    {
        $this->makeCredential('GATE-01', self::TOKEN_A, self::SN_GATE);
        $this->makeCredential('GTE-03', self::TOKEN_B, self::SN_GATE);

        $this->postBarrier('GATE-01', self::TOKEN_A)->assertOk();
        $this->postBarrier('GTE-03', self::TOKEN_B)->assertOk();
    }

    public function test_token_b_resolve_ke_kredensial_b_bukan_a(): void
    {
        $credA = $this->makeCredential('GATE-01', self::TOKEN_A, self::SN_GATE);
        $credB = $this->makeCredential('GTE-03', self::TOKEN_B, strtolower(self::SN_GATE));

        // ⭐ Kedua kredensial punya SN yang sama (beda kapitalisasi) — persis
        //   kondisi di DB produksi. Resolve harus **unik per terminal**.
        $this->assertNotSame($credA->id, $credB->id);
        $this->assertSame(
            2,
            DeviceCredential::whereRaw('upper(sn) = upper(?)', [self::SN_GATE])->count(),
        );

        // Token B + terminal B ⇒ 200 dan terminal yang dipakai = GTE-03.
        $this->postBarrier('GTE-03', self::TOKEN_B)->assertOk();

        $row = DB::table('audit_logs')->where('action', GateBarrierController::ACTION_MANUAL_OPEN)->first();
        $this->assertNotNull($row);
        // ⭐ `audit_logs` menyimpan detail di `after_data` (JSONB), bukan `meta`.
        $isi = (string) ($row->after_data ?? '');
        $this->assertStringContainsString('GTE-03', $isi);
        $this->assertStringNotContainsString('GATE-01', $isi);
    }

    /**
     * ⭐⭐⭐ Token device milik kredensial A TIDAK boleh dipakai untuk
     *terminal/device lain yang punya SN berbeda (30 Des 2026, 21:40).
     *
     * Lubang yang ditutup: sebelumnya ada "wide scan" — kalau kandidat
     * sempit (SN/terminal) gagal, server memindai **sampai 50 kredensial**
     * lain dan mencocokkan token ⇒ device bisa autentikasi memakai
     * identitas device LAIN (lintas-kredensial). Selain jadi celah
     * keamanan, pemindaian itu juga **10 detik** per request
     * (terukur 10.358 ms di Gate asli).
     *
     * Sekarang: kalau request membawa `sn`/`terminal`, kandidat sempit
     * sudah mencakup kredensial yang sah ⇒ wide scan dilewati ⇒ token
     * milik device lain **ditolak**.
     */
    public function test_token_device_ditolak_bila_sn_tidak_cocok(): void
    {
        $this->makeCredential('GATE-01', self::TOKEN_A, self::SN_GATE);
        $this->makeCredential('GTE-03', self::TOKEN_B, self::SN_GATE);

        // Token A (SN GATE) dikirim dengan SN device LAIN.
        $resp = $this->postJson('/dolan/v1/gate/barrier-event', [
            'debug_token' => self::TOKEN_A,
            'terminal'    => 'GATE-01',
            'sn'          => 'ANDROID-SN-PERANGKAT-LAIN',
            'event'       => GateBarrierController::ACTION_MANUAL_OPEN,
            'ok'          => true,
        ])->assertStatus(401);

        $this->assertSame(
            'Invalid device token',
            (string) $resp->json('response.message'),
        );

        $this->assertSame(
            0,
            DB::table('audit_logs')->where('action', GateBarrierController::ACTION_MANUAL_OPEN)->count(),
        );
    }

    /**
     * ⭐⭐⭐ Token yang salah ⇒ pesan harus menyebut TOKEN, bukan terminal.
     *
     * Kredensial bisa datang dari fallback (SN/terminal) tanpa token yang
     * cocok. Kalau pesan meng blames "terminal tidak cocok", teknisi akan
     * salah mengira masalahnya konfigurasi terminal.
     */
    public function test_token_salah_memberi_pesan_token_tidak_valid(): void
    {
        $this->makeCredential('GATE-01', self::TOKEN_A, self::SN_GATE);

        $resp = $this->postJson('/dolan/v1/gate/barrier-event', [
            'debug_token' => 'token-palsu-123456',
            'terminal'    => 'GATE-01',
            'sn'          => self::SN_GATE,
            'event'       => GateBarrierController::ACTION_MANUAL_OPEN,
            'ok'          => true,
        ])->assertStatus(401);

        $this->assertSame(
            'Invalid device token',
            (string) $resp->json('response.message'),
        );
    }

    public function test_payload_tanpa_terminal_memakai_terminal_kredensial(): void
    {
        $this->makeCredential('GATE-01', self::TOKEN_A, self::SN_GATE);

        // Tanpa `terminal` di payload ⇒ server memakai terminal dari kredensial.
        $resp = $this->postJson('/dolan/v1/gate/barrier-event', [
            'debug_token' => self::TOKEN_A,
            'event'       => GateBarrierController::ACTION_MANUAL_OPEN,
            'ok'          => true,
        ])->assertOk();

        $row = DB::table('audit_logs')->where('action', GateBarrierController::ACTION_MANUAL_OPEN)->first();
        $this->assertNotNull($row);
        $isi = (string) ($row->after_data ?? '');
        $this->assertStringContainsString('GATE-01', $isi);
    }
}
