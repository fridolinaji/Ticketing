<?php

namespace Tests\Feature\Card;

use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\Merchant;
use App\Models\Terminal;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐⭐⭐ E2E ALUR KARTU TOKEN UID (server-authoritative) — 10 SKENARIO.
 *
 * ⭐ Menutup alur lengkap yang didefinisikan di plan Fase 5 Task 5.1:
 * ```
 * register(UID) → inquiry → top-up confirm → gate deduct → rollback
 * ```
 *
 * ⭐ Yang dikunci (SEMUA harus PASS):
 *  - E1 inquiry tidak mengubah saldo
 *  - E2 top-up confirm menaikkan saldo bucket **1×**
 *  - E3 top-up confirm ulang dengan `approval_code` sama ⇒ saldo TIDAK naik lagi
 *  - E4 gate deduct memotong saldo server, `may_open_barrier = true`
 *  - E5 deduct ulang `reff_no` sama ⇒ replay, saldo TIDAK turun
 *  - E6 deduct <5 detik dengan `reff_no` + `session_id` baru ⇒ 4116
 *  - E7 gate lain ⇒ bucket lain, bucket 1 tidak tersentuh
 *  - E8 tanpa device token ⇒ 401
 *  - E9 dengan device token ⇒ sukses, saldo server berubah
 *  - E10 kartu tak terdaftar ⇒ 65488, saldo tidak berubah
 *
 * ⭐ DB terisolasi (`RefreshDatabase`) — tidak menyentuh DB live.
 */
