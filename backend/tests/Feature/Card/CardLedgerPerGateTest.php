<?php

namespace Tests\Feature\Card;

use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\Merchant;
use App\Services\Prepaid\CardLedger;
use App\Exceptions\PrepaidBusinessException;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

class CardLedgerPerGateTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private Card $card;

    protected function setUp(): void
    {
        parent::setUp();

        $this->merchant = Merchant::create([
            'code' => 'M-LEDGER-GATE',
            'name' => 'Ledger Per Gate Test',
        ]);

        $this->card = Card::create([
            'merchant_id' => (int) $this->merchant->id,
            'card_uid' => 'UID-LEDGER-GATE-1',
            'card_number' => 'CARD-LEDGER-GATE-1',
        ]);
    }

    public function test_credit_dan_debit_dipisah_per_gate_dan_total_display_agregat(): void
    {
        $ledger = app(CardLedger::class);

        $ledger->credit(
            card: $this->card,
            amount: 100000,
            kodeGate: 1,
            idempotencyKey: 'topup-gate-1',
        );
        $ledger->credit(
            card: $this->card,
            amount: 50000,
            kodeGate: 2,
            idempotencyKey: 'topup-gate-2',
        );
        $ledger->debit(
            card: $this->card,
            amount: 25000,
            kodeGate: 1,
            idempotencyKey: 'deduct-gate-1',
        );

        $this->assertSame(75000, CardGateBalance::balanceOf((int) $this->card->id, 1));
        $this->assertSame(50000, CardGateBalance::balanceOf((int) $this->card->id, 2));
        $this->assertSame(0, CardGateBalance::balanceOf((int) $this->card->id, 3));
        $this->assertSame(125000, (int) $this->card->fresh()->balance_cached);
        $this->assertSame(125000, $this->card->fresh()->currentBalance());
        $this->assertSame(75000, $this->card->fresh()->currentBalance(1));
        $this->assertSame(50000, $this->card->fresh()->currentBalance(2));

        $aggregate = DB::table('card_balances')
            ->where('card_id', (int) $this->card->id)
            ->value('last_balance');
        $this->assertSame(125000, (int) $aggregate);

        $transactions = DB::table('card_transactions')
            ->where('card_id', (int) $this->card->id)
            ->orderBy('id')
            ->get(['kode_gate', 'prev_balance', 'last_balance']);

        $this->assertSame([1, 2, 1], $transactions->pluck('kode_gate')->map(fn ($v) => (int) $v)->all());
        $this->assertSame([0, 0, 100000], $transactions->pluck('prev_balance')->map(fn ($v) => (int) $v)->all());
        $this->assertSame([100000, 50000, 75000], $transactions->pluck('last_balance')->map(fn ($v) => (int) $v)->all());
    }

    public function test_idempotency_mencegah_deduct_ganda_dan_key_berbeda_gate_tidak_bentrok(): void
    {
        $ledger = app(CardLedger::class);
        $ledger->credit(
            card: $this->card,
            amount: 100000,
            kodeGate: 1,
            idempotencyKey: 'opening-gate-1',
        );
        $request = [
            'card' => $this->card,
            'amount' => 25000,
            'kodeGate' => 1,
            'idempotencyKey' => 'same-scan-request',
        ];

        $first = $ledger->debit(...$request);
        $replay = $ledger->debit(...$request);
        $otherGate = $ledger->credit(
            card: $this->card,
            amount: 40000,
            kodeGate: 2,
            idempotencyKey: 'same-scan-request',
        );

        $this->assertSame($first, $replay);
        $this->assertSame(75000, CardGateBalance::balanceOf((int) $this->card->id, 1));
        $this->assertSame(40000, CardGateBalance::balanceOf((int) $this->card->id, 2));
        $this->assertSame(3, DB::table('card_transactions')->where('card_id', (int) $this->card->id)->count());
        $this->assertSame(3, DB::table('card_histories')->where('card_id', (int) $this->card->id)->count());
        $this->assertSame(40000, $otherGate['last']);
    }

    public function test_debit_gate_tidak_bisa_memakai_saldo_gate_lain(): void
    {
        $ledger = app(CardLedger::class);
        $ledger->credit(card: $this->card, amount: 10000, kodeGate: 1);
        $ledger->credit(card: $this->card, amount: 50000, kodeGate: 2);

        try {
            $ledger->debit(card: $this->card, amount: 20000, kodeGate: 1);
            $this->fail('Debit gate 1 seharusnya ditolak karena saldonya tidak cukup.');
        } catch (PrepaidBusinessException $exception) {
            $this->assertSame(TicketingCode::ERROR_INSUFFICIENT_FUND, $exception->ticketingCode);
        }

        $this->assertSame(10000, CardGateBalance::balanceOf((int) $this->card->id, 1));
        $this->assertSame(50000, CardGateBalance::balanceOf((int) $this->card->id, 2));
        $this->assertSame(2, DB::table('card_transactions')->where('card_id', (int) $this->card->id)->count());
    }

    public function test_saldo_legacy_tetap_unallocated_dan_tidak_dapat_dipakai_gate(): void
    {
        $ledger = app(CardLedger::class);
        $ledger->credit(card: $this->card, amount: 80000, idempotencyKey: 'legacy-topup');
        $ledger->credit(card: $this->card, amount: 10000, kodeGate: 1, idempotencyKey: 'gate-topup');

        $this->assertSame(80000, CardGateBalance::balanceOf(
            (int) $this->card->id,
            CardGateBalance::UNALLOCATED_GATE,
        ));
        $this->assertSame(10000, CardGateBalance::balanceOf((int) $this->card->id, 1));
        $this->assertSame(0, CardGateBalance::balanceOf((int) $this->card->id, 2));
        $this->assertSame(90000, $this->card->fresh()->currentBalance());
        $this->assertSame(90000, (int) $this->card->fresh()->balance_cached);
    }

    public function test_legacy_credit_ditolak_setelah_bucket_per_gate_terbentuk(): void
    {
        $ledger = app(CardLedger::class);
        $ledger->credit(card: $this->card, amount: 10000, kodeGate: 1);

        try {
            $ledger->credit(card: $this->card, amount: 5000, idempotencyKey: 'legacy-after-gate');
            $this->fail('Credit tanpa kodeGate harus ditolak setelah ledger per-gate dimulai.');
        } catch (PrepaidBusinessException $exception) {
            $this->assertSame(TicketingCode::ERROR_HOST_VALIDATION_FAILED, $exception->ticketingCode);
            $this->assertStringContainsString('kodeGate wajib', $exception->getMessage());
        }

        $this->assertSame(10000, $this->card->fresh()->currentBalance());
        $this->assertSame(10000, (int) $this->card->fresh()->balance_cached);
        $this->assertSame(1, DB::table('card_transactions')->where('card_id', (int) $this->card->id)->count());
    }

    public function test_legacy_debit_ditolak_setelah_bucket_per_gate_terbentuk(): void
    {
        $ledger = app(CardLedger::class);
        $ledger->credit(card: $this->card, amount: 10000, kodeGate: 1);

        try {
            $ledger->debit(card: $this->card, amount: 5000, idempotencyKey: 'legacy-debit-after-gate');
            $this->fail('Debit tanpa kodeGate harus ditolak setelah ledger per-gate dimulai.');
        } catch (PrepaidBusinessException $exception) {
            $this->assertSame(TicketingCode::ERROR_HOST_VALIDATION_FAILED, $exception->ticketingCode);
            $this->assertStringContainsString('kodeGate wajib', $exception->getMessage());
        }

        $this->assertSame(10000, $this->card->fresh()->currentBalance());
        $this->assertSame(1, DB::table('card_transactions')->where('card_id', (int) $this->card->id)->count());
    }

    public function test_bucket_belum_dialokasikan_tidak_bisa_dimutasi_langsung(): void
    {
        $this->expectException(PrepaidBusinessException::class);
        $this->expectExceptionMessage('kodeGate harus positif');

        app(CardLedger::class)->credit(card: $this->card, amount: 10000, kodeGate: 0);
    }
}
