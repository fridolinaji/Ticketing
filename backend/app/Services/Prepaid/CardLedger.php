<?php

namespace App\Services\Prepaid;

use App\Exceptions\PrepaidBusinessException;
use App\Models\Card;
use App\Models\CardHistory;
use App\Models\CardTransaction;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ Mutasi saldo kartu — ATOMIK.
 *
 * Semua perubahan saldo lewat satu transaksi DB dengan `lockForUpdate()` pada
 * baris kartu, lalu menulis 3 tempat sekaligus:
 *   1. `card_transactions` — ledger (sumber kebenaran)
 *   2. `card_balances`      — prev/last/diff
 *   3. `cards.balance_cached` — cache untuk pembacaan cepat
 *
 * ⭐ANGKA uang = INTEGER rupiah (tanpa float). `diff` = last - prev.
 */
class CardLedger
{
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
    ): array {
        return $this->mutate($card, -$amount, $type, $reffNo, $terminalId, $outletId, $kodeGate, $acak, $idempotencyKey, $deviceId, $description);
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
    ): array {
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
}
