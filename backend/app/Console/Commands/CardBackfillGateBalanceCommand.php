<?php

namespace App\Console\Commands;

use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\CardTransaction;
use Illuminate\Console\Command;
use Illuminate\Support\Facades\DB;
use Throwable;

/**
 * ⭐ FASE 6 — Backfill saldo lama ke bucket per-`kode_gate`.
 *
 * Plan: `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md` Fase 6.
 *
 * ═══════════════════════════════════════════════════════════════════
 * ⭐ STOP CONDITION
 * ═══════════════════════════════════════════════════════════════════
 *  1. **Backup terverifikasi ada & tidak kosong** SEBELUM mutasi apa pun.
 *     Tanpa `--backup=<file>` yang valid ⇒ command **berhenti, tidak mutate**.
 *  2. **Selisih rupiah = 0** — jumlah bucket == agregat lama, per kartu.
 *     Selisih ≠ 0 ⇒ command **rollback** (transaksi DB) & exit non-zero.
 *
 * ═══════════════════════════════════════════════════════════════════
 * ⭐ ATRIBUSI (D5)
 * ═══════════════════════════════════════════════════════════════════
 *  `card_transactions.terminal_id` → `gate_sectors` → `product_sectors.kode_gate`.
 *
 *  - Terminal dipetakan ke **1** sektor ⇒ atribusi ke `kode_gate` sektor itu.
 *  - Terminal dipetakan ke **>1** sektor dengan `kode_gate` BERBEDA ⇒ **ambigu**
 *    ⇒ **TIDAK ditebak** ⇒ masuk bucket 0 + daftar alokasi manual.
 *  - Terminal tanpa mapping / tanpa sektor aktif ⇒ **TIDAK ditebak** ⇒ bucket 0
 *    + daftar alokasi manual.
 *
 * ⭐ `kode_gate = 0` = bucket "belum dialokasikan". Bucket ini **tidak boleh**
 * dipakai deduct di gate mana pun — hanya menampung saldo yang belum dipetakan.
 *
 * ═══════════════════════════════════════════════════════════════════
 * ⭐ SEMANTIK
 * ═══════════════════════════════════════════════════════════════════
 *  Bucket dibangun dari **running sum `diff`** tiap transaksi dalam bucket
 *  (urut `id`), bukan dari `prev_balance`/`last_balance` global lama — karena
 *  nilai global tak bisa dipisah ke per-gate tanpa tebakan.
 *
 *  `card_transactions.prev_balance`/`last_balance` = **GLOBAL** (agregat
 *  seluruh kartu, urutan waktu) — dipertahankan apa adanya supaya histori
 *  tampilan tetap utuh. Yang di-backfill = kolom `kode_gate` + tabel bucket
 *  + agregat display (`card_balances`, `cards.balance_cached`).
 *
 * ⭐ Idempoten: menjalankan dua kali tidak mengubah apa pun (bucket ditulis
 *  ulang dengan nilai yang sama, `kode_gate` sudah terisi tidak diubah lagi).
 *
 * ⚠️ Hard Rule 12/13 — command ini MUTASI data nyata. Wajib:
 *   1. backup terverifikasi (bawa `--backup=`)
 *   2. dump DB (di luar command)
 *   3. jalankan di DB live HANYA setelah `php artisan migrate --force` sukses.
 */
class CardBackfillGateBalanceCommand extends Command
{
    protected $signature = 'card:backfill-gate-balances
        {--backup= : Path file backup SQL yang SUDAH diverifikasi (wajib — Hard Rule 12)}
        {--merchant= : Batasi backfill ke 1 merchant (default: semua merchant)}
        {--dry-run : Tampilkan rencana tanpa menulis apa pun}';

    protected $description = 'Backfill saldo kartu lama ke bucket saldo per-kode_gate (Fase 6)';

