<?php

namespace Tests\Feature\Prepaid;

use App\Models\Card;
use App\Models\CardBlock;
use App\Models\CardTransaction;
use App\Models\Merchant;
use App\Models\Terminal;
use App\Models\TopupIntent;
use App\Models\TopupTransaction;
use App\Services\Prepaid\CardLedger;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ API prepaid / loket — FASE F2.
 *
 * Kontrak diambil dari decompile APK loket `com.mdd.dolan_tablet` v2.0.54:
 *   - `TopupInquiryRequest`  → `DataTopupInquiry`
 *   - `TopupConfirmRequest`  → `DataTopupConfirm`
 *   - `DeductPrepaidRequest` → `DataDeductPrepaid`
 *   - `RefundPrepaidRequest` → `DataRefundPrepaid`
 *   - `ValidationRequest`    → `ValidationCardData`
 *
 * Aturan yang diuji:
 *  1. Envelope: { data, response:{code,message,host_timestamp,ip,latency}, errors[] }
 *  2. Semua error BISNIS => HTTP **200** + `response.code` = TicketingCode
 *  3. ⭐ Top-up 2 FASE: inquiry TIDAK boleh mengkreditkan saldo;
 *     hanya confirm yang boleh (keputusan klien).
 *  4. Idempotensi: confirm/deduct dengan reff_no yang sama tidak boleh
 *    -RV dua kali.
 *  5. Tipe wire: numerik = **String**, kecuali `amounts` = List&lt;Integer&gt;.
 *  6. Error kartu tidak ditemukan = kode 65488.
 */
class PrepaidApiTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private Terminal $terminal;
    private Card $card;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        $this->terminal = Terminal::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();

        $this->card = Card::create([
            'merchant_id'    => $this->merchant->id,
            'card_uid'       => 'CARDUID0001',
            'card_number'    => '6281000000000001',
            'reg_db'         => 'REGDB1',
            'bank_type'      => 1,
            'card_type'      => 1,
            'deposit_amount' => 0,
            'card_expirity'  => now()->addYear()->format('Y-m-d'),
            'ticket_expirity'=> now()->addYear()->format('Y-m-d'),
            'is_block'       => false,
            'status'         => 'active',
            'balance_cached' => 0,
            'registered_at'  => now(),
        ]);
    }

    /** @return array<string,mixed> */
    private function basePayload(array $extra = []): array
    {
        // ⭐ Nama field request wire = snake_case (@SerializedName model Kotlin).
        return array_merge([
            'mid'        => 'taman-kyai-langgeng',
            'tid'        => 'pos-taman-kyai-langgeng-1-0051',
            'card_number'=> '6281000000000001',
            'reff_no'    => 'REFF-'.uniqid(),
            // ⭐ O1 — top-up/deduct generic WAJIB memilih wahana (gate).
            'kode_gate'  => 1,
            // ⭐⭐ `username` = login vendor (APK loket existing mengirimnya;
            //   bukti DEX vendor `TopupInquiryRequest.username`). WAJIB ada
            //   untuk middleware `vendor.device` — jejak audit.
            'username'   => 'kasir01',
        ], $extra);
    }

    // ─────────────────────────── envelope ───────────────────────────
    public function test_envelope_has_expected_shape(): void
    {
        $body = $this->postJson('/api/v1/topup-amount-list', ['mid' => 'taman-kyai-langgeng'])
            ->assertOk()
            ->json();

        $this->assertArrayHasKey('data', $body);
        $this->assertArrayHasKey('response', $body);
        $this->assertArrayHasKey('errors', $body);

        foreach (['code', 'message', 'host_timestamp', 'ip', 'latency'] as $k) {
            $this->assertArrayHasKey($k, $body['response']);
        }

        $this->assertSame(TicketingCode::NO_ERROR, $body['response']['code']);
    }

    public function test_amount_list_returns_integer_amounts(): void
    {
        $body = $this->postJson('/api/v1/topup-amount-list', ['mid' => 'taman-kyai-langgeng'])
            ->assertOk()
            ->json();

        $this->assertIsArray($body['data']['amounts']);
        $this->assertNotEmpty($body['data']['amounts']);

        foreach ($body['data']['amounts'] as $amount) {
            $this->assertIsInt($amount, 'amounts harus List<Integer> sesuai model APK');
        }
    }

    public function test_amount_list_reads_setting_override(): void
    {
        DB::table('settings')->insert([
            'merchant_id' => $this->merchant->id,
            'outlet_id'   => null,
            'scope'       => 'merchant',
            'key'         => 'prepaid.topup_amounts',
            'value'       => json_encode([25000, 75000]),
            'updated_at'  => now(),
        ]);

        $body = $this->postJson('/api/v1/topup-amount-list', ['mid' => 'taman-kyai-langgeng'])
            ->assertOk()
            ->json();

        $this->assertSame([25000, 75000], $body['data']['amounts']);
    }

    // ───────────────────── top-up 2 fase ─────────────────────
    public function test_inquiry_returns_approval_code_and_does_not_credit_balance(): void
    {
        $body = $this->postJson('/api/v1/topup-inquiry', $this->basePayload(['amount' => '50000']))
            ->assertOk()
            ->json();

        $this->assertSame(TicketingCode::NO_ERROR, $body['response']['code']);

        $data = $body['data'];
        foreach (['approval_code', 'card_number', 'topup_amount', 'prev_balance', 'reff_no'] as $k) {
            $this->assertArrayHasKey($k, $data, "field {$k} wajib ada (DataTopupInquiry)");
            $this->assertIsString($data[$k], "field {$k} harus String di wire");
        }

        $this->assertNotSame('', $data['approval_code']);
        $this->assertSame('50000', $data['topup_amount']);
        $this->assertSame('6281000000000001', $data['card_number']);

        // ⭐ TIDAK ADA saldo yang berubah sebelum confirm
        $this->assertSame(0, (int) $this->card->fresh()->balance_cached);
        $this->assertSame(0, CardTransaction::count());
        $this->assertSame(1, TopupIntent::count());
    }

    public function test_confirm_credits_balance_once(): void
    {
        $inquiry = $this->postJson('/api/v1/topup-inquiry', $this->basePayload(['amount' => '50000']))
            ->assertOk()
            ->json('data');

        $body = $this->postJson('/api/v1/topup-confirm', [
            'approval_code' => $inquiry['approval_code'],
            'card_number'   => '6281000000000001',
            'reff_no'       => 'REFF-CONFIRM-1',
            'tid'           => 'pos-taman-kyai-langgeng-1-0051',
            'paymentMethod' => 'cash',
            // ⭐ middleware `vendor.device` butuh username vendor (login).
            'username'      => 'kasir01',
        ])->assertOk()->json();

        $this->assertSame(TicketingCode::NO_ERROR, $body['response']['code']);

        $data = $body['data'];
        foreach (['approval_code', 'card_number', 'topup_amount', 'last_balance', 'prev_balance', 'reff_no'] as $k) {
            $this->assertArrayHasKey($k, $data, "field {$k} wajib ada (DataTopupConfirm)");
            $this->assertIsString($data[$k]);
        }

        $this->assertSame('0', $data['prev_balance']);
        $this->assertSame('50000', $data['last_balance']);

        $this->assertSame(50000, (int) $this->card->fresh()->balance_cached);
        $this->assertSame(1, CardTransaction::count());
        $this->assertSame(1, TopupTransaction::count());

        $ledger = CardTransaction::first();
        $this->assertSame('topup', $ledger->transaction_type);
        $this->assertSame(0, $ledger->prev_balance);
        $this->assertSame(50000, $ledger->last_balance);
        $this->assertSame(50000, $ledger->diff);
    }

    public function test_confirm_is_idempotent(): void
    {
        $inquiry = $this->postJson('/api/v1/topup-inquiry', $this->basePayload(['amount' => '50000']))
            ->assertOk()->json('data');

        $payload = [
            'approval_code' => $inquiry['approval_code'],
            'card_number'   => '6281000000000001',
            'tid'           => 'pos-taman-kyai-langgeng-1-0051',
            'username'      => 'kasir01',
        ];

        $first  = $this->postJson('/api/v1/topup-confirm', $payload)->assertOk()->json('data');
        $second = $this->postJson('/api/v1/topup-confirm', $payload)->assertOk()->json('data');

        $this->assertSame($first['last_balance'], $second['last_balance']);

        // ⭐ saldo hanya dikreditkan SATU kali
        $this->assertSame(50000, (int) $this->card->fresh()->balance_cached);
        $this->assertSame(1, CardTransaction::count());
    }

    public function test_confirm_without_approval_code_is_business_error_http_200(): void
    {
        $res = $this->postJson('/api/v1/topup-confirm', [
            'card_number' => '6281000000000001',
            'tid'         => 'pos-taman-kyai-langgeng-1-0051',
            'username'    => 'kasir01',
        ]);

        $res->assertOk();
        $this->assertSame(
            TicketingCode::ERROR_HOST_VALIDATION_FAILED,
            $res->json('response.code'),
            'approvalCode kosong harus jadi error bisnis 2049, bukan HTTP 4xx'
        );
    }

    public function test_confirm_with_unknown_approval_code_is_business_error_http_200(): void
    {
        $res = $this->postJson('/api/v1/topup-confirm', [
            'approval_code' => 'AP-DOES-NOT-EXIST',
            'card_number'   => '6281000000000001',
            'tid'           => 'pos-taman-kyai-langgeng-1-0051',
            'username'      => 'kasir01',
        ]);

        $res->assertOk();
        $this->assertSame(TicketingCode::ERROR_HOST_VALIDATION_FAILED, $res->json('response.code'));
        $this->assertSame(0, (int) $this->card->fresh()->balance_cached);
    }

    public function test_expired_approval_code_is_rejected(): void
    {
        $inquiry = $this->postJson('/api/v1/topup-inquiry', $this->basePayload(['amount' => '50000']))
            ->assertOk()->json('data');

        TopupIntent::where('approval_code', $inquiry['approval_code'])
            ->update(['expires_at' => now()->subMinute()]);

        $res = $this->postJson('/api/v1/topup-confirm', [
            'approval_code' => $inquiry['approval_code'],
            'card_number'   => '6281000000000001',
            'tid'           => 'pos-taman-kyai-langgeng-1-0051',
            'username'      => 'kasir01',
        ]);

        $res->assertOk();
        $this->assertSame(TicketingCode::ERROR_HOST_VALIDATION_FAILED, $res->json('response.code'));
        $this->assertSame(0, (int) $this->card->fresh()->balance_cached);
    }

    public function test_inquiry_for_unknown_card_returns_65488_http_200(): void
    {
        $res = $this->postJson('/api/v1/topup-inquiry', $this->basePayload([
            'card_number' => '9999999999999999',
            'amount'     => '50000',
        ]));

        $res->assertOk();
        $this->assertSame(TicketingCode::ERROR_CARD_NOT_FOUND, $res->json('response.code'));
    }

    public function test_inquiry_for_blocked_card_is_rejected(): void
    {
        $this->card->forceFill(['is_block' => true])->save();

        $res = $this->postJson('/api/v1/topup-inquiry', $this->basePayload(['amount' => '50000']));

        $res->assertOk();
        $this->assertSame(TicketingCode::ERROR_INVALID_CARD, $res->json('response.code'));
    }

    public function test_inquiry_for_expired_card_returns_4111(): void
    {
        $this->card->forceFill(['card_expirity' => now()->subDay()->format('Y-m-d')])->save();

        $res = $this->postJson('/api/v1/topup-inquiry', $this->basePayload(['amount' => '50000']));

        $res->assertOk();
        $this->assertSame(TicketingCode::ERROR_CARD_EXPIRED, $res->json('response.code'));
    }

    // ─────────────────────────── deduct ───────────────────────────
    public function test_deduct_reduces_balance(): void
    {
        $this->seedBalance(100000);

        $body = $this->postJson('/api/v1/deduct', $this->basePayload([
            'amount' => '30000',
            'reffNo' => 'REFF-DED-1',
        ]))->assertOk()->json();

        $this->assertSame(TicketingCode::NO_ERROR, $body['response']['code']);

        $data = $body['data'];
        foreach (['card_number', 'deduct_amount', 'last_balance', 'prev_balance', 'reff_no'] as $k) {
            $this->assertArrayHasKey($k, $data, "field {$k} wajib ada (DataDeductPrepaid)");
            $this->assertIsString($data[$k]);
        }

        $this->assertSame('30000', $data['deduct_amount']);
        $this->assertSame('100000', $data['prev_balance']);
        $this->assertSame('70000', $data['last_balance']);
        $this->assertSame(70000, (int) $this->card->fresh()->balance_cached);
    }

    public function test_deduct_beyond_balance_returns_4106_http_200(): void
    {
        $this->seedBalance(10000);

        $res = $this->postJson('/api/v1/deduct', $this->basePayload(['amount' => '99999']));

        $res->assertOk();
        $this->assertSame(TicketingCode::ERROR_INSUFFICIENT_FUND, $res->json('response.code'));
        $this->assertSame(10000, (int) $this->card->fresh()->balance_cached, 'saldo tidak boleh berubah');
    }

    public function test_deduct_is_idempotent_by_reff_no(): void
    {
        $this->seedBalance(100000);

        $payload = $this->basePayload(['amount' => '30000', 'reff_no' => 'REFF-SAME']);

        $this->postJson('/api/v1/deduct', $payload)->assertOk();
        $this->postJson('/api/v1/deduct', $payload)->assertOk();

        $this->assertSame(70000, (int) $this->card->fresh()->balance_cached, 'potong hanya sekali');
        $this->assertSame(1, CardTransaction::where('transaction_type', 'deduct')->count());
    }

    /**
     * ⭐ REGRESI: wire device = snake_case (@SerializedName).
     * Test ini memakai payload snake_case MURNI — tidak boleh ada
     * ketergantungan camelCase di jalur mana pun.
     */
    public function test_wire_snake_case_only_is_fully_honoured(): void
    {
        $this->seedBalance(100000);

        // deduct: reff_no harus TERBACA dan dikembalikan
        $res = $this->postJson('/api/v1/deduct', [
            'mid'         => 'taman-kyai-langgeng',
            'tid'         => 'pos-taman-kyai-langgeng-1-0051',
            'card_number' => '6281000000000001',
            'amount'      => '20000',
            'reff_no'     => 'WIRE-SNAKE-1',
            'kode_gate'   => 1,
            'username'    => 'kasir01',
        ])->assertOk()->json();

        $this->assertSame(TicketingCode::NO_ERROR, $res['response']['code']);
        $this->assertSame('WIRE-SNAKE-1', $res['data']['reff_no'], 'reff_no harus diteruskan apa adanya');
        $this->assertSame('20000', $res['data']['deduct_amount']);

        // idempotensi harus bekerja lewat reff_no snake_case
        $this->postJson('/api/v1/deduct', [
            'mid'         => 'taman-kyai-langgeng',
            'tid'         => 'pos-taman-kyai-langgeng-1-0051',
            'card_number' => '6281000000000001',
            'amount'      => '20000',
            'reff_no'     => 'WIRE-SNAKE-1',
            'kode_gate'   => 1,
            'username'    => 'kasir01',
        ])->assertOk();

        $this->assertSame(80000, (int) $this->card->fresh()->balance_cached, 'reff_no idempoten');
        $this->assertSame(1, CardTransaction::where('transaction_type', 'deduct')->count());

        // top-up 2 fase juga harus snake_case
        $inq = $this->postJson('/api/v1/topup-inquiry', [
            'mid'         => 'taman-kyai-langgeng',
            'tid'         => 'pos-taman-kyai-langgeng-1-0051',
            'card_number' => '6281000000000001',
            'amount'      => '15000',
            'reff_no'     => 'WIRE-INQ-1',
            'username'    => 'kasir1',
            'kode_gate'   => 1,
        ])->assertOk()->json('data');

        $this->assertSame('WIRE-INQ-1', $inq['reff_no']);

        $cnf = $this->postJson('/api/v1/topup-confirm', [
            'tid'           => 'pos-taman-kyai-langgeng-1-0051',
            'username'      => 'kasir01',
            'approval_code' => $inq['approval_code'],
            'card_number'   => '6281000000000001',
            'tid'           => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'       => 'WIRE-CNF-1',
            'payment_method'=> 'cash',
        ])->assertOk()->json('data');

        $this->assertSame('95000', $cnf['last_balance']);
        $this->assertSame('WIRE-CNF-1', $cnf['reff_no']);
    }

    // ─────────────────────────── refund ───────────────────────────
    public function test_refund_credits_balance_and_returns_integer_amounts(): void
    {
        $this->seedBalance(50000);

        $body = $this->postJson('/api/v1/pos/refund', $this->basePayload([
            'amount' => '20000',
            'reffNo' => 'REFF-REF-1',
        ]))->assertOk()->json();

        $this->assertSame(TicketingCode::NO_ERROR, $body['response']['code']);
        $this->assertIsArray($body['data']['amounts']);
        $this->assertIsInt($body['data']['amounts'][0]);
        $this->assertSame(70000, (int) $this->card->fresh()->balance_cached);
    }

    public function test_refund_is_idempotent_by_reff_no(): void
    {
        $this->seedBalance(50000);

        $payload = $this->basePayload(['amount' => '20000', 'reffNo' => 'REFF-REF-SAME']);

        $this->postJson('/api/v1/pos/refund', $payload)->assertOk();
        $this->postJson('/api/v1/pos/refund', $payload)->assertOk();

        $this->assertSame(70000, (int) $this->card->fresh()->balance_cached);
    }

    // ────────────────────── validasi & block list ──────────────────────
    public function test_card_validation_returns_existing_card(): void
    {
        $body = $this->postJson('/api/v1/card-validation', [
            'card_number' => '6281000000000001',
            'card_uid'    => 'CARDUID0001',
            'bin'         => '6281',
            // ⭐ middleware `vendor.device`: identitas perangkat wajib.
            'tid'         => 'pos-taman-kyai-langgeng-1-0051',
            'username'    => 'kasir01',
        ])->assertOk()->json();

        $data = $body['data'];
        foreach ([
            'bin', 'card_expirity_epoch', 'card_extend_expirity', 'card_number', 'card_uid',
            'card_deposit_amount', 'is_block', 'is_exists', 'is_suspect',
        ] as $k) {
            $this->assertArrayHasKey($k, $data, "field {$k} wajib ada (ValidationCardData)");
        }

        $this->assertTrue($data['is_exists']);
        $this->assertFalse($data['is_block']);
        $this->assertIsBool($data['is_suspect']);
        $this->assertIsString($data['card_deposit_amount']);
        // ⭐ epoch: harus angka, bukan tanggal
        $this->assertMatchesRegularExpression('/^\d{9,11}$/', $data['card_expirity_epoch']);
    }

    /**
     * ⭐⭐⭐ REGRESI — saldo prepaid harus terkirim sebagai SALDO.
     *
     * Bukti (10 Des 2026, tablet T2mini): setelah top-up Rp50.000 sukses
     * (server `balance_cached` = 75000, kartu fisik = 75000), panel
     * "Saldo:" di LOKET tetap menampilkan **Rp0**.
     *
     * Akar: `card_deposit_amount` diisi dari `cards.deposit_amount` — kolom
     * **deposit sewa** (rekening, selalu 0), bukan saldo prepaid. LOKET
     * memakai field wire itu sebagai saldo ⇒ selalu 0.
     */
    public function test_card_validation_returns_prepaid_balance_not_rental_deposit(): void
    {
        $this->seedBalance(75000);

        $body = $this->postJson('/api/v1/card-validation', [
            'card_number' => '6281000000000001',
            'card_uid'    => 'CARDUID0001',
            'tid'         => 'pos-taman-kyai-langgeng-1-0051',
            'username'    => 'kasir01',
        ])->assertOk()->json();

        $data = $body['data'];

        // ⭐ Field wire `card_deposit_amount` = SALDO prepaid (kontrak vendor).
        $this->assertSame(
            (string) $this->card->fresh()->balance_cached,
            $data['card_deposit_amount'],
            'card_deposit_amount harus berisi saldo prepaid, bukan deposit sewa',
        );

        // ⭐ Field eksplisit baru — dibaca LOKET untuk panel "Saldo:".
        $this->assertArrayHasKey('card_balance', $data);
        $this->assertSame(
            (string) $this->card->fresh()->balance_cached,
            $data['card_balance'],
            'card_balance harus berisi saldo prepaid',
        );
    }

    public function test_card_validation_for_unknown_card_returns_is_exists_false(): void
    {
        $body = $this->postJson('/api/v1/card-validation', [
            'card_number' => '0000000000000000',
            'card_uid'    => 'NOPE',
            'tid'         => 'pos-taman-kyai-langgeng-1-0051',
            'username'    => 'kasir01',
        ])->assertOk()->json();

        $this->assertFalse($body['data']['is_exists']);
    }

    public function test_block_list_returns_blocked_cards(): void
    {
        CardBlock::create([
            'merchant_id' => $this->merchant->id,
            'card_id'     => $this->card->id,
            'card_uid'    => 'CARDUID0001',
            'reason'      => 'lost',
            'blocked_at'  => now(),
        ]);

        $body = $this->postJson('/api/v1/get-block-list', ['mid' => 'taman-kyai-langgeng'])
            ->assertOk()->json();

        $this->assertArrayHasKey('block_list', $body['data']);
        $this->assertCount(1, $body['data']['block_list']);
        $this->assertSame('CARDUID0001', $body['data']['block_list'][0]);
        $this->assertIsString($body['data']['block_list'][0]);
    }

    public function test_unblocked_card_is_not_in_block_list(): void
    {
        CardBlock::create([
            'merchant_id'  => $this->merchant->id,
            'card_id'      => $this->card->id,
            'card_uid'     => 'CARDUID0001',
            'reason'       => 'lost',
            'blocked_at'   => now(),
            'unblocked_at' => now(),
        ]);

        $body = $this->postJson('/api/v1/get-block-list', ['mid' => 'taman-kyai-langgeng'])
            ->assertOk()->json();

        $this->assertCount(0, $body['data']['block_list']);
    }

    // ─────────────────────── diagnostik ───────────────────────
    public function test_diagnostic_reports_database_status(): void
    {
        $body = $this->postJson('/api/v1/dolan/v1/diagnostic', ['mid' => 'taman-kyai-langgeng', 'tid' => 'pos-taman-kyai-langgeng-1-0051'])
            ->assertOk()->json();

        $this->assertSame('taman-kyai-langgeng', $body['data']['mid']);
        $this->assertSame('pos-taman-kyai-langgeng-1-0051', $body['data']['tid']);
        foreach (['active_session','battery','brand','cpu','disk','memory','sn','type',
                  'unsynced_close_cashier','unsynced_refund','unsynced_sale','unsynced_topup',
                  'user_role','unreleased_kit'] as $k) {
            $this->assertArrayHasKey($k, $body['data'], "field {$k} wajib ada (DiagnosticModel)");
            $this->assertIsString($body['data'][$k]);
        }
    }

    public function test_terminal_product_code_lists_terminals_and_products(): void
    {
        $body = $this->postJson('/api/v1/dolan/v1/terminal/product-code', ['mid' => 'taman-kyai-langgeng'])
            ->assertOk()->json();

        $this->assertNotEmpty($body['data']['terminals']);
        $this->assertNotEmpty($body['data']['product_codes']);
        $this->assertContains('WHA-001', $body['data']['product_codes']);
    }

    // ─────────────────────────── helper ───────────────────────────
    /**
     * ⭐ Saldo fixture = **bucket gate**, bukan cache global.
     *
     * Ruling 1 (Fase 3): nilai global tidak boleh memberi hak deduct pada
     * gate tertentu. Fixture ini mengkredit bucket gate 1 lewat ledger —
     * sama seperti `LibraryInternalApiTest` mengkredit bucket gate 3.
     */
    private function seedBalance(int $amount): void
    {
        app(CardLedger::class)->credit(
            card: $this->card,
            amount: $amount,
            type: 'topup',
            kodeGate: 1,
        );
    }

    /**
     * ⭐⭐ REGRESSION — device existing mengirim `bid` (bukan `mid`) untuk
     * `topup-inquiry` (kontrak dari DEX). Backend WAJIB menerimanya.
     *
     * Tanpa fix ini: merchant tidak ketemu -> top-up dari device existing
     * tidak bisa jalan.
     */
    public function test_topup_inquiry_accepts_bid_as_merchant_alias(): void
    {
        $response = $this->postJson('/api/v1/topup-inquiry', [
            'amount'      => '50000',
            'bid'         => 'taman-kyai-langgeng',
            'card_number' => '6281000000000001',
            'tid'         => 'pos-taman-kyai-langgeng-1-0051',
            'username'    => 'kasir01',
            // ⭐ O1 — generic top-up wajib pilih wahana (gate).
            'kode_gate'   => 1,
        ]);

        $response->assertOk();
        $body = $response->json();

        $this->assertSame(
            0,
            $body['response']['code'],
            'topup-inquiry dengan `bid` harus berhasil: ' . json_encode($body['response'])
        );
        $this->assertNotSame('', $body['data']['approval_code'] ?? '');
    }

    /**
     * ⭐⭐ REGRESSION — merchant yang TIDAK ada di payload tidak boleh
     * diam-diam jatuh ke merchant lain (device kasir merchant A bisa
     *=top-up ke merchant B).
     */
    public function test_unknown_merchant_is_rejected_instead_of_silent_fallback(): void
    {
        // ⭐⭐ merchant tak dikenal / tenant silang ⇒ middleware `vendor.device`
        //   MENOLAK duluan (401) — merchant sudah ditentukan dari mapping
        //   terminal, jadi payload `mid` tak bisa memilih merchant lain.
        $response = $this->postJson('/api/v1/topup-inquiry', [
            'amount'      => '50000',
            'mid'         => 'MERCHANT-YANG-TIDAK-ADA',
            'card_number' => '6281000000000001',
            'tid'         => 'pos-taman-kyai-langgeng-1-0051',
            'username'    => 'kasir01',
        ]);

        $this->assertSame(
            401,
            $response->status(),
            'merchant tak dikenal harus DITOLAK, bukan fallback diam-diam'
        );
        $this->assertNotSame(
            0,
            $response->json('response.code'),
            'merchant tak dikenal tidak boleh dianggap sukses'
        );
    }

}
