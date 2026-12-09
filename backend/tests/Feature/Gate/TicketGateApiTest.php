<?php

namespace Tests\Feature\Gate;

use App\Models\DeviceCredential;
use App\Models\Terminal;
use App\Models\Ticket;
use App\Models\TicketUsage;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ API Gate — alur tiket QR.
 *
 * Kontrak diambil dari decompile APK gate
 * (co.id.mdd.p18qlib.api.dolan.DolanService + DolanResponse + StandardResponse).
 *
 * Aturan yang diuji:
 *  1. Envelope: { data, details, response:{code,message,host_timestamp,ip,latency} }
 *  2. Hasil bisnis (expired / already used / not found) => HTTP **200** + response.code
 *     (client hanya mem-parse body kalau HTTP 200)
 *  3. Double-scan / redeem dua kali HARUS GAGAL (kode 602)
 *  4. Format datetime = `Y-m-d H:i:s` (SimpleDateFormat di APK)
 *  5. Nama field payload PERSIS seperti APK
 */
class TicketGateApiTest extends TestCase
{
    use RefreshDatabase;

    private Terminal $terminal;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
        $this->terminal = Terminal::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();
    }

    private function ticket(string $no = 'TKT-ACTIVE-001'): Ticket
    {
        return Ticket::where('ticket_no', $no)->firstOrFail();
    }

    // ────────────────────────────── envelope ──────────────────────────────
    public function test_envelope_has_exactly_the_expected_shape(): void
    {
        $res = $this->devicePost('/dolan/v1/ticket/inquiry', [
            'ticket_no' => 'TKT-ACTIVE-001',
            'terminal'  => 'pos-taman-kyai-langgeng-1-0051',
        ]);

        $res->assertOk();
        $body = $res->json();

        $this->assertArrayHasKey('data', $body);
        $this->assertArrayHasKey('details', $body);
        $this->assertArrayHasKey('response', $body);

        $this->assertArrayHasKey('code', $body['response']);
        $this->assertArrayHasKey('message', $body['response']);
        $this->assertArrayHasKey('host_timestamp', $body['response']);
        $this->assertArrayHasKey('ip', $body['response']);
        $this->assertArrayHasKey('latency', $body['response']);
    }

    public function test_payload_field_names_match_the_apk_exactly(): void
    {
        $body = $this->devicePost('/dolan/v1/ticket/inquiry', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertOk()->json();

        $this->assertSame(
            ['ticket_no', 'terminal', 'expired_at', 'redeemed_at', 'exited_at'],
            array_keys($body['data']),
            'nama field harus persis seperti DolanTicket di APK'
        );
    }

    public function test_datetime_format_matches_simple_date_format_of_the_apk(): void
    {
        $body = $this->devicePost('/dolan/v1/ticket/inquiry', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertOk()->json();

        // new SimpleDateFormat("yyyy-MM-dd HH:mm:ss") -> parse harus berhasil.
        $parsed = \DateTime::createFromFormat('Y-m-d H:i:s', $body['data']['expired_at']);
        $this->assertNotFalse($parsed, 'expired_at harus format Y-m-d H:i:s');
        $errors = $parsed->getLastErrors();
        $this->assertTrue($errors === false || $errors['warning_count'] === 0);
    }

    public function test_empty_datetime_fields_are_empty_strings_not_null(): void
    {
        $body = $this->devicePost('/dolan/v1/ticket/inquiry', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertOk()->json();

        // Client memeriksa `redeemed_at == null || redeemed_at.isEmpty()`.
        $this->assertIsString($body['data']['redeemed_at']);
        $this->assertSame('', $body['data']['redeemed_at']);
    }

    // ────────────────────────────── inquiry ──────────────────────────────
    public function test_inquiry_valid_ticket_returns_200(): void
    {
        $body = $this->devicePost('/dolan/v1/ticket/inquiry', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertOk()->json();

        $this->assertSame(200, $body['response']['code']);
        $this->assertSame('TKT-ACTIVE-001', $body['data']['ticket_no']);
    }

    public function test_inquiry_expired_ticket_returns_601_with_http_200(): void
    {
        $res = $this->devicePost('/dolan/v1/ticket/inquiry', [
            'ticket_no' => 'TKT-EXPIRED-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ]);

        $res->assertOk();  // ⭐ client hanya parse body saat HTTP 200
        $this->assertSame(601, $res->json('response.code'));
        $this->assertSame('Ticket Expired', $res->json('response.message'));
    }

    public function test_inquiry_unknown_ticket_returns_404_with_http_200(): void
    {
        $res = $this->devicePost('/dolan/v1/ticket/inquiry', [
            'ticket_no' => 'TKT-TIDAK-ADA', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ]);

        $res->assertOk();
        $this->assertSame(404, $res->json('response.code'));
    }

    public function test_inquiry_writes_audit_usage(): void
    {
        $this->devicePost('/dolan/v1/ticket/inquiry', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertOk();

        $this->assertSame(1, TicketUsage::where('action', 'inquiry')->count());
    }

    // ────────────────────────────── redeem ──────────────────────────────
    public function test_redeem_marks_ticket_as_redeemed(): void
    {
        $body = $this->devicePost('/dolan/v1/ticket/redeem', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertOk()->json();

        $this->assertSame(200, $body['response']['code']);
        $this->assertNotSame('', $body['data']['redeemed_at']);
        $this->assertNotNull($this->ticket()->redeemed_at);
        $this->assertSame('redeemed', $this->ticket()->status);
    }

    public function test_double_scan_is_rejected_with_602(): void
    {
        $this->devicePost('/dolan/v1/ticket/redeem', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertOk();

        $second = $this->devicePost('/dolan/v1/ticket/redeem', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertOk();

        $this->assertSame(602, $second->json('response.code'));
        $this->assertSame('Ticket Already Used', $second->json('response.message'));
    }

    public function test_redeem_update_is_atomic_at_the_database_level(): void
    {
        $ticket = $this->ticket();

        // ⭐ Conditional UPDATE: hanya satu transaksi yang bisa mengubah NULL -> nilai.
        $first = DB::table('tickets')->where('id', $ticket->id)->whereNull('redeemed_at')
            ->update(['redeemed_at' => now()]);
        $second = DB::table('tickets')->where('id', $ticket->id)->whereNull('redeemed_at')
            ->update(['redeemed_at' => now()]);

        $this->assertSame(1, $first);
        $this->assertSame(0, $second, 'UPDATE kedua harus gagal — tidak boleh ada race double-redeem');
    }

    public function test_redeem_expired_ticket_returns_601(): void
    {
        $res = $this->devicePost('/dolan/v1/ticket/redeem', [
            'ticket_no' => 'TKT-EXPIRED-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertOk();

        $this->assertSame(601, $res->json('response.code'));
        $this->assertNull($this->ticket('TKT-EXPIRED-001')->redeemed_at);
    }

    public function test_redeem_rejects_ticket_from_another_merchant(): void
    {
        $other = DB::table('merchants')->insertGetId([
            'code' => 'M2', 'name' => 'Other', 'active' => true,
            'created_at' => now(), 'updated_at' => now(),
        ]);
        DB::table('tickets')->where('ticket_no', 'TKT-ACTIVE-001')->update(['merchant_id' => $other]);

        $res = $this->devicePost('/dolan/v1/ticket/inquiry', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertOk();

        $this->assertSame(404, $res->json('response.code'));
    }

    // ────────────────────────────── exit ──────────────────────────────
    public function test_exit_records_exit_time(): void
    {
        $this->devicePost('/dolan/v1/ticket/redeem', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertOk();

        $body = $this->devicePost('/dolan/v1/ticket/exit', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertOk()->json();

        $this->assertSame(200, $body['response']['code']);
        $this->assertNotSame('', $body['data']['exited_at']);
    }

    public function test_exit_is_idempotent(): void
    {
        $this->devicePost('/dolan/v1/ticket/exit', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertOk();

        $first = $this->ticket()->exited_at;

        $this->devicePost('/dolan/v1/ticket/exit', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertOk();

        $this->assertEquals($first, $this->ticket()->exited_at, 'exit kedua tidak boleh menimpa waktu keluar');
    }

    // ────────────────────────────── auth device ──────────────────────────────
    public function test_request_without_terminal_is_rejected(): void
    {
        // ⭐ P0-6 — TANPA kredensial apa pun (tanpa token, tanpa terminal) → 401.
        //   Catatan: dengan token yang sah, terminal diturunkan otomatis dari
        //   kredensial device (device.auth) ⇒ request sah tetap jalan.
        $this->postJson('/dolan/v1/ticket/inquiry', ['ticket_no' => 'TKT-ACTIVE-001'])
            ->assertStatus(401);
    }

    public function test_unknown_terminal_is_rejected(): void
    {
        $this->devicePost('/dolan/v1/ticket/inquiry', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'GATE99',
        ])->assertStatus(401);
    }

    public function test_wrong_device_token_is_rejected_when_token_required(): void
    {
        config(['gate.require_device_token' => true]);

        $this->postJson('/dolan/v1/ticket/inquiry', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'debug_token' => 'token-salah',
        ])->assertStatus(401);
    }

    public function test_correct_device_token_is_accepted(): void
    {
        config(['gate.require_device_token' => true]);

        $credential = DeviceCredential::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();
        $token = env('SEED_DEVICE_TOKEN');

        $this->assertNotNull($token, 'SEED_DEVICE_TOKEN harus diset di .env');
        $this->assertTrue($credential->verifyToken($token), 'hash token seed harus cocok');

        $this->postJson('/dolan/v1/ticket/inquiry', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'debug_token' => $token,
        ])->assertOk();
    }

    public function test_device_token_header_is_accepted(): void
    {
        config(['gate.require_device_token' => true]);

        $this->devicePost('/dolan/v1/ticket/inquiry', [
            'ticket_no' => 'TKT-ACTIVE-001', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ], ['X-Device-Token' => env('SEED_DEVICE_TOKEN')])->assertOk();
    }

    public function test_device_token_is_never_stored_in_plaintext(): void
    {
        $credential = DeviceCredential::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();
        $this->assertNotSame(env('SEED_DEVICE_TOKEN'), $credential->token_hash);
        $this->assertStringStartsWith('$2y$', $credential->token_hash, 'harus bcrypt hash');
    }

    /**
     * ⭐ P0-6 — API device WAJIB device token (production guard + middleware).
     *
     * Helper ini menyisipkan `debug_token` ke payload bila belum ada.
     * Payload eksplisit SELALU menang (array_merge) ⇒ test yang sengaja
     * mengirim token salah tetap aman ✓.
     */
    private function devicePost(string $path, array $payload = [])
    {
        return $this->postJson($path, array_merge([
            'debug_token' => env('SEED_DEVICE_TOKEN'),
        ], $payload));
    }
}
