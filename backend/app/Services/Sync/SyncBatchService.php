<?php

namespace App\Services\Sync;

use App\Exceptions\PrepaidBusinessException;
use App\Models\Card;
use App\Models\CardTransaction;
use App\Models\DeviceSyncBatch;
use App\Support\Prepaid\TicketingCode;
use App\Support\Prepaid\PrepaidResponse;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ Antrean offline device → server.
 *
 * ⭐ PRINSIP: device yang offline **sudah menulis kartunya**. Batch sync ini
 * hanya **merekonsiliasi ledger server** agar saldo server sama dengan kartu —
 * BUKAN mengulang operasi pada kartu.
 *
 * 4 tipe antrean (sesuai `DiagnosticModel.unsynced*`):
 *  - `topup`         → top-up yang sudah dilakukan di kartu
 *  - `sale`          → penjualan/redeem ride yang sudah dilakukan di kartu
 *  - `refund`        → refund yang sudah dilakukan di kartu
 *  - `close_cashier` → tutup kasir (rekonsiliasi shift, tanpa ubah kartu)
 *
 * ⭐ IDEMPOTENSI berlapis:
 *  1. **Level batch** — `UNIQUE (merchant_id, batch_ref)`. Batch dengan
 *     `batch_ref` sama tidak diproses dua kali; hasil lama dikembalikan.
 *  2. **Level item** — `card_transactions.idempotency_key` = `{tipe}:{reff_no}`.
 *     Item yang sama di batch berbeda juga tidak recounted.
 */
class SyncBatchService
{
    public const TYPE_TOPUP         = 'topup';
    public const TYPE_SALE          = 'sale';
    public const TYPE_REFUND        = 'refund';
    public const TYPE_CLOSE_CASHIER = 'close_cashier';

    /**
     * ⭐ Peta tipe antrean device → tipe ledger kartu.
     *
     * ⚠️ PENTING: `card_transactions.transaction_type` punya CHECK constraint
     * yang HANYA mengizinkan:
     *   topup, deduct, redeem, refund, void, exit_reset, adjustment
     * (sama persis dengan skema ACC asli — lihat `tools/live_schema.sql`).
     *
     * Jadi tipe antrean **tidak boleh** dipakai apa adanya sebagai tipe ledger.
     * Pemetaannya:
     *  - `topup`  → `topup`    (top-up yang sudah dilakukan di kartu)
     *  - `refund` → `refund`   (refund yang sudah dilakukan di kartu)
     *  - `sale`   → `deduct`   ⭐ penjualan ride di kasir = POTONG saldo kartu
     *                            (sama seperti endpoint prepaid `/deduct`)
     *  - `close_cashier` → **TIDAK** masuk ledger kartu (lihat catatan di bawah)
     *
     * ⭐ `close_cashier` (tutup kasir) tidak boleh ditulis ke `card_transactions`
     * karena: (a) tidak ada kartu, dan (b) kolom `card_id` pada skema ACC
     * adalah `NOT NULL`. Rekonsiliasi shift cukup dicatat di
     * `device_sync_batches.detail`.
     *
     * Tipe antrean aslinya tetap TERPERTAHANKAN di `idempotency_key`
     * (`{tipe_antrean}:{reff_no}`) sehingga idempotensi & penelusuran aman.
     */
    private const LEDGER_TYPE = [
        self::TYPE_TOPUP   => 'topup',
        self::TYPE_REFUND  => 'refund',
        self::TYPE_SALE    => 'deduct',
    ];

