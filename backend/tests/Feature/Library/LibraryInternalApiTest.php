<?php

namespace Tests\Feature\Library;

use App\Models\Card;
use App\Models\CardTransaction;
use App\Models\Merchant;
use App\Models\Terminal;
use App\Services\Prepaid\CardLedger;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\Config;
use Tests\TestCase;

/**
 * ⭐ Surface INTERNAL `library/v1/*` (F3b) — dipanggil crypto-service.
 *
 * Kontrak disalin dari APK existing (DEX `id.mdd.mifare_mdd_lib.model.*`):
 *  - Request  : `BalanceRequest` (snake_case) / `CardInfoRequest` /
 *               `CardRedeemTicketRequest` (campuran, persis seperti aslinya)
 *  - Respons  : `TicketingResult { code, message, readerCode, ticket }`
 *  - `ticket` : `Ticket` (camelCase) — 21 field
 *  - History  : `HistoryCardResponse { data, response }` + `DataCard`
 *
 * Aturan yang diuji:
 *  1. Token internal WAJIB (401 tanpa / salah token, 503 kalau tak dikonfigurasi)
 *  2. Error BISNIS = HTTP 200 + `code` (device hanya parse saat 200)
 *  3. Saldo ATOMIK & idempoten (idempotency_key)
 *  4. Isolasi merchant: merchant tak dikenal = error, BUKAN fallback tenant lain
 *  5. `kodeGate` tercatat untuk redeem/topup tiket
 */
class LibraryInternalApiTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private Terminal $terminal;
    private Card $card;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
        Config::set('services.internal.token', 'token-internal-test');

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
            'status'         => 'active',
            'is_block'       => false,
            'balance_cached' => 0,
        ]);
    }

    private function url(string $path): string
    {
        return '/internal/library/v1'.$path;
    }

    /**
     * @param  array<string,mixed>  $payload
     */
    private function callInternal(string $path, array $payload = [], ?string $token = 'token-internal-test')
    {
        return $this->withHeader('X-Internal-Token', (string) $token)
            ->postJson($this->url($path), $payload);
    }

    // ─────────────────────────────────────────────────────────
    // Autentikasi
    // ─────────────────────────────────────────────────────────

    public function test_request_without_token_is_rejected(): void
    {
        $this->postJson($this->url('/card-info'), [])->assertUnauthorized();
    }

    public function test_request_with_wrong_token_is_rejected(): void
    {
        $this->callInternal('/card-info', [], 'salah')->assertUnauthorized();
    }

    public function test_missing_configured_token_fails_closed(): void
    {
        Config::set('services.internal.token', '');

        $this->callInternal('/card-info')->assertStatus(503);
    }

    // ─────────────────────────────────────────────────────────
    // card-info
    // ─────────────────────────────────────────────────────────

    public function test_card_info_returns_ticket_payload(): void
    {
        $response = $this->callInternal('/card-info', ['card_uid' => 'CARDUID0001'])->assertOk();

        $response->assertJsonPath('code', TicketingCode::NO_ERROR);
        $response->assertJsonPath('message', 'OK');
        $response->assertJsonPath('ticket.cardUid', 'CARDUID0001');
        $response->assertJsonPath('ticket.cardNumber', '6281000000000001');
        $response->assertJsonPath('ticket.balance', 0);

        // ⭐ Bentuk Ticket harus punya 21 field camelSpace seperti APK existing.
        $ticket = $response->json('ticket');
        foreach ([
            'acak', 'amount', 'balance', 'bankMid', 'bankTid', 'bankType', 'bankTypeStr',
            'benefitMember', 'cardExpirity', 'cardNumber', 'cardType', 'cardUid',
            'cashOutOnly', 'deposit', 'historyCard', 'isMember', 'listDataTicketRedeemed',
            'listGate', 'minBalance', 'name',
        ] as $field) {
            $this->assertArrayHasKey($field, $ticket, "field {$field} harus ada");
        }
    }

    public function test_card_info_unknown_card_returns_business_code(): void
    {
        $response = $this->callInternal('/card-info', ['card_uid' => 'TIDAK-ADA'])->assertOk();

        $response->assertJsonPath('code', TicketingCode::ERROR_CARD_NOT_FOUND);
    }

    // ─────────────────────────────────────────────────────────
    // topup-balance
    // ─────────────────────────────────────────────────────────

    public function test_topup_balance_credits_card(): void
    {
        $response = $this->callInternal('/topup-balance', [
            'card_number' => '6281000000000001',
            'amount'      => '50000',
            'mid'         => 'taman-kyai-langgeng',
            'tid'         => $this->terminal->id,
            'reff_no'     => 'TOPUP-1',
        ])->assertOk();

        $response->assertJsonPath('code', TicketingCode::NO_ERROR);
        $response->assertJsonPath('ticket.balance', 50000);

        $this->assertSame(50000, $this->card->fresh()->currentBalance());
        $this->assertDatabaseHas('card_transactions', [
            'card_id'          => $this->card->id,
            'transaction_type' => 'topup',
            'amount'           => 50000,
        ]);
    }

    public function test_topup_balance_is_idempotent(): void
    {
        $payload = [
            'card_number'     => '6281000000000001',
            'amount'          => '50000',
            'idempotency_key' => 'IDEM-1',
        ];

        $this->callInternal('/topup-balance', $payload)->assertOk();
        $response = $this->callInternal('/topup-balance', $payload)->assertOk();

        $response->assertJsonPath('ticket.balance', 50000);
        $this->assertSame(50000, $this->card->fresh()->currentBalance());
        $this->assertSame(1, CardTransaction::where('card_id', $this->card->id)->where('transaction_type', 'topup')->count());
    }

    public function test_topup_balance_rejects_zero_amount(): void
    {
        $response = $this->callInternal('/topup-balance', [
            'card_number' => '6281000000000001',
            'amount'      => '0',
        ])->assertOk();

        $response->assertJsonPath('code', TicketingCode::ERROR_TOPUP_BALANCE);
    }

    // ─────────────────────────────────────────────────────────
    // deduct-balance
    // ─────────────────────────────────────────────────────────

    public function test_deduct_balance_debits_card(): void
    {
        $this->card->forceFill(['balance_cached' => 100000])->save();

        $response = $this->callInternal('/deduct-balance', [
            'card_number' => '6281000000000001',
            'amount'      => '25000',
        ])->assertOk();

        $response->assertJsonPath('code', TicketingCode::NO_ERROR);
        $response->assertJsonPath('ticket.balance', 75000);
    }

    public function test_deduct_balance_insufficient_fund_returns_code_4099(): void
    {
        $this->card->forceFill(['balance_cached' => 1000])->save();

        $response = $this->callInternal('/deduct-balance', [
            'card_number' => '6281000000000001',
            'amount'      => '50000',
        ])->assertOk();

        // ⭐ Kode 4099 — hasil koreksi dari DEX (backend sebelumnya 4106).
        $response->assertJsonPath('code', 4099);
        $response->assertJsonPath('code', TicketingCode::ERROR_INSUFFICIENT_FUND);
        $this->assertSame(1000, $this->card->fresh()->currentBalance());
    }

    // ─────────────────────────────────────────────────────────
    // void-balance
    // ─────────────────────────────────────────────────────────

    public function test_void_balance_reverses_the_topup(): void
    {
        $this->callInternal('/topup-balance', [
            'card_number' => '6281000000000001',
            'amount'      => '50000',
            'reff_no'     => 'TOPUP-VOID',
        ])->assertOk();

        $this->assertSame(50000, $this->card->fresh()->currentBalance());

        $response = $this->callInternal('/void-balance', [
            'card_number' => '6281000000000001',
            'reff_no'     => 'TOPUP-VOID',
        ])->assertOk();

        $response->assertJsonPath('code', TicketingCode::NO_ERROR);
        $response->assertJsonPath('ticket.balance', 0);
        $this->assertSame(0, $this->card->fresh()->currentBalance());
    }

    public function test_void_balance_is_idempotent(): void
    {
        $this->callInternal('/topup-balance', [
            'card_number' => '6281000000000001',
            'amount'      => '50000',
            'reff_no'     => 'TOPUP-VOID2',
        ])->assertOk();

        $this->callInternal('/void-balance', ['card_number' => '6281000000000001', 'reff_no' => 'TOPUP-VOID2'])->assertOk();
        $response = $this->callInternal('/void-balance', ['card_number' => '6281000000000001', 'reff_no' => 'TOPUP-VOID2'])->assertOk();

        $response->assertJsonPath('ticket.balance', 0);
        $this->assertSame(0, $this->card->fresh()->currentBalance());
        $this->assertSame(1, CardTransaction::where('card_id', $this->card->id)->where('transaction_type', 'void')->count());
    }

    public function test_void_balance_unknown_transaction_returns_error(): void
    {
        $response = $this->callInternal('/void-balance', [
            'card_number' => '6281000000000001',
            'reff_no'     => 'TIDAK-ADA',
        ])->assertOk();

        $response->assertJsonPath('code', TicketingCode::ERROR_VOID_BALANCE);
    }

    // ─────────────────────────────────────────────────────────
    // card-refund
    // ─────────────────────────────────────────────────────────

    public function test_card_refund_credits_card(): void
    {
        $response = $this->callInternal('/card-refund', [
            'card_number' => '6281000000000001',
            'amount'      => '15000',
            'reff_no'     => 'REFUND-1',
        ])->assertOk();

        $response->assertJsonPath('code', TicketingCode::NO_ERROR);
        $response->assertJsonPath('ticket.balance', 15000);
    }

    // ─────────────────────────────────────────────────────────
    // redeem-ticket
    // ─────────────────────────────────────────────────────────

    public function test_redeem_ticket_debits_and_records_kode_gate(): void
    {
        app(CardLedger::class)->credit(
            card: $this->card,
            amount: 100000,
            kodeGate: 3,
        );

        $response = $this->callInternal('/redeem-ticket', [
            'card_uid'             => 'CARDUID0001',
            'kodeGate'             => '3',
            'amount'               => '20000',
            'terminal'             => (string) $this->terminal->id,
            'acak'                => 12345,
            'auto_switch_balance'  => true,
        ])->assertOk();

        $response->assertJsonPath('code', TicketingCode::NO_ERROR);
        $response->assertJsonPath('ticket.balance', 80000);

        $this->assertDatabaseHas('card_transactions', [
            'card_id'          => $this->card->id,
            'transaction_type' => 'redeem',
            'kode_gate'        => 3,
            'amount'           => 20000,
            'acak'             => 12345,
        ]);
    }

    public function test_redeem_ticket_requires_kode_gate(): void
    {
        $response = $this->callInternal('/redeem-ticket', [
            'card_uid' => 'CARDUID0001',
            'amount'   => '20000',
        ])->assertOk();

        $response->assertJsonPath('code', TicketingCode::ERROR_REDEEM_TICKET);
    }

    public function test_redeem_ticket_amount_as_string_is_accepted(): void
    {
        app(CardLedger::class)->credit(
            card: $this->card,
            amount: 100000,
            kodeGate: 3,
        );

        // ⭐ Kontrak existing: `amount` di CardRedeemTicketRequest = String.
        $response = $this->callInternal('/redeem-ticket', [
            'card_uid' => 'CARDUID0001',
            'kodeGate' => '3',
            'amount'   => '20000',
        ])->assertOk();

        $response->assertJsonPath('code', TicketingCode::NO_ERROR);
        $response->assertJsonPath('ticket.balance', 80000);
    }

    // ─────────────────────────────────────────────────────────
    // topup-tickets
    // ─────────────────────────────────────────────────────────

    public function test_topup_tickets_credits_and_records_kode_gate(): void
    {
        $response = $this->callInternal('/topup-tickets', [
            'card_uid'  => 'CARDUID0001',
            'kodeGate'  => 3,
            'quantity'  => 2,
            'amount'    => '15000',
        ])->assertOk();

        $response->assertJsonPath('code', TicketingCode::NO_ERROR);
        $response->assertJsonPath('ticket.balance', 30000);

        $this->assertDatabaseHas('card_transactions', [
            'card_id'          => $this->card->id,
            'transaction_type' => 'topup',
            'kode_gate'        => 3,
            'amount'           => 30000,
        ]);
    }

    public function test_topup_tickets_requires_quantity(): void
    {
        $response = $this->callInternal('/topup-tickets', [
            'card_uid' => 'CARDUID0001',
            'kodeGate' => 3,
            'amount'   => '15000',
        ])->assertOk();

        $response->assertJsonPath('code', TicketingCode::ERROR_TOPUP_TICKET);
    }

    // ─────────────────────────────────────────────────────────
    // post-perso
    // ─────────────────────────────────────────────────────────

    public function test_post_perso_updates_card_profile(): void
    {
        $response = $this->callInternal('/post-perso', [
            'card_uid'        => 'CARDUID0001',
            'member_id'       => 77,
            'card_type'       => 2,
            'card_expirity'   => '2027-12-31 23:59:59',
            'ticket_expirity' => '2027-12-31 23:59:59',
            'deposit_amount'  => 25000,
        ])->assertOk();

        $response->assertJsonPath('code', TicketingCode::NO_ERROR);
        $response->assertJsonPath('ticket.cardType', 2);
        $response->assertJsonPath('ticket.deposit', 25000);
        $response->assertJsonPath('ticket.isMember', true);

        $card = $this->card->fresh();
        $this->assertSame(77, $card->member_id);
        $this->assertSame(25000, $card->deposit_amount);
        $this->assertNotNull($card->registered_at);
    }

    public function test_post_perso_can_register_new_card(): void
    {
        $response = $this->callInternal('/post-perso', [
            'card_uid'      => 'CARDUID-BARU',
            'card_number'   => '6281000000009999',
            'member_id'     => 5,
            'card_type'     => 1,
        ])->assertOk();

        $response->assertJsonPath('code', TicketingCode::NO_ERROR);
        $this->assertDatabaseHas('cards', ['card_uid' => 'CARDUID-BARU']);
    }

    // ─────────────────────────────────────────────────────────
    // audit-history
    // ─────────────────────────────────────────────────────────

    public function test_audit_history_returns_data_and_response_envelope(): void
    {
        $this->callInternal('/topup-balance', [
            'card_number' => '6281000000000001',
            'amount'      => '50000',
            'reff_no'     => 'HIST-1',
        ])->assertOk();

        $response = $this->callInternal('/audit-history', [
            'card_number' => '6281000000000001',
            'limit'       => 10,
        ])->assertOk();

        $response->assertJsonPath('response.code', TicketingCode::NO_ERROR);
        $response->assertJsonPath('response.message', 'OK');
        $this->assertCount(1, $response->json('data'));

        $item = $response->json('data.0');
        foreach (['amount', 'card_number', 'created_at', 'last_balance', 'prev_balance', 'terminal_id', 'trx_desc', 'trx_type'] as $field) {
            $this->assertArrayHasKey($field, $item, "field {$field} harus ada");
        }
        $this->assertSame('topup', $item['trx_type']);
        $this->assertSame(50000, $item['amount']);
    }

    public function test_audit_history_respects_limit(): void
    {
        for ($i = 1; $i <= 3; $i++) {
            $this->callInternal('/topup-balance', [
                'card_number' => '6281000000000001',
                'amount'      => '1000',
                'reff_no'     => 'HIST-'.$i,
            ])->assertOk();
        }

        $response = $this->callInternal('/audit-history', [
            'card_number' => '6281000000000001',
            'limit'       => 2,
        ])->assertOk();

        $this->assertCount(2, $response->json('data'));
    }

    // ─────────────────────────────────────────────────────────
    // Isolasi tenant
    // ─────────────────────────────────────────────────────────

    public function test_unknown_merchant_does_not_fall_back_to_other_tenant(): void
    {
        $response = $this->callInternal('/card-info', [
            'card_uid' => 'CARDUID0001',
            'mid'      => 'MERCHANT-HANTU',
        ])->assertOk();

        $response->assertJsonPath('code', TicketingCode::ERROR_UNKNOWN);
        $response->assertJsonPath('ticket', null);
    }
}
