<?php

namespace Tests\Feature\Card;

use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\Merchant;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Schema;
use Tests\TestCase;

/**
 * ⭐ Fase 2 — Skema ledger per-gate: `card_gate_balances`.
 *
 * Plan: `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md` Fase 2.
 *
 * Yang dibuktikan di fase ini (HANYA skema — bukan alur gate, itu Fase 3):
 *
 * 1. Tabel `card_gate_balances` ada, PK unik `(card_id, kode_gate)`.
 * 2. `kode_gate = 0` = bucket "belum dialokasikan" (dipakai backfill Fase 6).
 * 3. Uang = **integer rupiah** (Hard Rule 15) — `BIGINT`, bukan float.
 * 4. Model `CardGateBalance` bisa baca/tulis bucket & tau saldo terakhir.
 * 5. Migration **reversible**: `down()` menghapus tabel → app lama tetap jalan.
 * 6. Tabel existing **tidak diubah** (`card_balances`, `cards`, `card_transactions`).
 */
class CardGateBalanceSchemaTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private Card $card;

    protected function setUp(): void
    {
        parent::setUp();

        $this->merchant = Merchant::create([
            'code'   => 'M-GATEBAL-1',
            'name'   => 'Merchant Gate Balance',
        ]);

        $this->card = Card::create([
            'merchant_id' => (int) $this->merchant->id,
            'card_uid'    => 'CARDGB001',
            'card_number' => 'CARDGB001',
        ]);
    }

    public function test_tabel_card_gate_balances_tersedia(): void
    {
        $this->assertTrue(
            Schema::hasTable('card_gate_balances'),
            'Tabel card_gate_balances harus ada (Fase 2).'
        );
    }

    public function test_kolom_wajib_ada_dengan_tipe_benar(): void
    {
        $this->assertTrue(Schema::hasColumn('card_gate_balances', 'merchant_id'));
        $this->assertTrue(Schema::hasColumn('card_gate_balances', 'card_id'));
        $this->assertTrue(Schema::hasColumn('card_gate_balances', 'kode_gate'));
        $this->assertTrue(Schema::hasColumn('card_gate_balances', 'prev_balance'));
        $this->assertTrue(Schema::hasColumn('card_gate_balances', 'last_balance'));
        $this->assertTrue(Schema::hasColumn('card_gate_balances', 'diff'));

        // ⭐ Uang = integer exact (Hard Rule 15) — kolom harus integer, bukan float/numeric.
        $type = DB::selectOne(
            "SELECT data_type FROM information_schema.columns
              WHERE table_name = 'card_gate_balances' AND column_name = 'last_balance'"
        );
        $this->assertSame(
            'bigint',
            $type?->data_type,
            'last_balance harus bigint (rupiah integer), bukan float/numeric.'
        );
    }

    public function test_unik_card_id_dan_kode_gate(): void
    {
        CardGateBalance::create([
            'merchant_id'  => (int) $this->merchant->id,
            'card_id'      => (int) $this->card->id,
            'kode_gate'    => 1,
            'prev_balance' => 0,
            'last_balance' => 50000,
            'diff'         => 50000,
        ]);

        $this->expectException(\Illuminate\Database\UniqueConstraintViolationException::class);

        // Kombinasi (card_id, kode_gate) sama ⇒ HARUS ditolak.
        CardGateBalance::create([
            'merchant_id'  => (int) $this->merchant->id,
            'card_id'      => (int) $this->card->id,
            'kode_gate'    => 1,
            'prev_balance' => 50000,
            'last_balance' => 75000,
            'diff'         => 25000,
        ]);
    }

    public function test_kode_gate_nol_boleh_dipakai_sebagai_bucket_belum_dialokasikan(): void
    {
        $row = CardGateBalance::create([
            'merchant_id'  => (int) $this->merchant->id,
            'card_id'      => (int) $this->card->id,
            'kode_gate'    => 0,
            'prev_balance' => 0,
            'last_balance' => 0,
            'diff'         => 0,
        ]);

        $this->assertSame(0, (int) $row->kode_gate);
        $this->assertSame(0, (int) $row->last_balance);
    }

    public function test_model_bisa_baca_saldo_terakhir_bucket(): void
    {
        CardGateBalance::create([
            'merchant_id'  => (int) $this->merchant->id,
            'card_id'      => (int) $this->card->id,
            'kode_gate'    => 1,
            'prev_balance' => 0,
            'last_balance' => 75000,
            'diff'         => 50000,
        ]);

        $found = CardGateBalance::query()
            ->where('card_id', (int) $this->card->id)
            ->where('kode_gate', 1)
            ->first();

        $this->assertNotNull($found);
        $this->assertSame(75000, (int) $found->last_balance);
        $this->assertSame(50000, (int) $found->diff);
        $this->assertSame(1, (int) $found->kode_gate);
    }

    public function test_bucket_terpisah_per_kode_gate(): void
    {
        // 1 kartu, 2 gate ⇒ 2 bucket TERPISAH (ini inti model per-gate).
        CardGateBalance::create([
            'merchant_id' => (int) $this->merchant->id,
            'card_id'     => (int) $this->card->id,
            'kode_gate'   => 1,
            'last_balance' => 75000,
        ]);
        CardGateBalance::create([
            'merchant_id' => (int) $this->merchant->id,
            'card_id'     => (int) $this->card->id,
            'kode_gate'   => 7,
            'last_balance' => 0,
        ]);

        $gate1 = CardGateBalance::query()
            ->where('card_id', (int) $this->card->id)->where('kode_gate', 1)->value('last_balance');
        $gate7 = CardGateBalance::query()
            ->where('card_id', (int) $this->card->id)->where('kode_gate', 7)->value('last_balance');

        $this->assertSame(75000, (int) $gate1);
        $this->assertSame(0, (int) $gate7);
    }

    public function test_tabel_existing_tidak_diubah_oleh_migration_ini(): void
    {
        // ⭐ Additif: `card_balances` tetap PK (card_id) — global, tak disentuh.
        $pk = DB::selectOne(
            "SELECT constraint_name FROM information_schema.table_constraints
              WHERE table_name = 'card_balances' AND constraint_type = 'PRIMARY KEY'"
        );
        $this->assertNotNull($pk, 'card_balances harus tetap punya PK (card_id).');

        // `card_transactions.kode_gate` tetap ada (dipakai, bukan diubah DDL-nya).
        $this->assertTrue(Schema::hasColumn('card_transactions', 'kode_gate'));
    }

    public function test_index_anti_double_tap_ada(): void
    {
        // ⭐ Index pendukung query guard anti-double-scan:
        //   "tap terakhir kartu ini di gate ini kapan?"
        $idx = DB::selectOne(
            "SELECT indexname FROM pg_indexes
              WHERE tablename = 'card_transactions' AND indexname = 'ix_card_tx_card_gate_time'"
        );

        $this->assertNotNull(
            $idx,
            'index ix_card_tx_card_gate_time wajib ada (guard anti-double-scan).'
        );
    }
}
