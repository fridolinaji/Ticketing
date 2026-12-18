<?php

namespace App\Services\Prepaid;

use App\Exceptions\PrepaidBusinessException;
use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\CardHistory;
use App\Models\CardTransaction;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ Mutasi saldo kartu — ATOMIK.
 *
 * Semua perubahan saldo lewat transaksi DB atomik dengan lock pada sumber saldo:
 *   - kartu untuk jalur legacy yang belum membawa `kode_gate`
 *   - baris bucket `(card_id, kode_gate)` untuk mutasi per-gate
 *
 * Jalur per-gate menulis:
 *   1. `card_transactions` — histori mutasi
 *   2. `card_gate_balances` — sumber kebenaran saldo per-gate
 *   3. `card_balances` + `cards.balance_cached` — agregat display atomik
 *
 * ⭐ Uang selalu INTEGER rupiah (tanpa float). `diff` = last - prev.
 */
class CardLedger
{
    /**
     * ⭐ Turunan idempotency key per-gate.
     *
     * Semua mutasi per-gate memakai key turunan ini supaya:
     *  - key yang sama di gate BERBEDA tidak saling bertabrakan,
     *  - pemeriksaan idempotensi di service mana pun bisa memakai
     *    helper yang SAMA (bukan menyalin format string).
     *
     * @return string|null
     */
    public static function scopedIdempotencyKey(?string $idempotencyKey, int $kodeGate): ?string
    {
        if ($idempotencyKey === null) {
            return null;
        }

        return 'gate:'.$kodeGate.':'.hash('sha256', $idempotencyKey);
    }

    /**
     * @return array{prev:int,last:int,diff:int}
     */
    public function credit(
        Card $card,
        int $amount,
        string $type = 'topup',
        ?string $reffNo = null,
        ?int $terminalId = null,
        ?int $outletId = null,
        ?int $kodeGate = null,
        ?int $acak = null,
        ?string $idempotencyKey = null,
        ?string $deviceId = null,
        string $description = 'Topup balance',
    ): array {
        return $this->mutate($card, +$amount, $type, $reffNo, $terminalId, $outletId, $kodeGate, $acak, $idempotencyKey, $deviceId, $description);
    }

    /**
     * @return array{prev:int,last:int,diff:int}
     */
    public function debit(
        Card $card,
        int $amount,
        string $type = 'deduct',
        ?string $reffNo = null,
        ?int $terminalId = null,
        ?int $outletId = null,
        ?int $kodeGate = null,
        ?int $acak = null,
        ?string $idempotencyKey = null,
        ?string $deviceId = null,
        string $description = 'Deduct balance',
        ?callable $guard = null,
    ): array {
        return $this->mutate($card, -$amount, $type, $reffNo, $terminalId, $outletId, $kodeGate, $acak, $idempotencyKey, $deviceId, $description, $guard);
    }

    /**
     * @return array{prev:int,last:int,diff:int}
     */
    private function mutate(
        Card $card,
        int $delta,
        string $type,
        ?string $reffNo,
        ?int $terminalId,
        ?int $outletId,
        ?int $kodeGate,
        ?int $acak,
        ?string $idempotencyKey,
        ?string $deviceId,
        string $description,
        ?callable $guard = null,
    ): array {
        if ($kodeGate !== null) {
            return $this->mutatePerGate(
                $card,
                $delta,
                $type,
                $reffNo,
                $terminalId,
                $outletId,
                $kodeGate,
                $acak,
                $idempotencyKey,
                $deviceId,
                $description,
                $guard,
            );
        }

        if ($delta < 0) {
            $need = -$delta;
        } else {
            $need = 0;
        }

        return DB::transaction(function () use (
            $card, $delta, $type, $reffNo, $terminalId, $outletId,
            $kodeGate, $acak, $idempotencyKey, $deviceId, $description, $need
        ) {
            // ⭐ lock baris kartu -> mencegah race saat 2 kasir top-up bersamaan
            $locked = Card::query()->whereKey($card->getKey())->lockForUpdate()->first();
            if (! $locked) {
                throw PrepaidBusinessException::cardNotFound();
            }

            // Global mutation setelah bucket muncul akan memisahkan ledger lama dari agregat bucket.
            if (CardGateBalance::query()->where('card_id', (int) $locked->id)->exists()) {
                throw PrepaidBusinessException::hostValidation(
                    'kodeGate wajib diisi setelah saldo per-gate digunakan.'
                );
            }

            $prev = (int) ($locked->transactions()->orderByDesc('id')->value('last_balance')
                ?? $locked->balance_cached
                ?? 0);
            $last = $prev + $delta;

            if ($need > 0 && $last < 0) {
                throw PrepaidBusinessException::insufficientFund();
            }

            $transaction = CardTransaction::create([
                'merchant_id'     => $locked->merchant_id,
                'card_id'         => $locked->id,
                'terminal_id'     => $terminalId,
                'outlet_id'       => $outletId,
                'transaction_type'=> $type,
                'kode_gate'       => $kodeGate,
                'amount'          => abs($delta),
                'prev_balance'    => $prev,
                'last_balance'    => $last,
                'diff'            => $last - $prev,
                'reff_no'         => $reffNo,
                'acak'            => $acak,
                'idempotency_key' => $idempotencyKey,
                'device_id'       => $deviceId,
                'created_at'      => now(),
            ]);

            DB::table('card_balances')->updateOrInsert(
                ['card_id' => $locked->id],
                ['prev_balance' => $prev, 'last_balance' => $last, 'diff' => $last - $prev, 'updated_at' => now()]
            );

            $locked->forceFill(['balance_cached' => $last])->save();

            CardHistory::create([
                'merchant_id'        => $locked->merchant_id,
                'card_id'            => $locked->id,
                'card_transaction_id'=> $transaction->id,
                'trx_desc'     => $description,
                'amount'       => abs($delta),
                'prev_balance' => $prev,
                'last_balance' => $last,
                'terminal_id'  => $terminalId,
                'created_at'   => now(),
            ]);

            return ['prev' => $prev, 'last' => $last, 'diff' => $last - $prev];
        });
    }