class GateCardE2EServerTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private Terminal $terminal;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        $this->terminal = Terminal::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();
    }

    // ── helper ──────────────────────────────────────────────────────────

    private function makeCard(array $overrides = []): Card
    {
        $card = Card::create(array_merge([
            'merchant_id'    => (int) $this->merchant->id,
            'card_uid'       => 'UID-E2E-0001',
            'card_number'    => '6281000000010001',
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

    private function devicePost(string $path, array $payload = [])
    {
        return $this->postJson($path, array_merge([
            'debug_token' => env('SEED_DEVICE_TOKEN'),
        ], $payload));
    }

    private function gateBalance(int $cardId, int $kodeGate = 1): int
    {
        return (int) DB::table('card_gate_balances')
            ->where('card_id', $cardId)
            ->where('kode_gate', $kodeGate)
            ->value('last_balance');
    }

    /**
     * ⭐ FASE 1 top-up — inquiry ⇒ membuat `TopupIntent` (approval code).
     *
     * ⭐ Tanpa fase 1, `confirm` akan menolak dengan 1025
     * ("Approval code tidak dikenal") — itu kontraknya, bukan bug.
     */
    private function topupInquiry(Card $card, int $amount = 50000, string $reffNo = 'E2E-INQ-1'): string
    {
        $r = $this->devicePost('/api/v1/topup-inquiry', [
            'tid'         => 'pos-taman-kyai-langgeng-1-0051',
            'username'    => 'kasir01',
            'card_number' => $card->card_number,
            'amount'      => $amount,
            'reff_no'     => $reffNo,
        ]);

        $r->assertOk();
        $this->assertSame(0, (int) $r->json('response.code'));

        $approval = (string) $r->json('data.approval_code');
        $this->assertNotSame('', $approval, 'inquiry harus mengembalikan approval_code');

        return $approval;
    }

    // ═══════════════════════════════════════════════════════════════════
    // E1 — Register (UID) → inquiry: saldo BELUM berubah
    // ═══════════════════════════════════════════════════════════════════

    public function test_e1_register_uid_lalu_inquiry_saldo_belum_berubah(): void
    {
        // Register UID ke server (device baca UID, server daftar).
        $r = $this->devicePost('/api/v1/card/register', [
            'tid'         => 'pos-taman-kyai-langgeng-1-0051',
            'card_uid'    => 'UID-E2E-0001',
            'card_number' => '6281000000010001',
        ]);

        $r->assertOk();
        $this->assertSame(0, (int) $r->json('response.code'));

        $card = Card::where('card_uid', 'UID-E2E-0001')->firstOrFail();
        $this->assertNotEmpty($card->card_expirity, 'persona default server WAJIB terisi');

        // Inquiry ⇒ saldo bucket dibaca, TIDAK berubah.
        $before = $this->gateBalance((int) $card->id);

        $r2 = $this->devicePost('/dolan/v1/card/inquiry', [
            'card_uid' => 'UID-E2E-0001',
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ]);

        $r2->assertOk();
        $this->assertSame(200, $r2->json('response.code'));
        $this->assertSame($before, $this->gateBalance((int) $card->id));
    }

    // ═══════════════════════════════════════════════════════════════════
    // E2 — Top-up confirm: saldo bucket naik 1×
    // ═══════════════════════════════════════════════════════════════════

    public function test_e2_topup_confirm_menaikkan_saldo_bucket_sekali(): void
    {
        $card = $this->makeCard();
        $before = $this->gateBalance((int) $card->id);

        // ⭐ Fase 1 — inquiry membuat approval code.
        $approval = $this->topupInquiry($card, amount: 50000, reffNo: 'E2-INQ-1');

        // ⭐ Fase 2 — confirm: server yang mengkreditkan saldo.
        $r = $this->devicePost('/api/v1/topup-confirm', [
            'tid'           => 'pos-taman-kyai-langgeng-1-0051',
            'username'      => 'kasir01',
            'card_number'   => $card->card_number,
            'approval_code' => $approval,
            'reff_no'       => 'REFF-E2E-1',
            'payment_method'=> 'cash',
        ]);

        $r->assertOk();
        $this->assertSame(0, (int) $r->json('response.code'));

        $after = $this->gateBalance((int) $card->id);
        $this->assertGreaterThan($before, $after, 'saldo bucket harus naik setelah top-up');
        $this->assertSame(
            $before + 50000,
            $after,
            'saldo bucket harus naik tepat sebesar amount top-up',
        );
    }

    // ═══════════════════════════════════════════════════════════════════
    // E3 — Top-up confirm ulang (approval_code sama) ⇒ TIDAK naik lagi
    // ═══════════════════════════════════════════════════════════════════

    public function test_e3_topup_confirm_ulang_tidak_menaikkan_saldo_lagi(): void
    {
        $card = $this->makeCard();
        $before = $this->gateBalance((int) $card->id);

        $approval = $this->topupInquiry($card, amount: 50000, reffNo: 'E3-INQ-1');

        $payload = [
            'tid'           => 'pos-taman-kyai-langgeng-1-0051',
            'username'      => 'kasir01',
            'card_number'   => $card->card_number,
            'approval_code' => $approval,
            'reff_no'       => 'REFF-E2E-2',
            'payment_method'=> 'cash',
        ];

        $this->devicePost('/api/v1/topup-confirm', $payload)->assertOk();
        $afterFirst = $this->gateBalance((int) $card->id);

        // ⭐ Konfirmasi pertama HARUS benar-benar mengkreditkan — kalau tidak,
        //   test idempotensi ini jadi tidak berarti.
        $this->assertSame(
            $before + 50000,
            $afterFirst,
            'confirm pertama harus mengkreditkan saldo',
        );

        // ⭐ Approval code SAMA ⇒ idempoten.
        $this->devicePost('/api/v1/topup-confirm', $payload)->assertOk();
        $afterSecond = $this->gateBalance((int) $card->id);

        $this->assertSame(
            $afterFirst,
            $afterSecond,
            'approval_code sama ⇒ saldo TIDAK boleh naik lagi (idempoten)',
        );
    }

    // ═══════════════════════════════════════════════════════════════════
    // E4 — Gate deduct: saldo server turun, may_open_barrier = true
    // ═══════════════════════════════════════════════════════════════════

    public function test_e4_gate_deduct_memotong_saldo_server_dan_boleh_buka_palang(): void
    {
        $card = $this->makeCard();
        $before = $this->gateBalance((int) $card->id);

        $r = $this->devicePost('/dolan/v1/card/deduct', [
            'card_uid' => $card->card_uid,
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'  => 'E4-DEDUCT-1',
        ]);

        $r->assertOk();
        $this->assertSame(200, $r->json('response.code'));
        $this->assertTrue((bool) $r->json('data.may_open_barrier'));

        $after = $this->gateBalance((int) $card->id);
        $this->assertLessThan($before, $after, 'saldo SERVER yang dipotong');
    }

    // ═══════════════════════════════════════════════════════════════════
    // E5 — Deduct ulang dengan reff_no SAMA ⇒ replay, saldo tidak turun
    // ═══════════════════════════════════════════════════════════════════

    public function test_e5_deduct_ulang_reff_no_sama_adalah_replay(): void
    {
        $card = $this->makeCard();

        $payload = [
            'card_uid' => $card->card_uid,
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'  => 'E5-DEDUCT-1',
        ];

        $this->devicePost('/dolan/v1/card/deduct', $payload)->assertOk();
        $afterFirst = $this->gateBalance((int) $card->id);

        $r2 = $this->devicePost('/dolan/v1/card/deduct', $payload);

        $r2->assertOk();
        $this->assertSame(
            $afterFirst,
            $this->gateBalance((int) $card->id),
            'replay (reff_no sama) ⇒ saldo TIDAK boleh turun lagi',
        );
    }

    // ═══════════════════════════════════════════════════════════════════
    // E6 — Deduct <5 detik dengan reff_no + session_id BARU ⇒ 4116
    // ═══════════════════════════════════════════════════════════════════

    public function test_e6_deduct_cepat_dengan_reff_baru_menghasilkan_4116(): void
    {
        $card = $this->makeCard();
        $before = $this->gateBalance((int) $card->id);

        // Tap pertama.
        $this->devicePost('/dolan/v1/card/deduct', [
            'card_uid'   => $card->card_uid,
            'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'    => 'E6-DEDUCT-A',
            'session_id' => 'SESS-E6-A',
        ])->assertOk();

        $afterFirst = $this->gateBalance((int) $card->id);

        // ⭐ Tap kedua < 5 detik, reff_no & session_id BERBEDA ⇒ double-scan.
        $r = $this->devicePost('/dolan/v1/card/deduct', [
            'card_uid'   => $card->card_uid,
            'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'    => 'E6-DEDUCT-B',
            'session_id' => 'SESS-E6-B',
        ]);

        $r->assertOk();
        $this->assertSame(4116, (int) $r->json('response.code'), 'double-scan ⇒ 4116');
        $this->assertFalse((bool) $r->json('data.may_open_barrier'));
        $this->assertSame(
            $afterFirst,
            $this->gateBalance((int) $card->id),
            'double-scan ⇒ saldo TIDAK boleh turun lagi',
        );
        $this->assertLessThan($before, $afterFirst);
    }

    // ═══════════════════════════════════════════════════════════════════
    // E7 — Gate berbeda ⇒ bucket berbeda, bucket 1 tidak tersentuh
    // ═══════════════════════════════════════════════════════════════════

    public function test_e7_gate_berbeda_tidak_menyentuh_bucket_gate_1(): void
    {
        $card = $this->makeCard();

        // Bucket gate 2 untuk kartu yang sama.
        DB::table('card_gate_balances')->insert([
            'merchant_id'  => (int) $this->merchant->id,
            'card_id'      => (int) $card->id,
            'kode_gate'    => 2,
            'prev_balance' => 100000,
            'last_balance' => 100000,
            'diff'         => 0,
            'updated_at'   => now(),
        ]);

        $gate1Before = $this->gateBalance((int) $card->id, 1);
        $gate2Before = $this->gateBalance((int) $card->id, 2);

        $this->devicePost('/dolan/v1/card/deduct', [
            'card_uid' => $card->card_uid,
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'  => 'E7-DEDUCT-1',
        ])->assertOk();

        // ⭐ Gate 1 (mapping terminal) yang berubah.
        $this->assertLessThan($gate1Before, $this->gateBalance((int) $card->id, 1));
        $this->assertSame(
            $gate2Before,
            $this->gateBalance((int) $card->id, 2),
            'bucket gate lain TIDAK boleh tersentuh',
        );
    }

    // ═══════════════════════════════════════════════════════════════════
    // E8 — Tanpa device token ⇒ 401
    // ═══════════════════════════════════════════════════════════════════

    public function test_e8_tanpa_device_token_ditolak_401(): void
    {
        $r = $this->postJson('/dolan/v1/card/deduct', [
            'card_uid' => 'UID-E2E-0001',
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'  => 'E8-DEDUCT-1',
        ]);

        $r->assertStatus(401);
    }

    // ═══════════════════════════════════════════════════════════════════
    // E9 — Dengan device token ⇒ sukses, saldo server berubah
    // ═══════════════════════════════════════════════════════════════════

    public function test_e9_dengan_device_token_saldo_server_berubah(): void
    {
        $card = $this->makeCard();
        $before = $this->gateBalance((int) $card->id);

        $r = $this->devicePost('/dolan/v1/card/deduct', [
            'card_uid' => $card->card_uid,
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'  => 'E9-DEDUCT-1',
        ]);

        $r->assertOk();
        $this->assertSame(200, $r->json('response.code'));
        $this->assertNotSame($before, $this->gateBalance((int) $card->id));
    }

    // ═══════════════════════════════════════════════════════════════════
    // E10 — Kartu tak terdaftar ⇒ 65488, saldo tidak berubah
    // ═══════════════════════════════════════════════════════════════════

    public function test_e10_kartu_tak_terdaftar_ditolak_65488(): void
    {
        $card = $this->makeCard();
        $before = $this->gateBalance((int) $card->id);

        $r = $this->devicePost('/dolan/v1/card/deduct', [
            'card_uid' => 'UID-TIDAK-TERDAFTAR',
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'  => 'E10-DEDUCT-1',
        ]);

        $r->assertOk();
        $this->assertSame(65488, (int) $r->json('response.code'));
        $this->assertFalse((bool) $r->json('data.may_open_barrier'));
        $this->assertSame($before, $this->gateBalance((int) $card->id));
    }
}
