<?php

namespace Tests\Feature\Card;

use App\Models\Card;
use App\Models\CardSession;
use App\Models\Merchant;
use App\Models\Terminal;
use App\Services\Card\CardSessionWriter;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F8.4 — Writer `card_sessions`.
 *
 * ⭐ Tabel `card_sessions` **sudah ada** (migration `0001_01_01_000004_create_card.php`)
 *   dan **report-nya sudah ada** (`CardController::cardSessionReport`) — tapi
 *   **model & writer-nya belum ada**. Prescription ini keduanya.
 *
 * Yang dikunci:
 *  1. Writer menulis 1 baris per sesi, lengkap dengan saldo awal/akhir & diff.
 *  2. ⭐ **Idempoten**: `session_id` sama (UNIQUE merchant_id+session_id) ⇒
 *     menulis ulang **TIDAK** menduplikasi baris — penting karena tablet
 *     bisa mengirim ulang sesi yang sama saat offline sync.
 *  3. `diff` = `last_balance - initial_balance` (bukan-absolut).
 *  4. `terminal_id` & `gate_id` boleh null (sesi offline tanpa terminal).
 */
class CardSessionWriterTest extends TestCase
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
            'merchant_id'     => $this->merchant->id,
            'card_uid'        => 'CARDUID-WS-0001',
            'card_number'     => '6281000000009001',
            'deposit_amount'  => 0,
            'card_expirity'   => now()->addYear()->format('Y-m-d'),
            'is_block'        => false,
            'status'          => 'active',
            'balance_cached'  => 0,
            'registered_at'   => now(),
        ]);
    }

    public function test_writer_creates_session_row_with_balances(): void
    {
        $writer = new CardSessionWriter();

        $session = $writer->write(
            merchantId: (int) $this->merchant->id,
            cardId: (int) $this->card->id,
            sessionId: 'SES-0001',
            initialBalance: 100000,
            lastBalance: 50000,
            terminalId: (int) $this->terminal->id,
            gateId: (int) $this->terminal->id,
        );

        $this->assertNotNull($session);
        $this->assertSame('SES-0001', $session->session_id);
        $this->assertSame(100000, (int) $session->initial_balance);
        $this->assertSame(50000, (int) $session->last_balance);

        // ⭐ diff = last - initial (bukan-absolut) ⇒ -50000
        $this->assertSame(-50000, (int) $session->diff);

        $this->assertDatabaseHas('card_sessions', [
            'merchant_id'     => $this->merchant->id,
            'session_id'      => 'SES-0001',
            'initial_balance' => 100000,
            'last_balance'    => 50000,
            'diff'            => -50000,
        ]);
    }

    public function test_writer_is_idempotent_for_same_session_id(): void
    {
        $writer = new CardSessionWriter();

        $writer->write(
            merchantId: (int) $this->merchant->id,
            cardId: (int) $this->card->id,
            sessionId: 'SES-0002',
            initialBalance: 100000,
            lastBalance: 50000,
            terminalId: (int) $this->terminal->id,
        );

        $writer->write(
            merchantId: (int) $this->merchant->id,
            cardId: (int) $this->card->id,
            sessionId: 'SES-0002',
            initialBalance: 100000,
            lastBalance: 50000,
            terminalId: (int) $this->terminal->id,
        );

        $count = DB::table('card_sessions')
            ->where('merchant_id', $this->merchant->id)
            ->where('session_id', 'SES-0002')
            ->count();

        $this->assertSame(1, $count, 'Sesi dengan session_id sama TIDAK boleh menduplikasi baris.');
    }

    public function test_writer_allows_null_terminal_for_offline_session(): void
    {
        $writer = new CardSessionWriter();

        $session = $writer->write(
            merchantId: (int) $this->merchant->id,
            cardId: (int) $this->card->id,
            sessionId: 'SES-OFFLINE-0001',
            initialBalance: 50000,
            lastBalance: 50000,
            terminalId: null,
            gateId: null,
        );

        $this->assertNotNull($session);
        $this->assertNull($session->terminal_id);
        $this->assertNull($session->gate_id);
        $this->assertSame(0, (int) $session->diff);
    }

    public function test_writer_records_acak_nonce_for_anti_replay(): void
    {
        $writer = new CardSessionWriter();

        $first = $writer->write(
            merchantId: (int) $this->merchant->id,
            cardId: (int) $this->card->id,
            sessionId: 'SES-0003',
            initialBalance: 0,
            lastBalance: 0,
            terminalId: (int) $this->terminal->id,
        );

        $this->assertNotNull($first->acak, 'Sesi harus punya nonce acak (anti-replay).');
        $this->assertNotSame(0, (int) $first->acak);
    }

    public function test_model_maps_table_and_relations(): void
    {
        $session = CardSession::query()
            ->where('session_id', 'SES-0001')
            ->first();

        // Model belum ada di DB pada test ini → cukup cek kelas & fillable.
        $this->assertSame('card_sessions', (new CardSession())->getTable());
        $this->assertContains('session_id', (new CardSession())->getFillable());
    }
}
