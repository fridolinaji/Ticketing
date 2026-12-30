<?php

namespace Tests\Feature\Report;

use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\CardTransaction;
use App\Models\GateSector;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;
use Tests\TestCase;

/**
 * ⭐ FASE 7 — Laporan per wahana, fee per gate, tampilan loket.
 *
 * Plan: `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md` Fase 7.
 *
 * Sub-item yang dijaga di sini (bagian BACKEND):
 *  1. ⭐ **STOP condition** — laporan "pendapatan per wahana" **cocok dengan
 *     penjumlahan bucket** (`card_gate_balances`), bukan angka terpisah.
 *  2. ⭐ Report `+ kode_gate` — rekap per wahana memuat `kode_gate`.
 *  3. ⭐ `GateController::sync` → **fee per `kode_gate`**, BUKAN
 *     `$products->first()` (1 gate bisa melayani beberapa wahana).
 *  4. Blade loket: **pilih wahana + saldo gate**; **struk menyebut gate**.
 *  5. Tenant isolation + permission fail-closed.
 */
class GateRevenueReportTest extends TestCase
{
    use RefreshDatabase;

    private const GATE_REVENUE = '/api/reports/card/gate-revenue-report';

    /** ⭐ Rentang laporan — default ReportContext = HARI INI, tapi transaksi
     *  fixture dibuat beberapa hari lalu ⇒ range harus eksplisit. */
    private function range(): string
    {
        return '?from='.now()->subDays(10)->format('Y-m-d').'&to='.now()->addDay()->format('Y-m-d');
    }

