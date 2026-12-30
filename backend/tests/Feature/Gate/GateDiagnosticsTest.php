<?php

namespace Tests\Feature\Gate;

use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐⭐⭐ LAPORAN DIAGNOSIS PERANGKAT GATE (30 Des 2026).
 *
 * ⭐⭐⭐ Latar belakang:
 *
 * Gate asli Decard P18Q **tidak bisa dipakai ADB lewat USB** — port USB-nya
 * tertutup. Akibatnya teknisi **tidak bisa** menjalankan `adb shell` untuk
 * melihat apa yang sebenarnya terjadi di port serial palang.
 *
 * ⇒ Solusi: app gate mendiagnosis dirinya sendiri, lalu mengirim laporannya
 * ke endpoint ini lewat kanal WiFi yang sudah dipakai device.
 *
 * Yang dikunci test ini:
 *  1. Tanpa device token ⇒ **401** (auth wajib).
 *  2. Laporan kosong ⇒ **ditolak** (kode bisnis 600) & TIDAK menulis jejak.
 *  3. Laporan valid ⇒ baris `audit_logs` tertulis dengan action
 *     `gate.diagnostics` (entity_type `gate`, actor_type `device`).
 *  4. **Terminal & SN diambil dari kredensial device**, bukan dari payload
 *     (anti cross-tenant) — payload terminal yang beda diabaikan.
 *  5. Laporan dipotong pada batas panjang ⇒ tidak meledakkan audit_logs.
 */
class GateDiagnosticsTest extends TestCase
{
    use RefreshDatabase;

    /** ⭐ Action yang dipakai audit logger untuk laporan diagnosa. */
    private const ACTION = 'gate.diagnostics';

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
    }

    private function devicePost(string $path, array $payload = [])
    {
        return $this->postJson($path, array_merge([
            'debug_token' => env('SEED_DEVICE_TOKEN'),
        ], $payload));
    }

    public function test_tanpa_token_ditolak(): void
    {
        $this->postJson('/dolan/v1/gate/diagnostics', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'report' => 'probe',
        ])->assertStatus(401);

        $this->assertSame(
            0,
            DB::table('audit_logs')->where('action', self::ACTION)->count(),
        );
    }

    public function test_laporan_kosong_ditolak_dan_tidak_ada_jejak(): void
    {
        $body = $this->devicePost('/dolan/v1/gate/diagnostics', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'report' => '   ',
        ])->assertOk()->json();

        $this->assertSame(600, $body['response']['code']);
        $this->assertSame(
            0,
            DB::table('audit_logs')->where('action', self::ACTION)->count(),
        );
    }

    public function test_laporan_tertulis_di_audit(): void
    {
        $laporan = "OPEN=GAGAL (FileNotFoundException: /dev/ttyS2 (Permission denied))\n"
            . "RESPON=(kosong)";

        $body = $this->devicePost('/dolan/v1/gate/diagnostics', [
            'report' => $laporan,
        ])->assertOk()->json();

        $this->assertSame(200, $body['response']['code']);
        $this->assertTrue($body['data']['recorded']);

        $row = DB::table('audit_logs')->where('action', self::ACTION)->first();

        $this->assertNotNull($row);
        $this->assertSame('device', $row->actor_type);
        $this->assertSame('gate', $row->entity_type);

        $meta = json_decode((string) $row->after_data, true);
        $this->assertSame('REPORT', $meta['state']);
        $this->assertSame('device_diagnostics', $meta['reason']);
        $this->assertSame('pos-taman-kyai-langgeng-1-0051', $meta['terminal_code']);
        // ⭐ Laporan mentah harus utuh — ini bukti untuk teknisi.
        $this->assertStringContainsString('Permission denied', $meta['report']);
    }

    public function test_terminal_lain_ditolak_middleware_sebelum_kontroller(): void
    {
        // ⭐⭐⭐ Middleware `device.auth` menolak payload `terminal` yang
        // berbeda dari kredensial device ⇒ **401 fail-closed** dan TIDAK ada
        // jejak yang ditulis. Ini bukan "diabaikan" — ini DITOLAK.
        $this->devicePost('/dolan/v1/gate/diagnostics', [
            'terminal' => 'TERMINAL-LAIN-SEKALI',
            'report' => 'probe',
        ])->assertStatus(401);

        $this->assertSame(
            0,
            DB::table('audit_logs')->where('action', self::ACTION)->count(),
        );
    }

    public function test_terminal_dan_sn_diambil_dari_kredensial(): void
    {
        // ⭐ Payload TANPA identitas ⇒ server isi terminal & SN dari
        // kredensial yang sudah terautentikasi.
        $this->devicePost('/dolan/v1/gate/diagnostics', [
            'report' => 'probe',
        ])->assertOk();

        $row = DB::table('audit_logs')->where('action', self::ACTION)->first();

        $this->assertNotNull($row);
        $meta = json_decode((string) $row->after_data, true);
        $this->assertSame('pos-taman-kyai-langgeng-1-0051', $meta['terminal_code']);
        $this->assertNotSame('', (string) $meta['sn']);
    }

    public function test_sn_mismatch_ditolak(): void
    {
        // ⭐ SN perangkat lain ⇒ 401 (menutup "token A dipakai device B").
        $this->devicePost('/dolan/v1/gate/diagnostics', [
            'sn' => 'ANDROID-SN-LAIN',
            'report' => 'probe',
        ])->assertStatus(401);

        $this->assertSame(
            0,
            DB::table('audit_logs')->where('action', self::ACTION)->count(),
        );
    }

    public function test_merchant_ikut_terminal_device(): void
    {
        $terminal = DB::table('terminals')
            ->where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')
            ->first();

        $this->devicePost('/dolan/v1/gate/diagnostics', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'report' => 'probe',
        ])->assertOk();

        $row = DB::table('audit_logs')->where('action', self::ACTION)->first();

        $this->assertNotNull($row);
        $this->assertSame((int) $terminal->merchant_id, (int) $row->merchant_id);
    }

    public function test_laporan_dipotong_pada_batas_panjang(): void
    {
        $panjang = str_repeat('X', 100_000);

        $this->devicePost('/dolan/v1/gate/diagnostics', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'report' => $panjang,
        ])->assertOk();

        $row = DB::table('audit_logs')->where('action', self::ACTION)->first();

        $this->assertNotNull($row);
        $meta = json_decode((string) $row->after_data, true);
        $this->assertLessThanOrEqual(60_000, mb_strlen($meta['report']));
    }
}