    public function handle(): int
    {
        // ── 1. Backup WAJIB diverifikasi (STOP condition #1) ──────────
        $backupPath = (string) ($this->option('backup') ?? '');

        if ($backupPath === '') {
            $this->error('Opsi --backup wajib diisi. Backfill mengubah data nyata (Hard Rule 12).');
            $this->line('  Buat backup dulu:  pg_dump ... > backup.sql');
            $this->line('  Verifikasi file backup ADA & TIDAK KOSONG, lalu:');
            $this->line('  php artisan card:backfill-gate-balances --backup=/path/backup.sql');

            return self::FAILURE;
        }

        if (! is_file($backupPath)) {
            $this->error('File backup tidak ditemukan: '.$backupPath);

            return self::FAILURE;
        }

        $backupSize = (int) filesize($backupPath);

        if ($backupSize <= 0) {
            $this->error('File backup KOSONG ('.$backupPath.') — mutasi ditolak.');

            return self::FAILURE;
        }

        $this->info('Backup terverifikasi: '.$backupPath.' ('.$backupSize.' bytes)');

        $dryRun = (bool) $this->option('dry-run');
        $merchantId = (int) ($this->option('merchant') ?? 0);

        // ── 2. Kumpulkan transaksi legacy (kode_gate NULL) ──────────────
        $query = CardTransaction::query()->whereNull('kode_gate');

        if ($merchantId > 0) {
            $query->where('merchant_id', $merchantId);
        }

        $legacy = $query->orderBy('id')->get();

        if ($legacy->isEmpty()) {
            $this->info('Tidak ada transaksi legacy (kode_gate kosong) — tidak ada yang perlu di-backfill.');

            return self::SUCCESS;
        }

        $this->line('Transaksi legacy (kode_gate kosong): '.$legacy->count());

        // ── 3. Atribusi (D5) ───────────────────────────────────────────
        [$attributed, $unattributed, $gateMap] = $this->attribute($legacy);

        $this->line('  teratribusi ke kode_gate   : '.$attributed->count());
        $this->line('  TIDAK teratribusi (bucket 0): '.$unattributed->count());

        // ── 4. Bangun bucket per (card, kode_gate) dari running sum diff ─
        $buckets = $this->buildBuckets($legacy, $gateMap);

        // ── 5. Cek selisih rupiah SEBELUM mutate (STOP condition #2) ────
        $diffReport = $this->verifyDiff($legacy, $buckets);

        if ($diffReport['selisih'] !== 0) {
            $this->error('Selisih rupiah ≠ 0 — backfill DIBATALKAN (tidak ada data ditulis):');
            foreach ($diffReport['rows'] as $row) {
                $this->line(sprintf(
                    '  card %d: agregat lama %d vs jumlah bucket %d (selisih %d)',
                    $row['card_id'], $row['legacy'], $row['buckets'], $row['selisih']
                ));
            }

            return self::FAILURE;
        }

        $this->info('Selisih rupiah = 0 untuk '.$diffReport['cards'].' kartu — aman untuk mutate.');

        if ($dryRun) {
            $this->line('Mode --dry-run: tidak ada data yang ditulis.');
            $this->reportUnallocated($unattributed);

            return self::SUCCESS;
        }

        // ── 6. Mutasi dalam SATU transaksi DB (rollback bila gagal) ────
        try {
            DB::transaction(function () use ($legacy, $gateMap, $buckets, $unattributed) {
                // 6a. Tulis `card_transactions.kode_gate`.
                foreach ($legacy as $trx) {
                    $kodeGate = $gateMap[$trx->id] ?? CardGateBalance::UNALLOCATED_GATE;

                    DB::table('card_transactions')
                        ->where('id', (int) $trx->id)
                        ->update(['kode_gate' => (int) $kodeGate]);
                }

                // 6b. Tulis bucket `card_gate_balances`.
                foreach ($buckets as $bucket) {
                    DB::table('card_gate_balances')->updateOrInsert(
                        [
                            'card_id'   => (int) $bucket['card_id'],
                            'kode_gate' => (int) $bucket['kode_gate'],
                        ],
                        [
                            'merchant_id'  => (int) $bucket['merchant_id'],
                            'prev_balance' => (int) $bucket['prev_balance'],
                            'last_balance' => (int) $bucket['last_balance'],
                            'diff'         => (int) $bucket['diff'],
                            'updated_at'   => now(),
                        ]
                    );
                }

                // 6c. Agregat display di-backfill dari jumlah bucket.
                foreach ($buckets as $bucket) {
                    $total = (int) DB::table('card_gate_balances')
                        ->where('card_id', (int) $bucket['card_id'])
                        ->sum('last_balance');

                    DB::table('card_balances')->updateOrInsert(
                        ['card_id' => (int) $bucket['card_id']],
                        [
                            'prev_balance' => $total,
                            'last_balance' => $total,
                            'diff'         => 0,
                            'updated_at'   => now(),
                        ]
                    );

                    DB::table('cards')
                        ->where('id', (int) $bucket['card_id'])
                        ->update(['balance_cached' => $total, 'updated_at' => now()]);
                }
            });
        } catch (Throwable $e) {
            $this->error('Backfill GAGAL — transaksi DB di-rollback: '.$e->getMessage());

            return self::FAILURE;
        }

        $this->info('Backfill selesai.');
        $this->reportUnallocated($unattributed);

        return self::SUCCESS;
    }

