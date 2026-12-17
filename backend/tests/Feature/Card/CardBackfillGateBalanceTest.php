<?php

namespace Tests\Feature\Card;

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
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ FASE 6 — Backfill saldo lama ke bucket per-`kode_gate`.
 *
 * Plan: `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md` Fase 6.
 *
 * Yang harus dibuktikan:
 *  1. ⭐ **STOP condition** — backup terverifikasi ada & tidak kosong SEBELUM
 *     mutasi; **selisih rupiah = 0** (agregat lama == jumlah bucket baru).
 *  2. ⭐ **D5** — atribusi otomatis via `terminal_id` → `gate_sectors` →
 *     `product_sectors.kode_gate`.
 *  3. ⭐ Sisa yang tak bisa diatribusi → **bucket 0** ("belum dialokasikan")
 *     + **daftar alokasi manual** — BUKAN ditebak.
 *  4. `card_transactions.kode_gate` ditulis untuk transaksi lama.
 *  5. `card_gate_balances` dibangun dari `diff` tiap transaksi (running sum).
 *  6. Agregat (`card_balances` + `cards.balance_cached`) di-backfill dari bucket.
 *  7. Command **idempoten** — jalan kedua tidak mengubah apa pun.
 */
class CardBackfillGateBalanceTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
    }

    private function terminal(string $code = 'pos-tkl-bf-1'): Terminal
    {
        $type = TerminalType::where('code', '2')->firstOrFail();

        return Terminal::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_code' => $code],
            [
                'terminal_type_id' => $type->id,
                'name'             => 'Terminal Backfill',
                'bank_code'        => 'BCA',
                'bank_mid'         => 'taman-kyai-langgeng',
                'bank_tid'         => $code,
                'online'           => false,
                'active'           => true,
            ]
        );
    }

    private function sector(int $kodeGate, string $productCode = 'WHA-BF'): ProductSector
    {
        $product = Product::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'code' => $productCode],
            [
                'name'         => 'Wahana '.$productCode,
                'product_type' => 'wahana',
                'price'        => 50000,
                'active'       => true,
            ]
        );

        $sector = ProductSector::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'product_id' => $product->id, 'kode_gate' => $kodeGate],
            ['quota_number' => 100, 'sector_name' => 'Sektor '.$kodeGate, 'active' => true]
        );

        ProductPrice::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'product_id' => $product->id, 'price_type' => 'default'],
            ['price' => 50000, 'effective_from' => now()->subDay(), 'effective_to' => null]
        );

        return $sector;
    }

    /** Kartu + transaksi legacy (kode_gate NULL, prev/last global). */
    private function cardWithLegacyTopups(string $uid, array $amounts, ?Terminal $terminal): Card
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

        $running = 0;
        foreach ($amounts as $i => $amount) {
            $prev = $running;
            $running += $amount;

            CardTransaction::create([
                'merchant_id'      => $this->merchant->id,
                'card_id'          => $card->id,
                'terminal_id'      => $terminal?->id,
                'transaction_type' => 'topup',
                'kode_gate'        => null,
                'amount'           => $amount,
                'prev_balance'     => $prev,
                'last_balance'     => $running,
                'diff'             => $amount,
                'reff_no'          => 'BF-'.$uid.'-'.$i,
                'created_at'       => now()->subDays(10 - $i),
            ]);
        }

        $card->forceFill(['balance_cached' => $running])->save();

        \DB::table('card_balances')->updateOrInsert(
            ['card_id' => $card->id],
            ['prev_balance' => $running - end($amounts), 'last_balance' => $running, 'diff' => end($amounts), 'updated_at' => now()]
        );

        return $card->fresh();
    }

    private function mapTerminalToSector(Terminal $terminal, ProductSector $sector): void
    {
        GateSector::updateOrCreate(
            [
                'merchant_id'       => $this->merchant->id,
                'terminal_id'       => (int) $terminal->id,
                'product_sector_id' => (int) $sector->id,
            ],
            ['quota_number' => 100]
        );
    }

    /**
     * Backup SQL dummy yang SUDAH diverifikasi (ada & tidak kosong).
     *
     * ⭐ Command WAJIB menerima `--backup` valid sebelum mutate (Hard Rule 12).
     */
    private function validBackup(): string
    {
        $path = tempnam(sys_get_temp_dir(), 'bf-backup-');
        file_put_contents($path, "-- backup dump\nCREATE TABLE cards (id bigint);\n");

        return $path;
    }

    // ═══════════════════════════════════════════════════════════════════
    // 1. ⭐ D5 — atribusi via terminal → gate_sectors → kode_gate
    // ═══════════════════════════════════════════════════════════════════

    public function test_backfill_mengatribusi_transaksi_lama_ke_kode_gate_yang_benar(): void
    {
        $terminal = $this->terminal();
        $sector = $this->sector(77);
        $this->mapTerminalToSector($terminal, $sector);

        $card = $this->cardWithLegacyTopups('BF-UID-1', [25000, 50000], $terminal);

        $this->artisan('card:backfill-gate-balances --backup='.$this->validBackup())->assertExitCode(0);

        // ⭐ `card_transactions.kode_gate` terisi.
        $this->assertSame(
            [77, 77],
            CardTransaction::where('card_id', $card->id)->orderBy('id')->pluck('kode_gate')->map('intval')->all()
        );

        // ⭐ Bucket (card, 77) terbentuk dengan running sum `diff` transaksi.
        //   `last_balance` = saldo bucket = 25000 + 50000 = 75000.
        //   `diff` = last - prev (sama semantik ledger: delta bucket terakhir).
        $bucket = CardGateBalance::where('card_id', $card->id)->where('kode_gate', 77)->firstOrFail();
        $this->assertSame(75000, (int) $bucket->last_balance);
        $this->assertSame(50000, (int) $bucket->diff);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 2. ⭐ STOP condition — selisih rupiah = 0
    // ═══════════════════════════════════════════════════════════════════

    public function test_selisih_rupiah_setelah_backfill_nol(): void
    {
        $terminal = $this->terminal();
        $sector = $this->sector(78);
        $this->mapTerminalToSector($terminal, $sector);

        $card = $this->cardWithLegacyTopups('BF-UID-2', [25000, 50000], $terminal);

        $aggregateBefore = (int) $card->balance_cached;
        $this->assertSame(75000, $aggregateBefore);

        $this->artisan('card:backfill-gate-balances --backup='.$this->validBackup())->assertExitCode(0);

        // ⭐ Jumlah bucket == agregat lama (TIDAK ada uang hilang/dobel).
        $bucketSum = (int) CardGateBalance::where('card_id', $card->id)->sum('last_balance');
        $this->assertSame($aggregateBefore, $bucketSum);
        $this->assertSame(0, $bucketSum - $aggregateBefore);

        // ⭐ Agregat display di-backfill dari bucket.
        $this->assertSame(
            $bucketSum,
            (int) $card->fresh()->balance_cached
        );
        $this->assertSame(
            $bucketSum,
            (int) \DB::table('card_balances')->where('card_id', $card->id)->value('last_balance')
        );
    }

    // ═══════════════════════════════════════════════════════════════════
    // 3. Sisa tak bisa diatribusi → bucket 0 + daftar alokasi manual
    // ═══════════════════════════════════════════════════════════════════

    public function test_transaksi_tanpa_mapping_terminal_masuk_bucket_nol(): void
    {
        // ⭐ Terminal TIDAK dipetakan ke sektor ⇒ tak bisa diatribusi.
        $terminal = $this->terminal('pos-tkl-unmapped');
        $card = $this->cardWithLegacyTopups('BF-UID-3', [40000], $terminal);

        $this->artisan('card:backfill-gate-balances --backup='.$this->validBackup())->assertExitCode(0);

        $bucket = CardGateBalance::where('card_id', $card->id)
            ->where('kode_gate', CardGateBalance::UNALLOCATED_GATE)
            ->firstOrFail();

        $this->assertSame(40000, (int) $bucket->last_balance);

        // ☐ Bucket 0 = "belum dialokasikan" ⇒ tak boleh dipakai deduct.
        $this->assertSame(0, CardGateBalance::UNALLOCATED_GATE);

        // ⭐ Transaksi tetap tercatat `kode_gate` = 0 (bukan NULL, bukan tebakan).
        $this->assertSame(
            0,
            (int) CardTransaction::where('card_id', $card->id)->value('kode_gate')
        );

        // ⭐ Selisih tetap 0.
        $this->assertSame(40000, (int) $card->fresh()->balance_cached);
    }

    public function test_backfill_melaporkan_daftar_alokasi_manual(): void
    {
        $terminal = $this->terminal('pos-tkl-manual');
        $card = $this->cardWithLegacyTopups('BF-UID-4', [40000], $terminal);

        $this->artisan('card:backfill-gate-balances --backup='.$this->validBackup())
            ->expectsOutputToContain('BF-UID-4')
            ->assertExitCode(0);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 4. Idempoten — jalan kedua tidak mengubah apa pun
    // ═══════════════════════════════════════════════════════════════════

    public function test_backfill_idempoten(): void
    {
        $terminal = $this->terminal();
        $sector = $this->sector(79);
        $this->mapTerminalToSector($terminal, $sector);

        $card = $this->cardWithLegacyTopups('BF-UID-5', [25000, 50000], $terminal);

        $this->artisan('card:backfill-gate-balances --backup='.$this->validBackup())->assertExitCode(0);

        $before = [
            'buckets'   => CardGateBalance::where('card_id', $card->id)->orderBy('kode_gate')
                ->get(['kode_gate', 'prev_balance', 'last_balance', 'diff'])->toArray(),
            'trx'       => CardTransaction::where('card_id', $card->id)->orderBy('id')
                ->get(['id', 'kode_gate', 'prev_balance', 'last_balance', 'diff'])->toArray(),
            'aggregate' => (int) $card->fresh()->balance_cached,
        ];

        $this->artisan('card:backfill-gate-balances --backup='.$this->validBackup())->assertExitCode(0);

        $after = [
            'buckets'   => CardGateBalance::where('card_id', $card->id)->orderBy('kode_gate')
                ->get(['kode_gate', 'prev_balance', 'last_balance', 'diff'])->toArray(),
            'trx'       => CardTransaction::where('card_id', $card->id)->orderBy('id')
                ->get(['id', 'kode_gate', 'prev_balance', 'last_balance', 'diff'])->toArray(),
            'aggregate' => (int) $card->fresh()->balance_cached,
        ];

        $this->assertSame($before, $after);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 5. Backup wajib ada & tidak kosong (Hard Rule 12)
    // ═══════════════════════════════════════════════════════════════════

    public function test_backfill_menolak_tanpa_verifikasi_backup(): void
    {
        $terminal = $this->terminal();
        $sector = $this->sector(80);
        $this->mapTerminalToSector($terminal, $sector);

        $card = $this->cardWithLegacyTopups('BF-UID-6', [25000], $terminal);

        // ⭐ Tanpa backup ⇒ command HARUS berhenti, TIDAK mutate.
        $this->artisan('card:backfill-gate-balances --backup=/tmp/tidak-ada-backup.sql')
            ->assertExitCode(1);

        $this->assertSame(0, CardGateBalance::where('card_id', $card->id)->count());
        $this->assertNull(
            CardTransaction::where('card_id', $card->id)->value('kode_gate')
        );
    }

    public function test_backfill_menolak_backup_kosong(): void
    {
        $empty = tempnam(sys_get_temp_dir(), 'bf-empty-');
        file_put_contents($empty, '');

        $terminal = $this->terminal();
        $sector = $this->sector(81);
        $this->mapTerminalToSector($terminal, $sector);

        $card = $this->cardWithLegacyTopups('BF-UID-7', [25000], $terminal);

        $this->artisan('card:backfill-gate-balances --backup='.$empty)
            ->assertExitCode(1);

        $this->assertSame(0, CardGateBalance::where('card_id', $card->id)->count());
    }

    public function test_backfill_menerima_backup_valid(): void
    {
        $backup = tempnam(sys_get_temp_dir(), 'bf-ok-');
        file_put_contents($backup, "-- dump\nCREATE TABLE cards (...);\n");

        $terminal = $this->terminal();
        $sector = $this->sector(82);
        $this->mapTerminalToSector($terminal, $sector);

        $card = $this->cardWithLegacyTopups('BF-UID-8', [25000], $terminal);

        $this->artisan('card:backfill-gate-balances --backup='.$backup)
            ->assertExitCode(0);

        $this->assertSame(1, CardGateBalance::where('card_id', $card->id)->count());
    }

    // ═══════════════════════════════════════════════════════════════════
    // 6. Kartu dengan 2 wahana → 2 bucket terpisah, total tetap sama
    // ═══════════════════════════════════════════════════════════════════

    public function test_kartu_dengan_dua_wahana_menghasilkan_dua_bucket(): void
    {
        $terminalA = $this->terminal('pos-tkl-a');
        $terminalB = $this->terminal('pos-tkl-b');

        $sectorA = $this->sector(91, 'WHA-BF-A');
        $sectorB = $this->sector(92, 'WHA-BF-B');

        $this->mapTerminalToSector($terminalA, $sectorA);
        $this->mapTerminalToSector($terminalB, $sectorB);

        $card = $this->cardWithLegacyTopups('BF-UID-9', [25000], $terminalA);
        $this->cardWithLegacyTopups('BF-UID-9B', [50000], $terminalB);

        // Transaksi kedua untuk kartu yang sama, lewat terminal B.
        $running = 25000;
        CardTransaction::create([
            'merchant_id'      => $this->merchant->id,
            'card_id'          => $card->id,
            'terminal_id'      => $terminalB->id,
            'transaction_type' => 'topup',
            'kode_gate'        => null,
            'amount'           => 50000,
            'prev_balance'     => $running,
            'last_balance'     => $running + 50000,
            'diff'             => 50000,
            'reff_no'          => 'BF-UID-9-1',
            'created_at'       => now()->subDays(2),
        ]);

        $card->forceFill(['balance_cached' => 75000])->save();

        $this->artisan('card:backfill-gate-balances --backup='.$this->validBackup())->assertExitCode(0);

        // ⭐ Dua bucket terpisah (D1 — 1 wahana = 1 bucket).
        $this->assertSame(25000, CardGateBalance::balanceOf((int) $card->id, 91));
        $this->assertSame(50000, CardGateBalance::balanceOf((int) $card->id, 92));

        // ⭐ Total tetap 75000 (tidak ada uang hilang).
        $this->assertSame(75000, (int) $card->fresh()->balance_cached);
    }
}
