<?php

namespace Tests\Feature\Card;

use App\Models\Card;
use App\Models\CardTransaction;
use App\Models\Merchant;
use App\Models\Terminal;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ FASE 1 — GUARD ANTI-DOUBLE-SCAN (server-side).
 *
 * ⭐ Latar: kartu tidak lagi ditulis (K-C), jadi **counter MIFARE mati**.
 *   Proteksi tap ganda WAJIB pindah ke server.
 *
 * ⭐ Aturan yang dikunci:
 *   G1 — `reff_no` sama            ⇒ REPLAY (potong lagi TIDAK, may_open_barrier=false)
 *   G2 — `session_id` sama         ⇒ REPLAY
 *   G3 — reff & session BERBEDA,
 *        tap sebelumnya < 5 detik   ⇒ DOUBLE-SCAN ⇒ kode 4116, saldo TIDAK berubah
 *   G4 — reff & session BERBEDA,
 *        tap sebelumnya ≥ 5 detik   ⇒ TAP SAH ⇒ potong normal
 *
 * ⭐ Jendela 5 detik dipilih karena `CardReaderPoller` sudah menunggu kartu
 *   dicabut (`cardRemovalTimeoutMs = 2500L`) ⇒ kartu tertinggal tidak memicu
 *   tap ulang dari device. Jendela server hanya menutup tap ganda SENGAJA.
 */
class CardDoubleTapGuardTest extends TestCase
{
    use RefreshDatabase;

