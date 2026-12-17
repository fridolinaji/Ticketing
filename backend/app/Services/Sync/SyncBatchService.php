<?php

namespace App\Services\Sync;

use App\Exceptions\PrepaidBusinessException;
use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\CardTransaction;
use App\Models\DeviceSyncBatch;
use App\Models\Ticket;
use App\Services\Prepaid\CardLedger;
use App\Services\Ticket\TicketGateService;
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
    public function __construct(
        private readonly TicketGateService $ticketGate,
    ) {
    }

    public const TYPE_TOPUP         = 'topup';
    public const TYPE_SALE          = 'sale';
    public const TYPE_REFUND        = 'refund';
    public const TYPE_CLOSE_CASHIER = 'close_cashier';

    /**
     * ⭐ F6.13 — Redeem tiket hasil validasi offline (web app gate).
     *
     * Memakai kontrak batch yang SAMA (tabel `device_sync_batches`) — bukan
     * kontrak baru. Bedanya hanya tipe item.
     */
    public const TYPE_TICKET_REDEEM = 'ticket_redeem';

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
                // ⭐ `errors` ikut dibawa (mis. `gate_code` = 601/602) supaya
                //   tablet tahu alasan penolakan tanpa mengubah kosakata F3.
                $results[] = array_merge([
                    'reff_no' => (string) ($item['reff_no'] ?? ''),
                    'code'    => $e->ticketingCode,
                    'message' => $e->getMessage(),
                ], $e->errors);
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
     * ⭐ F6.13 — Terapkan redeem tiket dari antrean offline.
     *
     * - Tiket WAJIB milik tenant batch (isolasi tenant, fail-closed).
     * - Memakai `TicketGateService` ⇒ redeem tetap ATOMIK (conditional UPDATE)
     *   dan tidak bisa dipakai dua kali walau datang dari 2 tablet.
     * - ⭐ Kosakata kode item tetap F3 (`TicketingCode`); kode aturan tiket
     *   (200/601/602) dibawa di field terpisah `gate_code` supaya kontrak F3
     *   tidak berubah tapi tablet tetap tahu alasan penolakan.
     *
     * @return array<string,mixed>
     */
    private function applyTicketRedeem(array $item, int $merchantId, string $reffNo): array
    {
        $ticketNo = trim((string) ($item['ticket_no'] ?? $reffNo));

        if ($ticketNo === '') {
            throw new PrepaidBusinessException(TicketingCode::ERROR_UNKNOWN, 'ticket_no wajib diisi');
        }

        $ticket = Ticket::query()
            ->where('merchant_id', $merchantId)
            ->where('ticket_no', $ticketNo)
            ->first();

        if (! $ticket) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_UNKNOWN,
                'Tiket tidak ditemukan: '.$ticketNo,
            );
        }

        $result = $this->ticketGate->redeem($ticket);

        if (! $result->isOk()) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_UNKNOWN,
                $result->message,
                ['gate_code' => $result->code],
            );
        }

        return [
            'reff_no'   => $reffNo,
            'code'      => TicketingCode::NO_ERROR,
            'message'   => 'OK',
            'type'      => self::TYPE_TICKET_REDEEM,
            'ticket_no' => $ticketNo,
            'gate_code' => $result->code,
            'ledger'    => null,
        ];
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

        if ($type === self::TYPE_TICKET_REDEEM) {
            return $this->applyTicketRedeem($item, $merchantId, $reffNo);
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

        // ⭐⭐ D4 — `kode_gate` WAJIB untuk mutasi kartu.
        //
        //   Offline sync = rekonsiliasi. Device SUDAH menulis kartu; server
        //   cuma menandai saldo di bucket yang benar. Kalau `kode_gate`
        //   kosong, server TIDAK boleh menebak — salah bucket = uang hilang
        //   (D4). Item ditolak (quarantine), sisanya batch tetap jalan.
        $kodeGate = $this->int($item, 'kode_gate') ?? $this->int($item, 'kodeGate');
        if ($kodeGate === null || $kodeGate <= 0) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'kode_gate wajib diisi untuk mutasi kartu (D4)'
            );
        }

        $this->recordLedger(
            $merchantId, $terminalId, $card->id, $ledgerType, abs($delta), $reffNo, $cardNo,
            $delta, $type, $kodeGate,
        );

        return [
            'reff_no'   => $reffNo,
            'code'      => TicketingCode::NO_ERROR,
            'message'   => 'OK',
            'type'      => $type,
            'amount'    => abs($delta),
            'ledger'    => $ledgerType,
            'kode_gate' => $kodeGate,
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
        ?int $kodeGate = null,
    ): void {
        // ⭐ idempotency key memakai TIPE ANTREAN (bukan tipe ledger) supaya
        //    `sale` dan `deduct` tidak saling bentrok.
        $rawKey = ($queueType ?? $type).':'.$reffNo;

        // ⭐⭐ Key TURUNAN GATE — satu helper canonical (`CardLedger`).
        //   reff_no yang sama di gate BERBEDA tidak boleh saling menimpa,
        //   dan pemeriksaan idempotensi di service mana pun memakai format
        //   yang sama (Fase 4, key turunan gate).
        $key = $kodeGate !== null
            ? CardLedger::scopedIdempotencyKey($rawKey, $kodeGate)
            : $rawKey;

        DB::transaction(function () use ($merchantId, $terminalId, $cardId, $type, $amount, $reffNo, $cardNumber, $delta, $key, $kodeGate) {
            // ⭐ IDEMPOTENSI LEVEL ITEM
            $existing = CardTransaction::query()
                ->where('merchant_id', $merchantId)
                ->where('idempotency_key', $key)
                ->first();

            if ($existing) {
                return;
            }

            if ($cardId !== null) {
                $card = Card::query()->whereKey($cardId)->lockForUpdate()->first();
                if (! $card) {
                    throw PrepaidBusinessException::cardNotFound();
                }

                // ⭐⭐ BUCKET PER-GATE = sumber kebenaran saldo (D1).
                //   Saldo legacy yang belum dialokasikan ditampung bucket 0
                //   (backfill Fase 6), jadi agregat tetap sama dengan jumlah
                //   bucket — persis seperti `CardLedger::mutatePerGate()`.
                $hasGateBalances = CardGateBalance::query()
                    ->where('card_id', (int) $card->id)
                    ->exists();

                if (! $hasGateBalances) {
                    $legacyBalance = (int) ($card->transactions()
                        ->orderByDesc('id')
                        ->value('last_balance') ?? $card->balance_cached ?? 0);

                    DB::table('card_gate_balances')->insertOrIgnore([
                        'merchant_id'  => (int) $card->merchant_id,
                        'card_id'      => (int) $card->id,
                        'kode_gate'    => CardGateBalance::UNALLOCATED_GATE,
                        'prev_balance' => $legacyBalance,
                        'last_balance' => $legacyBalance,
                        'diff'         => 0,
                        'updated_at'   => now(),
                    ]);
                }

                DB::table('card_gate_balances')->insertOrIgnore([
                    'merchant_id'  => (int) $card->merchant_id,
                    'card_id'      => (int) $card->id,
                    'kode_gate'    => (int) $kodeGate,
                    'prev_balance' => 0,
                    'last_balance' => 0,
                    'diff'         => 0,
                    'updated_at'   => now(),
                ]);

                /** @var CardGateBalance|null $bucket */
                $bucket = CardGateBalance::query()
                    ->where('card_id', (int) $card->id)
                    ->where('kode_gate', (int) $kodeGate)
                    ->lockForUpdate()
                    ->first();

                if (! $bucket) {
                    throw PrepaidBusinessException::hostValidation('Saldo gate tidak dapat dikunci.');
                }

                $prev = (int) $bucket->last_balance;
                $last = $prev + $delta;

                CardTransaction::create([
                    'merchant_id'     => $merchantId,
                    'card_id'         => $card->id,
                    'terminal_id'     => $terminalId,
                    'transaction_type'=> $type,
                    'kode_gate'       => $kodeGate,
                    'amount'          => $amount,
                    'prev_balance'    => $prev,
                    'last_balance'    => $last,
                    'diff'            => $delta,
                    'reff_no'         => $reffNo,
                    'idempotency_key' => $key,
                    'created_at'      => now(),
                ]);

                $bucket->forceFill([
                    'prev_balance' => $prev,
                    'last_balance' => $last,
                    'diff'         => $delta,
                    'updated_at'   => now(),
                ])->save();

                // ⭐ Agregat display = jumlah bucket (D3).
                $aggregate = (int) DB::table('card_gate_balances')
                    ->where('card_id', (int) $card->id)
                    ->sum('last_balance');

                DB::table('card_balances')->updateOrInsert(
                    ['card_id' => $card->id],
                    [
                        'prev_balance' => $aggregate - $delta,
                        'last_balance' => $aggregate,
                        'diff'         => $delta,
                        'updated_at'   => now(),
                    ]
                );

                $card->forceFill(['balance_cached' => $aggregate])->save();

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
     * ⭐ Baca integer dari payload item (atau array biasa).
     *
     * @param  array<string,mixed>  $item
     */
    private function int(array $item, string $key): ?int
    {
        $raw = $item[$key] ?? null;

        if ($raw === null || $raw === '' || is_bool($raw) || ! is_numeric($raw)) {
            return null;
        }

        return (int) $raw;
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