    /**
     * Mutasi bucket saldo per `kode_gate`.
     *
     * Baris bucket dibuat secara idempoten lalu dikunci. Bucket 0 hanya
     * menampung saldo legacy yang belum dialokasikan; operasi publik wajib
     * memakai kode gate positif.
     *
     * @return array{prev:int,last:int,diff:int}
     */
    private function mutatePerGate(
        Card $card,
        int $delta,
        string $type,
        ?string $reffNo,
        ?int $terminalId,
        ?int $outletId,
        int $kodeGate,
        ?int $acak,
        ?string $idempotencyKey,
        ?string $deviceId,
        string $description,
        ?callable $guard = null,
    ): array {
        if ($kodeGate <= CardGateBalance::UNALLOCATED_GATE) {
            throw PrepaidBusinessException::hostValidation(
                'kodeGate harus positif; bucket belum dialokasikan tidak dapat dimutasi.'
            );
        }

        $scopedIdempotencyKey = self::scopedIdempotencyKey($idempotencyKey, $kodeGate);

        $need = $delta < 0 ? -$delta : 0;

        return DB::transaction(function () use (
            $card,
            $delta,
            $type,
            $reffNo,
            $terminalId,
            $outletId,
            $kodeGate,
            $acak,
            $scopedIdempotencyKey,
            $deviceId,
            $description,
            $need,
            $guard,
        ) {
            $locked = Card::query()->whereKey($card->getKey())->first();
            if (! $locked) {
                throw PrepaidBusinessException::cardNotFound();
            }

            // Saldo global lama tetap terlihat, tetapi tidak menjadi saldo gate.
            // Fase backfill akan memindahkan bucket 0 ke gate yang dapat diatribusi.
            $hasGateBalances = CardGateBalance::query()
                ->where('card_id', (int) $locked->id)
                ->exists();

            if (! $hasGateBalances) {
                // Sinkronkan inisialisasi pertama dengan mutasi legacy yang juga
                // mengunci baris kartu, lalu baca ulang setelah lock diperoleh.
                $locked = Card::query()->whereKey($card->getKey())->lockForUpdate()->first();
                if (! $locked) {
                    throw PrepaidBusinessException::cardNotFound();
                }

                $hasGateBalances = CardGateBalance::query()
                    ->where('card_id', (int) $locked->id)
                    ->exists();

                if (! $hasGateBalances) {
                    $legacyBalance = (int) ($locked->transactions()
                        ->orderByDesc('id')
                        ->value('last_balance') ?? $locked->balance_cached ?? 0);

                    DB::table('card_gate_balances')->insertOrIgnore([
                        'merchant_id'  => (int) $locked->merchant_id,
                        'card_id'      => (int) $locked->id,
                        'kode_gate'    => CardGateBalance::UNALLOCATED_GATE,
                        'prev_balance' => $legacyBalance,
                        'last_balance' => $legacyBalance,
                        'diff'         => 0,
                        'updated_at'   => now(),
                    ]);
                }
            }

            DB::table('card_gate_balances')->insertOrIgnore([
                'merchant_id'  => (int) $locked->merchant_id,
                'card_id'      => (int) $locked->id,
                'kode_gate'    => $kodeGate,
                'prev_balance' => 0,
                'last_balance' => 0,
                'diff'         => 0,
                'updated_at'   => now(),
            ]);

            /** @var CardGateBalance|null $bucket */
            $bucket = CardGateBalance::query()
                ->where('card_id', (int) $locked->id)
                ->where('kode_gate', $kodeGate)
                ->lockForUpdate()
                ->first();

            if (! $bucket) {
                throw PrepaidBusinessException::hostValidation('Saldo gate tidak dapat dikunci.');
            }

            if ($scopedIdempotencyKey !== null) {
                $existing = CardTransaction::query()
                    ->where('merchant_id', (int) $locked->merchant_id)
                    ->where('idempotency_key', $scopedIdempotencyKey)
                    ->first();

                if ($existing) {
                    $sameMutation = (int) $existing->card_id === (int) $locked->id
                        && (int) $existing->kode_gate === $kodeGate
                        && (string) $existing->transaction_type === $type
                        && (int) $existing->amount === abs($delta)
                        && (int) $existing->diff === $delta;

                    if (! $sameMutation) {
                        throw PrepaidBusinessException::hostValidation(
                            'idempotency_key sudah dipakai untuk mutasi berbeda.'
                        );
                    }

                    return [
                        'prev' => (int) $existing->prev_balance,
                        'last' => (int) $existing->last_balance,
                        'diff' => (int) $existing->diff,
                    ];
                }
            }

            $prev = (int) $bucket->last_balance;
            $last = $prev + $delta;

            if ($need > 0 && $last < 0) {
                throw PrepaidBusinessException::insufficientFund();
            }

            // ⭐⭐⭐ GUARD — dieksekusi DI DALAM transaksi ini.
            //
            // Posisi ini yang menjamin ATOMIC (Hard Rule 11):
            //  - baris `Card` & bucket `card_gate_balances` sudah di-lock
            //    (`lockForUpdate`) ⇒ request konkuren untuk kartu+gate yang
            //    sama akan BERHENTI di lock, bukan race.
            //  - idempotency check sudah lewat ⇒ REPLAY tidak pernah sampai
            //    ke sini (replay dikembalikan lebih awal, bukan error).
            //  - transaksi belum ditulis ⇒ guard yang melempar exception
            //    ⇒ seluruh mutasi rollback, saldo TIDAK berubah.
            if ($guard !== null) {
                $guard($locked, $kodeGate, $type);
            }

            $transaction = CardTransaction::create([
                'merchant_id'      => (int) $locked->merchant_id,
                'card_id'          => (int) $locked->id,
                'terminal_id'      => $terminalId,
                'outlet_id'        => $outletId,
                'transaction_type' => $type,
                'kode_gate'        => $kodeGate,
                'amount'           => abs($delta),
                'prev_balance'     => $prev,
                'last_balance'     => $last,
                'diff'             => $delta,
                'reff_no'          => $reffNo,
                'acak'             => $acak,
                'idempotency_key'  => $scopedIdempotencyKey,
                'device_id'        => $deviceId,
                'created_at'       => now(),
            ]);

            $bucket->forceFill([
                'prev_balance' => $prev,
                'last_balance' => $last,
                'diff'         => $delta,
                'updated_at'   => now(),
            ])->save();

            $aggregateBefore = (int) DB::table('card_gate_balances')
                ->where('card_id', (int) $locked->id)
                ->sum('last_balance') - $delta;

            DB::table('card_balances')->insertOrIgnore([
                'card_id'      => (int) $locked->id,
                'prev_balance' => $aggregateBefore,
                'last_balance' => $aggregateBefore,
                'diff'         => 0,
                'updated_at'   => now(),
            ]);

            DB::table('card_balances')->where('card_id', (int) $locked->id)->update([
                'prev_balance' => DB::raw('last_balance'),
                'diff'         => $delta,
                'updated_at'   => now(),
            ]);
            DB::table('card_balances')->where('card_id', (int) $locked->id)
                ->increment('last_balance', $delta);
            DB::table('cards')->where('id', (int) $locked->id)
                ->increment('balance_cached', $delta, ['updated_at' => now()]);

            CardHistory::create([
                'merchant_id'         => (int) $locked->merchant_id,
                'card_id'             => (int) $locked->id,
                'card_transaction_id' => (int) $transaction->id,
                'trx_desc'            => $description,
                'amount'              => abs($delta),
                'prev_balance'        => $prev,
                'last_balance'        => $last,
                'terminal_id'         => $terminalId,
                'created_at'          => now(),
            ]);

            return ['prev' => $prev, 'last' => $last, 'diff' => $delta];
        });
    }
}