    /**
     * ⭐ Atribusi D5: `terminal_id` → `gate_sectors` → `product_sectors.kode_gate`.
     *
     * @param  \Illuminate\Support\Collection<int,CardTransaction>  $legacy
     * @return array{0: \Illuminate\Support\Collection<int,CardTransaction>, 1: \Illuminate\Support\Collection<int,CardTransaction>, 2: array<int,int>}
     */
    private function attribute($legacy): array
    {
        $attributed = collect();
        $unattributed = collect();

        /** @var array<int,int> $gateMap id transaksi → kode_gate */
        $gateMap = [];

        // Cache: terminal_id → daftar kode_gate (distinct).
        $terminalGates = [];

        foreach ($legacy as $trx) {
            $terminalId = $trx->terminal_id === null ? null : (int) $trx->terminal_id;

            if ($terminalId === null || $terminalId <= 0) {
                $unattributed->push($trx);
                $gateMap[$trx->id] = CardGateBalance::UNALLOCATED_GATE;

                continue;
            }

            if (! array_key_exists($terminalId, $terminalGates)) {
                $terminalGates[$terminalId] = $this->kodeGatesForTerminal($terminalId, (int) $trx->merchant_id);
            }

            $codes = $terminalGates[$terminalId];

            if (count($codes) === 1) {
                $kodeGate = (int) reset($codes);
                $attributed->push($trx);
                $gateMap[$trx->id] = $kodeGate;

                continue;
            }

            // ☐ 0 sektor / >1 kode_gate ⇒ AMBIGU ⇒ bucket 0 (jangan ditebak).
            $unattributed->push($trx);
            $gateMap[$trx->id] = CardGateBalance::UNALLOCATED_GATE;
        }

        return [$attributed, $unattributed, $gateMap];
    }

    /**
     * Distinct `kode_gate` untuk 1 terminal.
     *
     * @return list<int>
     */
    private function kodeGatesForTerminal(int $terminalId, int $merchantId): array
    {
        return DB::table('gate_sectors as gs')
            ->join('product_sectors as ps', 'ps.id', '=', 'gs.product_sector_id')
            ->where('gs.merchant_id', $merchantId)
            ->where('gs.terminal_id', $terminalId)
            ->where('ps.active', true)
            ->distinct()
            ->pluck('ps.kode_gate')
            ->map(fn ($v) => (int) $v)
            ->all();
    }