    /**
     * @return array<string,mixed>
     */
    public function apply(array $payload, int $merchantId, ?int $terminalId = null, ?string $deviceId = null): array
    {
        $batchRef = trim((string) ($payload['batch_ref'] ?? ''));
        if ($batchRef === '') {
            throw new PrepaidBusinessException(TicketingCode::ERROR_UNKNOWN, 'batch_ref wajib diisi');
        }

        $items = $payload['items'] ?? [];
        if (! is_array($items)) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_UNKNOWN, 'items harus berupa array');
        }

        // ⭐ IDEMPOTENSI LEVEL BATCH
        $existing = DeviceSyncBatch::query()
            ->where('merchant_id', $merchantId)
            ->where('batch_ref', $batchRef)
            ->first();

        if ($existing) {
            return $this->resultPayload($existing);
        }

        $batch = DeviceSyncBatch::create([
            'merchant_id' => $merchantId,
            'device_id'   => (string) ($deviceId ?: ($payload['device_id'] ?? 'unknown')),
            'terminal_id' => $terminalId,
            'batch_ref'   => $batchRef,
            'item_count'  => count($items),
            'status'      => 'received',
            'detail'      => [],
            'received_at' => now(),
        ]);

        $results = [];
        $accepted = 0;
        $rejected = 0;

        foreach ($items as $item) {
            if (! is_array($item)) {
                $rejected++;
                $results[] = ['reff_no' => '', 'code' => TicketingCode::ERROR_UNKNOWN, 'message' => 'Item bukan object'];
                continue;
            }

            try {
                $result = $this->applyItem($item, $merchantId, $terminalId);
                $accepted++;
                $results[] = $result;
            } catch (PrepaidBusinessException $e) {
                $rejected++;
                $results[] = [
                    'reff_no' => (string) ($item['reff_no'] ?? ''),
                    'code'    => $e->ticketingCode,
                    'message' => $e->getMessage(),
                ];
            }
        }

        $status = match (true) {
            $rejected === 0              => 'applied',
            $accepted === 0              => 'rejected',
            default                      => 'partial',
        };

        $batch->forceFill([
            'status'     => $status,
            'detail'     => ['results' => $results],
            'applied_at' => now(),
        ])->save();

        return $this->resultPayload($batch->fresh());
    }

    /**
     * @return array<string,mixed>
     */
    private function applyItem(array $item, int $merchantId, ?int $terminalId): array
    {
        $type    = (string) ($item['type'] ?? '');
        $reffNo  = trim((string) ($item['reff_no'] ?? ''));
        $amount  = (int) ($item['amount'] ?? 0);
        $cardNo  = (string) ($item['card_number'] ?? '');

        if ($reffNo === '') {
            throw new PrepaidBusinessException(TicketingCode::ERROR_UNKNOWN, 'reff_no wajib diisi');
        }

        if ($type === self::TYPE_CLOSE_CASHIER) {
            // ⭐ Tutup kasir TIDAK mengubah saldo kartu dan tidak punya kartu,
            //    jadi TIDAK ditulis ke `card_transactions` (kolom `card_id`
            //    di skema ACC = NOT NULL). Rekonsiliasi shift dicatat di
            //    `device_sync_batches.detail` oleh pemanggil.
            return [
                'reff_no' => $reffNo,
                'code'    => TicketingCode::NO_ERROR,
                'message' => 'OK',
                'type'    => $type,
                'amount'  => $amount,
                'ledger'  => null,
            ];
        }

        if ($cardNo === '') {
            throw new PrepaidBusinessException(TicketingCode::ERROR_INVALID_CARD, 'card_number wajib diisi');
        }

        $card = Card::query()
            ->where('merchant_id', $merchantId)
            ->where(function ($q) use ($cardNo) {
                $q->where('card_number', $cardNo)->orWhere('card_uid', $cardNo);
            })
            ->first();

        if (! $card) {
            throw PrepaidBusinessException::cardNotFound();
        }

        $delta = match ($type) {
            self::TYPE_TOPUP, self::TYPE_REFUND => $amount,
            self::TYPE_SALE                    => -$amount,
            default => throw new PrepaidBusinessException(TicketingCode::ERROR_UNKNOWN, "Tipe item tidak dikenal: {$type}"),
        };

        $ledgerType = self::LEDGER_TYPE[$type] ?? null;
        if ($ledgerType === null) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_UNKNOWN, "Tipe item tidak dikenal: {$type}");
        }

        $this->recordLedger(
            $merchantId, $terminalId, $card->id, $ledgerType, abs($delta), $reffNo, $cardNo,
            $delta, $type,
        );

        return [
            'reff_no' => $reffNo,
            'code'    => TicketingCode::NO_ERROR,
            'message' => 'OK',
            'type'    => $type,
            'amount'  => abs($delta),
            'ledger'  => $ledgerType,
        ];
    }

    /**
     * Tulis ledger + update cache saldo.
     *
     * @param int $delta perubahan saldo (positif = bertambah)
     */
    private function recordLedger(
        int $merchantId,
        ?int $terminalId,
        ?int $cardId,
        string $type,
        int $amount,
        string $reffNo,
        string $cardNumber = '',
        int $delta = 0,
        ?string $queueType = null,
    ): void {
        // ⭐ idempotency key memakai TIPE ANTREAN (bukan tipe ledger) supaya
        //    `sale` dan `deduct` tidak saling bentrok.
        $key = ($queueType ?? $type).':'.$reffNo;

        DB::transaction(function () use ($merchantId, $terminalId, $cardId, $type, $amount, $reffNo, $cardNumber, $delta, $key) {
            // ⭐ IDEMPOTENSI LEVEL ITEM
            $existing = CardTransaction::query()
                ->where('merchant_id', $merchantId)
                ->where('idempotency_key', $key)
                ->first();

            if ($existing) {
                return;
            }

            $prev = 0;
            $last = 0;

            if ($cardId !== null) {
                $card = Card::query()->whereKey($cardId)->lockForUpdate()->first();
                if (! $card) {
                    throw PrepaidBusinessException::cardNotFound();
                }
                $prev = (int) ($card->transactions()->orderByDesc('id')->value('last_balance') ?? $card->balance_cached ?? 0);
                $last = $prev + $delta;

                CardTransaction::create([
                    'merchant_id'     => $merchantId,
                    'card_id'         => $card->id,
                    'terminal_id'     => $terminalId,
                    'transaction_type'=> $type,
                    'amount'          => $amount,
                    'prev_balance'    => $prev,
                    'last_balance'    => $last,
                    'diff'            => $last - $prev,
                    'reff_no'         => $reffNo,
                    'idempotency_key' => $key,
                    'created_at'      => now(),
                ]);

                DB::table('card_balances')->updateOrInsert(
                    ['card_id' => $card->id],
                    ['prev_balance' => $prev, 'last_balance' => $last, 'diff' => $last - $prev, 'updated_at' => now()]
                );

                $card->forceFill(['balance_cached' => $last])->save();

                return;
            }

            // Tidak ada kartu (mis. tutup kasir) — tetap catat transaksi tanpa saldo.
            CardTransaction::create([
                'merchant_id'     => $merchantId,
                'card_id'         => null,
                'terminal_id'     => $terminalId,
                'transaction_type'=> $type,
                'amount'          => $amount,
                'prev_balance'    => 0,
                'last_balance'    => 0,
                'diff'            => 0,
                'reff_no'         => $reffNo,
                'idempotency_key' => $key,
                'created_at'      => now(),
            ]);
        });
    }

    /**
     * @return array<string,mixed>
     */
    private function resultPayload(DeviceSyncBatch $batch): array
    {
        $detail = $batch->detail ?: [];
        $results = $detail['results'] ?? [];

        $accepted = 0;
        $rejected = 0;
        foreach ($results as $r) {
            if (($r['code'] ?? 0) === TicketingCode::NO_ERROR) {
                $accepted++;
            } else {
                $rejected++;
            }
        }

        return [
            'batch_ref' => (string) $batch->batch_ref,
            'status'    => (string) $batch->status,
            'accepted'  => $accepted,
            'rejected'  => $rejected,
            'results'   => $results,
            'received_at' => $batch->received_at?->format('Y-m-d H:i:s') ?? '',
            'applied_at'  => $batch->applied_at?->format('Y-m-d H:i:s') ?? '',
        ];
    }
}