    private Merchant $merchant;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(ReferenceDataSeeder::class);

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
    }

    private function terminal(string $code = 'pos-tkl-f7-1'): Terminal
    {
        $type = TerminalType::where('code', '2')->firstOrFail();

        $terminal = Terminal::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_code' => $code],
            [
                'terminal_type_id' => $type->id,
                'name'             => 'Terminal Fase 7',
                'bank_code'        => 'BCA',
                'bank_mid'         => 'taman-kyai-langgeng',
                'bank_tid'         => $code,
                'online'           => false,
                'active'           => true,
            ]
        );

        // ⭐⭐⭐ 30 Des 2026 — device WAJIB terdaftar di terminal yang ia pakai.
        //
        // Kenapa test ini perlu kredensial: sejak terminal wajib berasal dari
        // kredensial device (lihat `DeviceTerminalBindingTest`), device yang
        // memakai token kredensial terminal **A** TIDAK BOLEH mengklaim
        // terminal **B** — itu persis celah lintas-terminal yang ditutup.
        //
        // Realitas lapangan: satu perangkat gate bisa terdaftar ke beberapa
        // terminal (contoh produksi: Gate P18Q ⇒ `GATE-01` id 18 + `GTE-03`
        // id 21, SN sama) — dan `last_seen_at` membuktikan perangkat itu
        // mengautentikasi sebagai kredensial terminal yang diklaimnya.
        $sn = DB::table('device_credentials')
            ->where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')
            ->value('sn');

        DB::table('device_credentials')->updateOrInsert(
            ['merchant_id' => $this->merchant->id, 'terminal_code' => $code],
            [
                'terminal_id'      => $terminal->id,
                'token_hash'       => Hash::make((string) env('SEED_DEVICE_TOKEN')),
                'debug_token_hash' => Hash::make((string) env('SEED_DEVICE_TOKEN')),
                'debug_token'      => null,
                'sn'               => $sn,
                'imei'             => '000000000000000',
                'enable_mdd_card'  => true,
                'created_at'       => now(),
                'updated_at'       => now(),
            ]
        );

        return $terminal;
    }

    /** Wahana + sektor + harga default + mapping terminal. */
    private function wahana(string $code, int $kodeGate, int $harga, Terminal $terminal): ProductSector
    {
        $product = Product::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'code' => $code],
            [
                'name'         => 'Wahana '.$code,
                'product_type' => 'wahana',
                'price'        => $harga,
                'active'       => true,
            ]
        );

        $sector = ProductSector::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'product_id' => $product->id, 'kode_gate' => $kodeGate],
            ['quota_number' => 100, 'sector_name' => 'Sektor '.$kodeGate, 'active' => true]
        );

        ProductPrice::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'product_id' => $product->id, 'price_type' => 'default'],
            ['price' => $harga, 'effective_from' => now()->subDay(), 'effective_to' => null]
        );

        GateSector::updateOrCreate(
            [
                'merchant_id'       => $this->merchant->id,
                'terminal_id'       => (int) $terminal->id,
                'product_sector_id' => (int) $sector->id,
            ],
            ['quota_number' => 100]
        );

        return $sector;
    }

    /** Kartu + bucket + transaksi per gate. */
    private function cardWithBuckets(string $uid, array $buckets): Card
    {
        $card = Card::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'card_uid' => $uid],
            [
                'card_number'    => $uid,
                'balance_cached' => 0,
                'status'         => 'active',
                'is_block'       => false,
                'registered_at'  => now()->subDays(10),
            ]
        );

        foreach ($buckets as $kodeGate => $balance) {
            CardGateBalance::updateOrCreate(
                ['card_id' => $card->id, 'kode_gate' => (int) $kodeGate],
                [
                    'merchant_id'  => (int) $this->merchant->id,
                    'prev_balance' => (int) $balance,
                    'last_balance' => (int) $balance,
                    'diff'         => 0,
                    'updated_at'   => now(),
                ]
            );

            CardTransaction::create([
                'merchant_id'      => (int) $this->merchant->id,
                'card_id'          => (int) $card->id,
                'transaction_type' => 'topup',
                'kode_gate'        => (int) $kodeGate,
                'amount'           => (int) $balance,
                'prev_balance'     => 0,
                'last_balance'     => (int) $balance,
                'diff'             => (int) $balance,
                'reff_no'          => 'F7-'.$uid.'-'.$kodeGate,
                'created_at'       => now()->subDays(3),
            ]);
        }

        $total = array_sum($buckets);
        $card->forceFill(['balance_cached' => $total])->save();

        DB::table('card_balances')->updateOrInsert(
            ['card_id' => $card->id],
            ['prev_balance' => $total, 'last_balance' => $total, 'diff' => 0, 'updated_at' => now()]
        );

        return $card->fresh();
    }

    // ═══════════════════════════════════════════════════════════════════
    // 1. ⭐ STOP — report cocok dengan penjumlahan bucket
    // ═══════════════════════════════════════════════════════════════════

    public function test_laporan_pendapatan_per_wahana_cocok_dengan_penjumlahan_bucket(): void
    {
        $terminal = $this->terminal();
        $this->wahana('WHA-F7-A', 31, 50000, $terminal);
        $this->wahana('WHA-F7-B', 32, 75000, $terminal);

        $this->cardWithBuckets('F7-UID-1', [31 => 120000, 32 => 90000]);

        $response = $this->actingAs($this->admin())->getJson(self::GATE_REVENUE.$this->range());

        $response->assertStatus(200);

        $rows = collect($response->json('data'))->keyBy('kode_gate');

        $this->assertTrue($rows->has(31), 'Baris kode_gate 31 tidak ada.');
        $this->assertTrue($rows->has(32), 'Baris kode_gate 32 tidak ada.');

        // ⭐ PENJUMLAHAN BUCKET = angka laporan.
        $bucketSum = (int) CardGateBalance::where('kode_gate', 31)->sum('last_balance');
        $this->assertSame($bucketSum, (int) $rows[31]['topup_total']);
        $this->assertSame($bucketSum, (int) $rows[31]['balance_total']);

        $bucketSum32 = (int) CardGateBalance::where('kode_gate', 32)->sum('last_balance');
        $this->assertSame($bucketSum32, (int) $rows[32]['topup_total']);
        $this->assertSame($bucketSum32, (int) $rows[32]['balance_total']);
    }

    public function test_laporan_menyebut_nama_wahana_dan_kode_gate(): void
    {
        $terminal = $this->terminal();
        $this->wahana('WHA-F7-C', 33, 50000, $terminal);

        $this->cardWithBuckets('F7-UID-2', [33 => 75000]);

        $response = $this->actingAs($this->admin())->getJson(self::GATE_REVENUE.$this->range());
        $response->assertStatus(200);

        $row = collect($response->json('data'))->firstWhere('kode_gate', 33);

        $this->assertNotNull($row);
        $this->assertSame('Wahana WHA-F7-C', (string) $row['product_name']);
        $this->assertSame('WHA-F7-C', (string) $row['product_code']);
    }

    public function test_pendapatan_per_wahana_menjumlah_penjualan_dan_terpakai(): void
    {
        $terminal = $this->terminal();
        $this->wahana('WHA-F7-D', 34, 50000, $terminal);

        $card = $this->cardWithBuckets('F7-UID-3', [34 => 150000]);

        // Transaksi deduct (terpakai) di gate yang sama.
        CardTransaction::create([
            'merchant_id'      => (int) $this->merchant->id,
            'card_id'          => (int) $card->id,
            'transaction_type' => 'deduct',
            'kode_gate'        => 34,
            'amount'           => 50000,
            'prev_balance'     => 150000,
            'last_balance'     => 100000,
            'diff'             => -50000,
            'reff_no'          => 'F7-UID-3-deduct',
            'created_at'       => now()->subDays(2),
        ]);

        $response = $this->actingAs($this->admin())->getJson(self::GATE_REVENUE.$this->range());
        $response->assertStatus(200);

        $row = collect($response->json('data'))->firstWhere('kode_gate', 34);

        $this->assertNotNull($row);
        // ⭐ "Pendapatan per wahana" = penjualan + terpakai.
        $this->assertSame(150000, (int) $row['topup_total']);
        $this->assertSame(50000, (int) $row['deduct_total']);
        $this->assertSame(200000, (int) $row['revenue_total']);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 2. Auth & permission
    // ═══════════════════════════════════════════════════════════════════

    public function test_laporan_per_wahana_membutuh_login(): void
    {
        $this->getJson(self::GATE_REVENUE)->assertStatus(401);
    }

    public function test_laporan_per_wahana_menolak_tanpa_permission(): void
    {
        $role = \App\Models\Role::create([
            'merchant_id'   => (int) $this->merchant->id,
            'code'          => 'TanpaReportF7',
            'name'          => 'Tanpa Report',
            'landing_route' => '/dashboard',
            'is_system'     => false,
        ]);

        $user = \App\Models\User::updateOrCreate(
            ['merchant_id' => (int) $this->merchant->id, 'username' => 'tanpa-report-f7'],
            [
                'full_name'     => 'Tanpa Report',
                'user_type'     => 'pos_user',
                'role_id'       => (int) $role->id,
                'role_name'     => $role->code,
                'is_active'     => true,
                'password_hash' => \Illuminate\Support\Facades\Hash::make('rahasia123'),
            ]
        );

        $this->actingAs($user->fresh())->getJson(self::GATE_REVENUE)->assertStatus(403);
    }

    public function test_laporan_per_wahana_tidak_bocor_tenant_lain(): void
    {
        $other = Merchant::create(['code' => 'tenant-f7', 'name' => 'Tenant F7', 'active' => true]);

        $foreign = Card::updateOrCreate(
            ['merchant_id' => $other->id, 'card_uid' => 'F7-FOREIGN'],
            [
                'card_number'    => 'F7-FOREIGN',
                'balance_cached' => 999999,
                'status'         => 'active',
                'is_block'       => false,
                'registered_at'  => now(),
            ]
        );

        CardGateBalance::updateOrCreate(
            ['card_id' => $foreign->id, 'kode_gate' => 99],
            [
                'merchant_id'  => (int) $other->id,
                'prev_balance' => 999999,
                'last_balance' => 999999,
                'diff'         => 0,
                'updated_at'   => now(),
            ]
        );

        // ⭐ SuperAdmin melihat semua tenant ⇒ scoping diuji dengan user
        //   yang ter-scope ke 1 tenant (bukan admin).
        $user = $this->scopedUser();

        $response = $this->actingAs($user)->getJson(self::GATE_REVENUE.$this->range());
        $response->assertStatus(200);

        $this->assertSame(
            'single',
            (string) $response->json('meta.merchant_scope')
        );

        $this->assertSame(
            0,
            collect($response->json('data'))->filter(fn ($r) => (int) $r['kode_gate'] === 99)->count()
        );
    }

    // ═══════════════════════════════════════════════════════════════════
    // 3. ⭐ Gate sync → fee per kode_gate (bukan products->first())
    // ═══════════════════════════════════════════════════════════════════

    public function test_gate_sync_mengirim_fee_per_kode_gate(): void
    {
        $terminal = $this->terminal('pos-tkl-f7-sync');
        $this->wahana('WHA-F7-S1', 41, 50000, $terminal);
        $this->wahana('WHA-F7-S2', 42, 75000, $terminal);

        $response = $this->devicePost('/dolan/v1/gate/sync', ['terminal' => $terminal->terminal_code]);
        $response->assertStatus(200);

        $body = $response->json('data');

        // ⭐ Fee per gate — BUKAN satu harga dari produk pertama.
        $this->assertIsArray($body['gate_fees'] ?? null);
        $this->assertCount(2, $body['gate_fees']);

        $byGate = collect($body['gate_fees'])->keyBy('kode_gate');

        $this->assertSame(50000, (int) $byGate[41]['price']);
        $this->assertSame(75000, (int) $byGate[42]['price']);
        $this->assertSame('WHA-F7-S1', (string) $byGate[41]['product_code']);
        $this->assertSame('WHA-F7-S2', (string) $byGate[42]['product_code']);
    }

    public function test_gate_sync_fee_default_adalah_harga_gate_terpilih(): void
    {
        $terminal = $this->terminal('pos-tkl-f7-sync2');
        $this->wahana('WHA-F7-S3', 43, 25000, $terminal);

        $response = $this->devicePost('/dolan/v1/gate/sync', ['terminal' => $terminal->terminal_code]);
        $response->assertStatus(200);

        $body = $response->json('data');

        // ⭐ `product_price` tetap ada (field lama device) = harga gate.
        $this->assertSame(25000, (int) $body['product_price']);
    }

    public function test_gate_sync_mengirim_kode_gate_terminal_yang_unik(): void
    {
        $terminal = $this->terminal('pos-tkl-f7-sync3');
        $this->wahana('WHA-F7-S4', 44, 50000, $terminal);

        $response = $this->devicePost('/dolan/v1/gate/sync', ['terminal' => $terminal->terminal_code]);
        $response->assertStatus(200);

        // ⭐ Gate milik terminal = 1 ⇒ device tahu bucket mana yang dipotong.
        $this->assertSame(44, (int) $response->json('data.kode_gate'));
    }

    public function test_gate_sync_kode_gate_nol_bila_terminal_ambigu(): void
    {
        $terminal = $this->terminal('pos-tkl-f7-ambigu');

        // ⭐ 2 wahana beda kode_gate ⇒ ambigu ⇒ device TIDAK boleh menebak.
        $this->wahana('WHA-F7-S5', 45, 50000, $terminal);
        $this->wahana('WHA-F7-S6', 46, 75000, $terminal);

        $response = $this->devicePost('/dolan/v1/gate/sync', ['terminal' => $terminal->terminal_code]);
        $response->assertStatus(200);

        $this->assertSame(0, (int) $response->json('data.kode_gate'));

        // ⭐ Tapi fee per gate tetap dikirim lengkap.
        $this->assertCount(2, $response->json('data.gate_fees'));
    }

    // ═══════════════════════════════════════════════════════════════════
    // 4. Blade loket — pilih wahana + saldo gate + struk sebut gate
    // ═══════════════════════════════════════════════════════════════════

    public function test_loket_menampilkan_saldo_per_gate(): void
    {
        $terminal = $this->terminal();
        $this->wahana('WHA-F7-L1', 51, 50000, $terminal);

        $this->cardWithBuckets('F7-UID-4', [51 => 80000]);

        $response = $this->actingAs($this->admin())->getJson('/api/web/loket/card/list');
        $response->assertStatus(200);

        $row = collect($response->json('data.cards'))->firstWhere('card_uid', 'F7-UID-4');

        $this->assertNotNull($row, 'Kartu F7-UID-4 tidak ada di daftar loket.');

        // ⭐ Saldo per gate ikut dikembalikan.
        $gates = collect($row['gate_balances'] ?? []);
        $this->assertSame(80000, (int) $gates->firstWhere('kode_gate', 51)['balance']);
    }

    public function test_struk_loket_menyebut_nama_wahana_dan_gate(): void
    {
        $terminal = $this->terminal();
        $this->wahana('WHA-F7-R1', 61, 50000, $terminal);

        $response = $this->actingAs($this->admin())->get('/loket/kartu/topup');
        $response->assertStatus(200);

        // ⭐ Struk menyebut wahana + gate (bukan cuma "Saldo akhir").
        $response->assertSee('Wahana', false);
        $response->assertSee('kode_gate', false);
        $response->assertSee('gate', false);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Helper
    // ═══════════════════════════════════════════════════════════════════

    private function admin(): \App\Models\User
    {
        return \App\Models\User::where('username', 'admin')->firstOrFail();
    }

    /**
     * User ter-scope ke 1 tenant + punya permission `report.card`.
     */
    private function scopedUser(): \App\Models\User
    {
        $role = \App\Models\Role::where('code', 'Outlet')->firstOrFail();

        $user = \App\Models\User::where('username', 'admin')->firstOrFail();
        $user->forceFill(['role_id' => $role->id, 'role_name' => 'Outlet'])->save();

        return $user->fresh();
    }

    /** Device gate endpoint — middleware `device.auth` (bukan session). */
    private function devicePost(string $path, array $payload = [])
    {
        return $this->postJson($path, array_merge([
            'debug_token' => env('SEED_DEVICE_TOKEN'),
        ], $payload));
    }
}