    private User $admin;
    private Merchant $merchant;
    private Terminal $terminal;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->admin = User::where('username', 'admin')->firstOrFail();
        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        $this->terminal = Terminal::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();
    }

    private function makeCard(array $overrides = []): Card
    {
        $card = Card::create(array_merge([
            'merchant_id'    => (int) $this->merchant->id,
            'card_uid'       => 'UID-DT-0001',
            'card_number'    => '6281000000009001',
            'deposit_amount' => 0,
            'card_expirity'  => now()->addYear()->format('Y-m-d'),
            'is_block'       => false,
            'status'         => 'active',
            'balance_cached' => 100000,
            'registered_at'  => now(),
        ], $overrides));

        DB::table('card_gate_balances')->insert([
            'merchant_id'  => (int) $this->merchant->id,
            'card_id'      => (int) $card->id,
            'kode_gate'    => 1,
            'prev_balance' => (int) $card->balance_cached,
            'last_balance' => (int) $card->balance_cached,
            'diff'         => 0,
            'updated_at'   => now(),
        ]);

        return $card;
    }

    /**
     * @return array{status:int, code:int|null, may_open:bool, data:array}
     */
    private function deduct(array $body): array
    {
        $response = $this->actingAs($this->admin)->postJson('/api/web/gate/card/deduct', $body);

        return [
            'status'      => $response->getStatusCode(),
            'code'        => $response->json('response.code'),
            'may_open'    => (bool) $response->json('data.may_open_barrier'),
            'data'        => (array) $response->json('data', []),
        ];
    }

    private function deductCount(int $cardId): int
    {
        return CardTransaction::query()->where('card_id', $cardId)->count();
    }

    private function gateBalance(int $cardId, int $kodeGate = 1): int
    {
        return (int) DB::table('card_gate_balances')
            ->where('card_id', $cardId)
            ->where('kode_gate', $kodeGate)
            ->value('last_balance');
    }

    // ═══════════════════════════════════════════════════════════════════
    // G3 — double-scan: reff & session BERBEDA, < 5 detik ⇒ 4116
    // ═══════════════════════════════════════════════════════════════════

    public function test_tap_kedua_dengan_reff_berbeda_dalam_5_detik_ditolak(): void
    {
        $card = $this->makeCard();

        // ── Tap pertama — sah.
        $r1 = $this->deduct([
            'card_uid'   => $card->card_uid,
            'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'    => 'REFF-DT-1',
            'session_id' => 'SES-DT-1',
        ]);

        $this->assertSame(200, $r1['status']);
        $this->assertTrue($r1['may_open'], 'tap pertama harus boleh buka palang');

        $balanceAfterFirst = $this->gateBalance((int) $card->id);

        // ── Tap kedua — reff & session BERBEDA (tap 2x dalam 1 detik).
        $r2 = $this->deduct([
            'card_uid'   => $card->card_uid,
            'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'    => 'REFF-DT-2',
            'session_id' => 'SES-DT-2',
        ]);

        $this->assertSame(200, $r2['status']);
        $this->assertSame(4116, $r2['code'], 'tap kedua <5 detik harus ditolak 4116');
        $this->assertFalse($r2['may_open'], 'tap yang ditolak TIDAK boleh buka palang');

        // ⭐ Saldo TIDAK berubah — hanya 1 deduct.
        $this->assertSame(1, $this->deductCount((int) $card->id), 'hanya boleh 1 transaksi deduct');
        $this->assertSame(
            $balanceAfterFirst,
            $this->gateBalance((int) $card->id),
            'saldo bucket gate TIDAK boleh berubah karena tap kedua ditolak'
        );
    }

    // ═══════════════════════════════════════════════════════════════════
    // G4 — reff & session BERBEDA, ≥ 5 detik ⇒ tap sah
    // ═══════════════════════════════════════════════════════════════════

    public function test_tap_kedua_setelah_jendela_waktu_diterima(): void
    {
        $card = $this->makeCard();

        $r1 = $this->deduct([
            'card_uid'   => $card->card_uid,
            'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'    => 'REFF-DT-OK-1',
            'session_id' => 'SES-DT-OK-1',
        ]);
        $this->assertTrue($r1['may_open']);

        // ⭐ Majukan waktu "tap sebelumnya" ke luar jendela (> 5 detik lalu).
        CardTransaction::query()
            ->where('card_id', (int) $card->id)
            ->update(['created_at' => now()->subSeconds(30)]);

        $r2 = $this->deduct([
            'card_uid'   => $card->card_uid,
            'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'    => 'REFF-DT-OK-2',
            'session_id' => 'SES-DT-OK-2',
        ]);

        $this->assertSame(200, $r2['status']);
        $this->assertNotSame(4116, $r2['code'], 'tap setelah jendela waktu harus sah');
        $this->assertTrue($r2['may_open'], 'tap sah harus boleh buka palang');
        $this->assertSame(2, $this->deductCount((int) $card->id));
    }

    // ═══════════════════════════════════════════════════════════════════
    // G1 — reff_no sama ⇒ REPLAY (bukan double-scan)
    // ═══════════════════════════════════════════════════════════════════

    public function test_reff_no_sama_menghasilkan_replay_bukan_double_scan(): void
    {
        $card = $this->makeCard();

        $body = [
            'card_uid'   => $card->card_uid,
            'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'    => 'REFF-DT-SAMA',
            'session_id' => 'SES-DT-SAMA',
        ];

        $r1 = $this->deduct($body);
        $r2 = $this->deduct($body);

        $this->assertTrue($r1['may_open']);
        $this->assertFalse($r2['may_open'], 'replay TIDAK boleh buka palang');
        $this->assertNotSame(4116, $r2['code'], 'replay bukan double-scan');
        $this->assertSame(1, $this->deductCount((int) $card->id), 'replay tidak boleh potong lagi');
    }

    // ═══════════════════════════════════════════════════════════════════
    // G2 — session_id sama ⇒ REPLAY
    // ═══════════════════════════════════════════════════════════════════

    public function test_session_id_sama_dengan_reff_berbeda_menghasilkan_replay(): void
    {
        $card = $this->makeCard();

        $r1 = $this->deduct([
            'card_uid'   => $card->card_uid,
            'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'    => 'REFF-DT-SES-1',
            'session_id' => 'SES-DT-SAMA-X',
        ]);
        $this->assertTrue($r1['may_open']);

        // ⭐ session_id SAMA ⇒ sesi yang sama ⇒ replay, bukan double-scan.
        $r2 = $this->deduct([
            'card_uid'   => $card->card_uid,
            'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'    => 'REFF-DT-SES-2',
            'session_id' => 'SES-DT-SAMA-X',
        ]);

        $this->assertFalse($r2['may_open'], 'session sama ⇒ TIDAK boleh buka palang');
        $this->assertNotSame(4116, $r2['code'], 'session sama ⇒ replay, bukan 4116');
        $this->assertSame(1, $this->deductCount((int) $card->id));
    }

    // ═══════════════════════════════════════════════════════════════════
    // Isolasi gate — double-scan di gate A TIDAK menyentuh gate B
    // ═══════════════════════════════════════════════════════════════════

    public function test_double_scan_hanya_menyentuh_gate_yang_sama(): void
    {
        $card = $this->makeCard();

        // Bucket gate kedua (kode_gate = 7) — saldo sendiri.
        DB::table('card_gate_balances')->insert([
            'merchant_id'  => (int) $this->merchant->id,
            'card_id'      => (int) $card->id,
            'kode_gate'    => 7,
            'prev_balance' => 100000,
            'last_balance' => 100000,
            'diff'         => 0,
            'updated_at'   => now(),
        ]);

        $r1 = $this->deduct([
            'card_uid'   => $card->card_uid,
            'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'    => 'REFF-DT-G7-1',
            'session_id' => 'SES-DT-G7-1',
        ]);
        $this->assertTrue($r1['may_open']);

        $balanceGate7 = $this->gateBalance((int) $card->id, 7);

        // Tap kedua di gate yang sama (< 5 detik) ⇒ 4116, saldo gate 7 tak berubah.
        $r2 = $this->deduct([
            'card_uid'   => $card->card_uid,
            'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'    => 'REFF-DT-G7-2',
            'session_id' => 'SES-DT-G7-2',
        ]);

        $this->assertSame(4116, $r2['code']);
        $this->assertSame(
            $balanceGate7,
            $this->gateBalance((int) $card->id, 7),
            'gate lain tidak boleh tersentuh'
        );
    }

    // ═══════════════════════════════════════════════════════════════════
    // `session_id` dari payload dipakai (fitur SUDAH ada — test ini mengunci)
    // ═══════════════════════════════════════════════════════════════════

    public function test_session_id_dari_payload_dipakai_di_response(): void
    {
        $card = $this->makeCard();

        $r = $this->deduct([
            'card_uid'   => $card->card_uid,
            'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'    => 'REFF-SES-EXPLICIT',
            'session_id' => 'SES-EXPLICIT-123',
        ]);

        $this->assertSame('SES-EXPLICIT-123', $r['data']['session_id']);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Kode error
    // ═══════════════════════════════════════════════════════════════════

    public function test_kode_double_scan_terdefinisi(): void
    {
        $this->assertSame(4116, \App\Support\Prepaid\TicketingCode::ERROR_DOUBLE_SCAN);
    }
}
