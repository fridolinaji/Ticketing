<?php

namespace Tests\Feature\Gate;

use App\Models\Terminal;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ API Gate — sync konfigurasi, key ceremony, transaksi kartu.
 *
 * Bentuk request/response mengikuti field APK:
 *  - TerminalData     : product & product_code = List, product_price = int, enable_mdd_card = int
 *  - KeyCeremonyData  : created_at, expired_at, imei, state, debug_response
 *  - CardTransaction  : gate_id, raw_data, bank_*, card_number, amount, prev/last_balance, ...
 */
class GateApiTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        // Kartu nyata — `card_transactions.card_id` NOT NULL.
        $merchantId = DB::table('merchants')->orderBy('id')->value('id');
        DB::table('cards')->insert([
            'merchant_id'     => $merchantId,
            'card_uid'        => 'UID-CARD-001',
            'card_number'     => 'CARD-001',
            'deposit_amount'  => 0,
            'balance_cached'  => 100000,
            'status'          => 'active',
            'created_at'      => now(),
            'updated_at'      => now(),
        ]);
    }

    // ────────────────────────────── gate/sync ──────────────────────────────
    public function test_sync_returns_terminal_data_with_exact_field_names(): void
    {
        $body = $this->devicePost('/dolan/v1/gate/sync', ['terminal' => 'pos-taman-kyai-langgeng-1-0051'])
            ->assertOk()->json();

        $this->assertSame(200, $body['response']['code']);

        // ⭐ FASE 7 — kontrak device jadi 19 field: `gate_fees` (fee per
        //   `kode_gate`) + `kode_gate` (gate milik terminal) ditambahkan di
        //   AKHIR ⇒ field lama tidak bergeser ⇒ device lama tetap jalan.
        //
        // ⭐ 28 Des 2026 — `io_profile` (profil reader & palang per
        //   terminal) ditambahkan di AKHIR juga ⇒ device lama tetap jalan.
        $expected = [
            'terminal', 'name', 'type', 'sn', 'merchant', 'product', 'product_code',
            'default_product_code', 'product_price', 'status', 'last_sync',
            'qris_mid', 'qris_tid', 'qris_provider', 'qris_token',
            'debug_token', 'enable_mdd_card', 'gate_fees', 'kode_gate', 'io_profile',
        ];

        $this->assertSame($expected, array_keys($body['data']));
    }

    public function test_sync_product_and_product_code_are_lists(): void
    {
        $body = $this->devicePost('/dolan/v1/gate/sync', ['terminal' => 'pos-taman-kyai-langgeng-1-0051'])
            ->assertOk()->json();

        // ⭐ Di APK: `product` & `product_code` bertipe List.
        $this->assertIsArray($body['data']['product']);
        $this->assertIsArray($body['data']['product_code']);
        $this->assertContains('WHA-001', $body['data']['product_code']);
    }

    public function test_sync_product_price_and_enable_mdd_card_are_integers(): void
    {
        $body = $this->devicePost('/dolan/v1/gate/sync', ['terminal' => 'pos-taman-kyai-langgeng-1-0051'])
            ->assertOk()->json();

        $this->assertIsInt($body['data']['product_price']);
        $this->assertIsInt($body['data']['enable_mdd_card']);
        $this->assertSame(50000, $body['data']['product_price']);
    }

    public function test_sync_terminal_type_code_is_numeric_like_the_existing_system(): void
    {
        $body = $this->devicePost('/dolan/v1/gate/sync', ['terminal' => 'pos-taman-kyai-langgeng-1-0051'])
            ->assertOk()->json();

        // ⭐ Kode terminal type di sistem existing = angka ('2' = Gate).
        $this->assertSame('2', $body['data']['type']);
    }

    public function test_sync_marks_terminal_online(): void
    {
        $this->devicePost('/dolan/v1/gate/sync', ['terminal' => 'pos-taman-kyai-langgeng-1-0051'])->assertOk();

        $this->assertTrue(Terminal::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail()->online);
    }

    // ────────────────────────────── key-ceremony ──────────────────────────────
    public function test_key_ceremony_returns_key_ceremony_data(): void
    {
        $body = $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token'     => env('SEED_DEVICE_TOKEN'),
            'sn'              => 'TN03201E40006',
            'enable_mdd_card' => 1,
        ])->assertOk()->json();

        $this->assertSame(200, $body['response']['code']);
        $this->assertSame(
            ['created_at', 'expired_at', 'imei', 'state', 'debug_response'],
            array_keys($body['data']),
            'nama field harus persis seperti KeyCeremonyData di APK'
        );
        $this->assertSame('SUCCESS', $body['data']['state']);
    }

    public function test_key_ceremony_datetime_uses_apk_format(): void
    {
        $body = $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token' => env('SEED_DEVICE_TOKEN'),
            'sn'          => 'TN03201E40006',
        ])->assertOk()->json();

        foreach (['created_at', 'expired_at'] as $field) {
            $parsed = \DateTime::createFromFormat('Y-m-d H:i:s', $body['data'][$field]);
            $this->assertNotFalse($parsed, "{$field} harus Y-m-d H:i:s");
        }
    }

    public function test_key_ceremony_persists_sn_from_device(): void
    {
        $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token' => env('SEED_DEVICE_TOKEN'),
            'sn'          => 'SN-BARU-9999',
        ])->assertOk();

        $this->assertSame('SN-BARU-9999', DB::table('device_credentials')
            ->where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->value('sn'));
    }

    // ────────────────────────────── gate/transaction ──────────────────────────────
    public function test_gate_transaction_is_recorded(): void
    {
        $res = $this->devicePost('/gate/transaction', [
            'gate_id'         => 'pos-taman-kyai-langgeng-1-0051',
            'card_number'     => 'CARD-001',
            'amount'          => 50000,
            'prev_balance'    => 100000,
            'last_balance'    => 50000,
            'transaction_type'=> 'card',
            'perso_reff'      => 'REFF-001',
        ])->assertOk();

        $this->assertSame(200, $res->json('response.code'));
        $this->assertSame(1, DB::table('card_transactions')->where('reff_no', 'REFF-001')->count());
    }

    public function test_gate_transaction_is_idempotent_on_reff_no(): void
    {
        $payload = [
            'gate_id'      => 'pos-taman-kyai-langgeng-1-0051',
            'card_number'  => 'CARD-001',
            'amount'       => 50000,
            'transaction_type' => 'card',
            'perso_reff'   => 'REFF-DUP',
        ];

        $this->devicePost('/gate/transaction', $payload)->assertOk();
        $this->devicePost('/gate/transaction', $payload)->assertOk();

        $this->assertSame(1, DB::table('card_transactions')->where('reff_no', 'REFF-DUP')->count(),
            'reff_no yang sama tidak boleh tercatat dua kali');
    }

    public function test_gate_transaction_with_unknown_card_returns_business_error_not_500(): void
    {
        $res = $this->devicePost('/gate/transaction', [
            'gate_id' => 'pos-taman-kyai-langgeng-1-0051', 'card_number' => 'CARD-TIDAK-ADA',
            'amount' => 1000, 'transaction_type' => 'card',
        ])->assertOk();

        $this->assertSame(600, $res->json('response.code'));
        $this->assertSame('Card not found', $res->json('response.message'));
    }

    public function test_gate_transaction_rejects_unknown_transaction_type(): void
    {
        $res = $this->devicePost('/gate/transaction', [
            'gate_id' => 'pos-taman-kyai-langgeng-1-0051', 'transaction_type' => 'ngawur', 'amount' => 1,
        ])->assertOk();

        $this->assertSame(600, $res->json('response.code'));
    }

    public function test_amount_is_stored_as_integer_minor_unit(): void
    {
        $this->devicePost('/gate/transaction', [
            'gate_id' => 'pos-taman-kyai-langgeng-1-0051', 'card_number' => 'CARD-001',
            'amount' => 12345, 'transaction_type' => 'topup',
        ])->assertOk();

        $row = DB::table('card_transactions')->latest('id')->first();
        $this->assertIsInt($row->amount);
        $this->assertSame(12345, $row->amount);
    }

    // ────────────────────────────── auth ──────────────────────────────
    public function test_all_gate_endpoints_require_a_terminal_identifier(): void
    {
        foreach ([
            '/dolan/v1/gate/sync',
            '/dolan/v1/key-ceremony',
            '/gate/transaction',
        ] as $url) {
            $this->postJson($url, [])->assertStatus(401);
        }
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
