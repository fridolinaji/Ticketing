<?php

namespace Tests\Feature\Card;

use App\Models\Card;
use App\Models\Merchant;
use App\Models\Terminal;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F8.4 — API web mode KARTU (surface web, sesi staf).
 *
 * ⭐ Dua permukaan:
 *  - Loket (`/api/web/loket/card/*`) — registrasi, cari, top-up 2 fase
 *  - Gate  (`/api/web/gate/card/*`)  — inquiry, deduct, rollback
 *
 * ⭐ Yang dikunci:
 *  1. Tanpa login ⇒ **401**.
 *  2. Tanpa permission ⇒ **403**.
 *  3. Endpoint yang MENULIS ⇒ butuh lisensi aktif (`license` middleware).
 *  4. Tenant dari **sesi**, bukan body ⇒ kartu tenant lain tidak terlihat.
 *  5. Error bisnis ⇒ HTTP 200 + `response.code` (kontrak `PrepaidResponse`).
 *  6. ⭐ **Urutan**: `deduct` (server) harus sukses **sebelum** web app
 *     membuka palang —_endpoint `deduct` mengembalikan `may_open_barrier`
 *     hanya kalau potong saldo sukses.
 */
class CardWebApiTest extends TestCase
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
            'card_uid'       => 'UID-WEB-0001',
            'card_number'    => '6281000000008001',
            'deposit_amount' => 0,
            'card_expirity'  => now()->addYear()->format('Y-m-d'),
            'is_block'       => false,
            'status'         => 'active',
            'balance_cached' => 100000,
            'registered_at'  => now(),
        ], $overrides));

        // ⭐ FASE 4 — saldootorisasi dibaca dari bucket `kode_gate`,
        //   bukan dari `balance_cached` (agregat display, D3).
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

    // ═══════════════════════════════════════════════════════════════════
    // AUTH
    // ═══════════════════════════════════════════════════════════════════

    public function test_loket_card_endpoints_require_login(): void
    {
        $this->postJson('/api/web/loket/card/register', ['card_uid' => 'UID-X'])
            ->assertStatus(401);
    }

    public function test_gate_card_endpoints_require_login(): void
    {
        $this->postJson('/api/web/gate/card/inquiry', [
            'card_uid' => 'UID-X', 'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertStatus(401);
    }

    public function test_loket_card_register_requires_permission(): void
    {
        $user = $this->userWithoutPermission('transaction.topup');

        $this->actingAs($user)
            ->postJson('/api/web/loket/card/register', ['card_uid' => 'UID-X'])
            ->assertStatus(403);
    }

    public function test_gate_card_deduct_requires_permission(): void
    {
        $user = $this->userWithoutPermission('transaction.redeem');

        $this->actingAs($user)
            ->postJson('/api/web/gate/card/deduct', [
                'card_uid' => 'UID-X', 'terminal' => 'pos-taman-kyai-langgeng-1-0051', 'reff_no' => 'R1',
            ])
            ->assertStatus(403);
    }

    // ═══════════════════════════════════════════════════════════════════
    // LOKET — registrasi
    // ═══════════════════════════════════════════════════════════════════

    public function test_loket_register_card_creates_active_card(): void
    {
        $response = $this->actingAs($this->admin)->postJson('/api/web/loket/card/register', [
            'card_number'   => '6281000000008100',
            'card_uid'      => 'UID-WEB-REG-0001',
            'card_expirity' => now()->addYear()->format('Y-m-d'),
            'balance'       => 25000,
        ]);

        $response->assertStatus(200);

        $data = $response->json('data');
        $this->assertSame('UID-WEB-REG-0001', $data['card_uid']);
        $this->assertSame('active', $data['status']);
        $this->assertSame(25000, $data['balance']);

        $this->assertDatabaseHas('cards', [
            'merchant_id' => $this->merchant->id,
            'card_uid'    => 'UID-WEB-REG-0001',
            'status'      => 'active',
        ]);
    }

    public function test_loket_register_duplicate_returns_business_code(): void
    {
        $this->makeCard(['card_uid' => 'UID-WEB-DUP']);

        $response = $this->actingAs($this->admin)->postJson('/api/web/loket/card/register', [
            'card_uid' => 'UID-WEB-DUP',
        ]);

        // ⭐ Error bisnis ⇒ HTTP 200 + response.code (kontrak PrepaidResponse).
        $response->assertStatus(200);
        $this->assertNotSame(0, $response->json('response.code'));
    }

    public function test_loket_card_search_returns_balance(): void
    {
        $card = $this->makeCard();

        $response = $this->actingAs($this->admin)
            ->getJson('/api/web/loket/card/search?card_uid='.$card->card_uid);

        $response->assertStatus(200);
        $this->assertSame(100000, $response->json('data.balance'));
    }

    public function test_loket_card_list_returns_tenant_cards(): void
    {
        $this->makeCard();

        $response = $this->actingAs($this->admin)->getJson('/api/web/loket/card/list');

        $response->assertStatus(200);
        $this->assertCount(1, $response->json('data.cards'));
    }

    // ═══════════════════════════════════════════════════════════════════
    // LOKET — top-up 2 fase
    // ═══════════════════════════════════════════════════════════════════

    public function test_loket_topup_inquiry_does_not_credit_balance(): void
    {
        $card = $this->makeCard(['balance_cached' => 0]);

        $response = $this->actingAs($this->admin)->postJson('/api/web/loket/card/topup/inquiry', [
            'card_uid' => $card->card_uid,
            'amount'   => 50000,
            'kode_gate'=> 1,
        ]);

        $response->assertStatus(200);
        $this->assertNotEmpty($response->json('data.approval_code'));

        // ⭐ Inquiry TIDAK boleh mengkreditkan saldo.
        $this->assertSame(0, (int) $card->fresh()->balance_cached);
    }

    public function test_loket_topup_inquiry_requires_gate_selection(): void
    {
        // ⭐ O1 — top-up generic WAJIB memilih wahana. Tanpa `kode_gate`
        //   dan tanpa terminal yang punya mapping ⇒ DITOLAK (fail-closed),
        //   bukan dikreditkan ke bucket sembarang.
        $card = $this->makeCard(['balance_cached' => 0]);

        $response = $this->actingAs($this->admin)->postJson('/api/web/loket/card/topup/inquiry', [
            'card_uid' => $card->card_uid,
            'amount'   => 50000,
        ]);

        $response->assertStatus(200);
        $this->assertSame(1025, (int) $response->json('response.code'));
        $this->assertNull($response->json('data.approval_code'));
    }

    public function test_loket_topup_inquiry_binds_selected_gate(): void
    {
        $card = $this->makeCard(['balance_cached' => 0]);

        $response = $this->actingAs($this->admin)->postJson('/api/web/loket/card/topup/inquiry', [
            'card_uid' => $card->card_uid,
            'amount'   => 50000,
            'kode_gate'=> 1,
        ]);

        $response->assertStatus(200);
        $this->assertNotEmpty($response->json('data.approval_code'));
        // ⭐ Gate yang dipilih harus ikut terikat di approval.
        $this->assertSame('1', (string) $response->json('data.kode_gate'));
    }

    public function test_loket_card_list_uses_business_envelope(): void
    {
        // ⭐ Endpoint kartu WAJIB pakai envelope bisnis `response.code = 0`
        //   (NO_ERROR) — `normalizeCardResponse` di frontend hanya menerima
        //   `code === 0` sebagai sukses. `code = 200` ⇒ UI selalu "gagal".
        $response = $this->actingAs($this->admin)->getJson('/api/web/loket/card/list');

        $response->assertStatus(200);
        $this->assertSame(0, (int) $response->json('response.code'));
    }

    public function test_loket_wahana_list_returns_tenant_gates(): void
    {
        $response = $this->actingAs($this->admin)->getJson('/api/web/loket/card/wahana');

        $response->assertStatus(200);
        $this->assertSame(0, (int) $response->json('response.code'));

        $gates = collect($response->json('data.wahana'))
            ->pluck('kode_gate')
            ->map(fn ($v) => (int) $v)
            ->all();

        // ⭐ Gate yang dipakai tenant harus muncul sebagai pilihan O1.
        $this->assertContains(1, $gates);
    }

    public function test_loket_topup_confirm_credits_balance(): void
    {
        $card = $this->makeCard(['balance_cached' => 0]);

        $inquiry = $this->actingAs($this->admin)->postJson('/api/web/loket/card/topup/inquiry', [
            'card_uid' => $card->card_uid,
            'amount'   => 50000,
            'kode_gate'=> 1,
        ])->json('data');

        $response = $this->actingAs($this->admin)->postJson('/api/web/loket/card/topup/confirm', [
            'approval_code' => $inquiry['approval_code'],
            'reff_no'       => 'REFF-TOPUP-0001',
        ]);

        $response->assertStatus(200);
        $this->assertSame(50000, (int) $card->fresh()->balance_cached);
    }

    public function test_loket_topup_confirm_twice_does_not_double_credit(): void
    {
        $card = $this->makeCard(['balance_cached' => 0]);

        $inquiry = $this->actingAs($this->admin)->postJson('/api/web/loket/card/topup/inquiry', [
            'card_uid' => $card->card_uid,
            'amount'   => 50000,
            'kode_gate'=> 1,
        ])->json('data');

        $payload = ['approval_code' => $inquiry['approval_code'], 'reff_no' => 'REFF-TOPUP-0002'];

        $this->actingAs($this->admin)->postJson('/api/web/loket/card/topup/confirm', $payload);
        $this->actingAs($this->admin)->postJson('/api/web/loket/card/topup/confirm', $payload);

        $this->assertSame(50000, (int) $card->fresh()->balance_cached);
    }

    // ═══════════════════════════════════════════════════════════════════
    // GATE — inquiry / deduct / rollback
    // ═══════════════════════════════════════════════════════════════════

    public function test_gate_inquiry_returns_fee_without_changing_balance(): void
    {
        $card = $this->makeCard();

        $response = $this->actingAs($this->admin)->postJson('/api/web/gate/card/inquiry', [
            'card_uid' => $card->card_uid,
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ]);

        $response->assertStatus(200);
        $this->assertSame(100000, $response->json('data.balance_before'));
        $this->assertGreaterThan(0, $response->json('data.fee'));
        $this->assertSame(100000, (int) $card->fresh()->balance_cached);
    }

    public function test_gate_deduct_may_open_barrier_only_after_success(): void
    {
        $card = $this->makeCard();

        $response = $this->actingAs($this->admin)->postJson('/api/web/gate/card/deduct', [
            'card_uid' => $card->card_uid,
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'  => 'REFF-GATE-0001',
        ]);

        $response->assertStatus(200);

        // ⭐ Sinyal "boleh buka palang" hanya kalau potong saldo sukses.
        $this->assertTrue($response->json('data.may_open_barrier'));
        $this->assertLessThan(100000, (int) $card->fresh()->balance_cached);
    }

    public function test_gate_deduct_with_insufficient_balance_does_not_allow_barrier(): void
    {
        $card = $this->makeCard(['balance_cached' => 1000]);

        $response = $this->actingAs($this->admin)->postJson('/api/web/gate/card/deduct', [
            'card_uid' => $card->card_uid,
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'  => 'REFF-GATE-0002',
        ]);

        $response->assertStatus(200);

        // ⭐ Gagal ⇒ palang TIDAK boleh dibuka.
        $this->assertFalse($response->json('data.may_open_barrier'));
        $this->assertSame(4099, $response->json('response.code'));
        $this->assertSame(1000, (int) $card->fresh()->balance_cached);
    }

    public function test_gate_rollback_restores_balance(): void
    {
        $card = $this->makeCard();

        $this->actingAs($this->admin)->postJson('/api/web/gate/card/deduct', [
            'card_uid' => $card->card_uid,
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'  => 'REFF-GATE-RB-0001',
        ]);

        $response = $this->actingAs($this->admin)->postJson('/api/web/gate/card/rollback', [
            'card_uid' => $card->card_uid,
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'  => 'REFF-GATE-RB-0001',
        ]);

        $response->assertStatus(200);
        $this->assertSame(100000, (int) $card->fresh()->balance_cached);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Isolasi tenant
    // ═══════════════════════════════════════════════════════════════════

    public function test_gate_cannot_see_card_from_other_tenant(): void
    {
        $other = Merchant::create(['code' => 'TENANTOK', 'name' => 'Tenant O', 'active' => true]);

        Card::create([
            'merchant_id'    => (int) $other->id,
            'card_uid'       => 'UID-OTHER-0001',
            'deposit_amount' => 0,
            'is_block'       => false,
            'status'         => 'active',
            'balance_cached' => 100000,
            'registered_at'  => now(),
        ]);

        $response = $this->actingAs($this->admin)->postJson('/api/web/gate/card/inquiry', [
            'card_uid' => 'UID-OTHER-0001',
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ]);

        $response->assertStatus(200);
        $this->assertSame(65488, $response->json('response.code'));
    }

    public function test_gate_terminal_from_other_tenant_is_rejected(): void
    {
        $card = $this->makeCard();

        $response = $this->actingAs($this->admin)->postJson('/api/web/gate/card/inquiry', [
            'card_uid' => $card->card_uid,
            'terminal' => 'TERMINAL-ENTAH',
        ]);

        $response->assertStatus(200);
        $this->assertNotSame(0, $response->json('response.code'));
    }

    // ═══════════════════════════════════════════════════════════════════
    // Helper
    // ═══════════════════════════════════════════════════════════════════

    /**
     * ⭐ User TANPA permission tertentu.
     *
     * Permission dibaca dari `role_permissions` via role efektif user, dan
     * `SuperAdmin` selalu lolos ⇒ butuh role NON-SuperAdmin yang tidak
     * punya permission itu.
     */
    private function userWithoutPermission(string $permission): User
    {
        $merchantId = (int) $this->merchant->id;

        // Role "Tanpa Akses" — ada, tapi tanpa permission transaksi.
        $role = \App\Models\Role::updateOrCreate(
            ['merchant_id' => $merchantId, 'code' => 'TanpaAkses'],
            ['name' => 'Tanpa Akses', 'landing_route' => '/dashboard', 'is_system' => false],
        );

        $user = User::updateOrCreate(
            ['merchant_id' => $merchantId, 'username' => 'tanpa-akses'],
            [
                'full_name'  => 'Tanpa Akses',
                // ⭐ `user_type` NOT NULL + CHECK (admin|merchant_user|pos_user|outlet_user).
                'user_type'  => 'pos_user',
                'role_id'    => $role->id,
                'role_name'  => $role->code,
                'is_active'  => true,
                'password_hash' => \Illuminate\Support\Facades\Hash::make('rahasia123'),
            ],
        );

        $this->assertFalse(
            $user->fresh()->hasPermission($permission),
            'User test memang tidak boleh punya permission '.$permission,
        );

        return $user->fresh();
    }
}