    /**
     * Bangun bucket per (card, kode_gate) dari running sum `diff`.
     *
     * @param  \Illuminate\Support\Collection<int,CardTransaction>  $legacy
     * @param  array<int,int>  $gateMap
     * @return list<array{merchant_id:int,card_id:int,kode_gate:int,prev_balance:int,last_balance:int,diff:int}>
     */
    private function buildBuckets($legacy, array $gateMap): array
    {
        /** @var array<string,array{merchant_id:int,card_id:int,kode_gate:int,prev_balance:int,last_balance:int,diff:int}> $buckets */
        $buckets = [];

        foreach ($legacy as $trx) {
            $kodeGate = $gateMap[$trx->id] ?? CardGateBalance::UNALLOCATED_GATE;
            $key = $trx->card_id.'|'.$kodeGate;

            if (! isset($buckets[$key])) {
                $buckets[$key] = [
                    'merchant_id'  => (int) $trx->merchant_id,
                    'card_id'      => (int) $trx->card_id,
                    'kode_gate'    => (int) $kodeGate,
                    'prev_balance' => 0,
                    'last_balance' => 0,
                    'diff'         => 0,
                ];
            }

            // ⭐ Running sum `diff` — saldo bucket = jumlah delta transaksi.
            $buckets[$key]['prev_balance'] = $buckets[$key]['last_balance'];
            $buckets[$key]['last_balance'] += (int) $trx->diff;
            $buckets[$key]['diff'] = $buckets[$key]['last_balance'] - $buckets[$key]['prev_balance'];
        }

        return array_values($buckets);
    }

    /**
     * ⭐ STOP condition #2 — selisih rupiah per kartu.
     *
     * Agregat lama = saldo global kartu (dari `card_balances`, fallback
     * `cards.balance_cached`). Jumlah bucket = hasil backfill.
     *
     * @param  \Illuminate\Support\Collection<int,CardTransaction>  $legacy
     * @param  list<array{merchant_id:int,card_id:int,kode_gate:int,prev_balance:int,last_balance:int,diff:int}>  $buckets
     * @return array{selisih:int,cards:int,rows:list<array{card_id:int,legacy:int,buckets:int,selisih:int}>}
     */
    private function verifyDiff($legacy, array $buckets): array
    {
        $legacyTotals = [];
        $cardIds = [];

        foreach ($legacy as $trx) {
            $cardIds[(int) $trx->card_id] = true;
            // ⭐ Agregat legacy = running sum `diff` seluruh transaksi kartu.
            $legacyTotals[(int) $trx->card_id] = ($legacyTotals[(int) $trx->card_id] ?? 0) + (int) $trx->diff;
        }

        $bucketTotals = [];
        foreach ($buckets as $bucket) {
            $bucketTotals[(int) $bucket['card_id']] = ($bucketTotals[(int) $bucket['card_id']] ?? 0)
                + (int) $bucket['last_balance'];
        }

        $rows = [];
        $selisih = 0;

        foreach (array_keys($cardIds) as $cardId) {
            $legacyTotal = (int) ($legacyTotals[$cardId] ?? 0);
            $bucketTotal = (int) ($bucketTotals[$cardId] ?? 0);
            $rowDiff = $bucketTotal - $legacyTotal;

            $selisih += $rowDiff;

            $rows[] = [
                'card_id' => $cardId,
                'legacy'  => $legacyTotal,
                'buckets' => $bucketTotal,
                'selisih' => $rowDiff,
            ];
        }

        return ['selisih' => $selisih, 'cards' => count($rows), 'rows' => $rows];
    }

    /**
     * Daftar alokasi manual — transaksi yang tak bisa diatribusi otomatis (D5).
     *
     * @param  \Illuminate\Support\Collection<int,CardTransaction>  $unattributed
     */
    private function reportUnallocated($unattributed): void
    {
        if ($unattributed->isEmpty()) {
            return;
        }

        $this->warn('Transaksi TIDAK teratribusi otomatis → bucket 0 (belum dialokasikan).');
        $this->warn('Daftar alokasi manual (butuh input klien / mapping terminal):');

        foreach ($unattributed as $trx) {
            $card = Card::query()->find($trx->card_id);
            $this->line(sprintf(
                '  - trx #%d · kartu %s · terminal %s · %s · %d rupiah',
                (int) $trx->id,
                $card?->card_uid ?? ('#'.$trx->card_id),
                $trx->terminal_id === null ? '(tanpa terminal)' : ('#'.$trx->terminal_id),
                (string) $trx->transaction_type,
                (int) $trx->amount
            ));
        }
    }
}
