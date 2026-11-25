<?php

namespace App\Services\Card;

use App\Exceptions\PrepaidBusinessException;
use App\Models\Card;
use App\Models\CardTransaction;
use App\Models\GateSector;
use App\Models\ProductPrice;
use App\Services\Prepaid\CardLedger;
use App\Services\Prepaid\PrepaidContext;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ F8.4 — Orchestrasi tap kartu di gerbang (mode kartu).
 *
 * ⭐ Mengimplementasikan urutan design doc §5.3:
 * ```
 * 1. find + read balance
 * 2. fee = harga produk untuk gate ini (product_prices + gate_sectors)
 * 3. if balance < fee → GAGAL, palang TIDAK dibuka
 * 4. deduct di kartu
 * 5. buka palang            ← hanya SETELAH deduct sukses
 * 6. catat LOKAL (card_sessions + ledger)
 * 7. if palang GAGAL → rollback: refund LANGSUNG KE KARTU + catat refund
 * ```
 *
 * ⭐ **Trial web-side (F8.4):** kartu virtual — sumber kebenaran saldo adalah
 *   **ledger server** (`card_transactions`), bukan value block MIFARE.
 *   ⚠️ Saat perangkat fisik datang, yang berubah hanya **lapisan fisik**
 *   (potong di kartu dulu, baru sync). **Contract & aturannya sama**:
 *   potong dulu, baru buka palang.
 *
 * ⭐ **Tidak insert `card_transactions` manual** — `CardLedger` sudah
 *   menuliskannya (satu transaksi: `card_transactions` + `card_balances` +
 *   `cards.balance_cached` + `card_histories`). Tabel punya
 *   `UNIQUE (merchant_id, idempotency_key)` ⇒ insert kedua akan gagal.
 *
 * ⭐ **Rollback = 2 baris** (`deduct` lalu `refund`), bukan 1 baris `void`
 *   (keputusan audit design doc §5.3) — lebih mudah direkonsiliasi dengan
 *   mutasi nyata di kartu.
 */
class CardGateService
{
    public function __construct(
        private readonly CardLedger $ledger,
        private readonly CardSessionWriter $sessions,
    ) {}

    /**
     * ⭐ Tahap 1 — baca kartu + hitung fee. **TIDAK mengubah saldo.**
     *
     * @return array{
     *     card_id:int, card_uid:string, card_number:?string,
     *     balance_before:int, fee:int, balance_after:int, sufficient:bool
     * }
     */
    public function inquiry(array $p, PrepaidContext $ctx, int $terminalId): array
    {
        $card = $this->findCard($p, $ctx);
        $fee = $this->feeForTerminal($terminalId, (int) $ctx->merchant->id);

        $balance = $card->currentBalance();

        return [
            'card_id'        => (int) $card->id,
            'card_uid'       => (string) $card->card_uid,
            'card_number'    => $card->card_number !== null ? (string) $card->card_number : null,
            'balance_before' => $balance,
            'fee'            => $fee,
            'balance_after'  => $balance - $fee,
            'sufficient'     => $balance >= $fee,
        ];
    }

    /**
     * ⭐ Tahap 2 — potong saldo.
     *
     * ⚠️ Ini dipanggil **SETELAH** palang siap dibuka, dan **SEBELUM**
     *    perintah palang dikirim. Bila palang gagal ⇒ panggil [rollback].
     *
     * @return array{
     *     card_id:int, card_uid:string, balance_before:int,
     *     balance_after:int, fee:int, reff_no:string, session_id:string
     * }
     */
    public function deduct(array $p, PrepaidContext $ctx, int $terminalId): array
    {
        $card = $this->findCard($p, $ctx);
        $fee = $this->feeForTerminal($terminalId, (int) $ctx->merchant->id);

        $reffNo = trim((string) (self::field($p, 'reff_no') ?? ''));
        if ($reffNo === '') {
            $reffNo = 'GATE-'.now()->format('YmdHis').'-'.random_int(1000, 9999);
        }

        // ⭐ Idempotensi: reff_no sama ⇒ jangan potong dua kali.
        $idempotencyKey = 'cardgate:'.$reffNo;

        $existing = CardTransaction::query()
            ->where('merchant_id', $ctx->merchant->id)
            ->where('idempotency_key', $idempotencyKey)
            ->first();

        if ($existing) {
            $balance = $card->currentBalance();

            return [
                'card_id'        => (int) $card->id,
                'card_uid'       => (string) $card->card_uid,
                'balance_before' => (int) $existing->prev_balance,
                'balance_after'  => $balance,
                'fee'            => (int) $existing->amount,
                'reff_no'        => $reffNo,
                'session_id'     => $this->sessionIdFor($p, $reffNo),
            ];
        }

        $balanceBefore = $card->currentBalance();

        if ($balanceBefore < $fee) {
            // ⭐ 4099 — kode yang sama dengan vendor & device (patch T-7).
            throw PrepaidBusinessException::insufficientFund();
        }

        $result = $this->ledger->debit(
            card: $card,
            amount: $fee,
            type: 'deduct',
            reffNo: $reffNo,
            terminalId: $terminalId,
            outletId: $ctx->outlet?->id,
            idempotencyKey: $idempotencyKey,
            deviceId: $ctx->terminal?->terminal_code,
            description: 'Deduct kartu di gate',
        );

        $sessionId = $this->sessionIdFor($p, $reffNo);

        $this->sessions->write(
            merchantId: (int) $ctx->merchant->id,
            cardId: (int) $card->id,
            sessionId: $sessionId,
            initialBalance: $balanceBefore,
            lastBalance: $result['last'],
            terminalId: $terminalId,
            gateId: $terminalId,
        );

        return [
            'card_id'        => (int) $card->id,
            'card_uid'       => (string) $card->card_uid,
            'balance_before' => $balanceBefore,
            'balance_after'  => $result['last'],
            'fee'            => $fee,
            'reff_no'        => $reffNo,
            'session_id'     => $sessionId,
        ];
    }

    /**
     * ⭐ Tahap 3 — rollback: kembalikan saldo ke kartu.
     *
     * Dipanggil kalau palang GAGAL dibuka setelah deduct sukses.
     *
     * ⭐ **2 baris**: `deduct` (sudah ada) lalu `refund` (baris ini).
     *   Bukan 1 baris `void` — supaya rekonsiliasi dengan mutasi di kartu mudah.
     *
     * @return array{card_id:int, card_uid:string, refunded:int, balance_after:int, reff_no:string}
     */
    public function rollback(array $p, PrepaidContext $ctx, int $terminalId): array
    {
        $card = $this->findCard($p, $ctx);

        $reffNo = trim((string) (self::field($p, 'reff_no') ?? ''));
        if ($reffNo === '') {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'reff_no wajib diisi untuk rollback'
            );
        }

        $deductKey = 'cardgate:'.$reffNo;
        $refundKey = 'cardgate-refund:'.$reffNo;

        $deductTx = CardTransaction::query()
            ->where('merchant_id', $ctx->merchant->id)
            ->where('idempotency_key', $deductKey)
            ->first();

        if (! $deductTx) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Tidak ada deduct untuk reff_no '.$reffNo
            );
        }

        // ⭐ Idempoten: refund untuk reff_no sama tidak boleh dobel.
        $existingRefund = CardTransaction::query()
            ->where('merchant_id', $ctx->merchant->id)
            ->where('idempotency_key', $refundKey)
            ->first();

        if ($existingRefund) {
            return [
                'card_id'      => (int) $card->id,
                'card_uid'     => (string) $card->card_uid,
                'refunded'     => (int) $existingRefund->amount,
                'balance_after'=> $card->currentBalance(),
                'reff_no'      => $reffNo,
            ];
        }

        $result = $this->ledger->credit(
            card: $card,
            amount: (int) $deductTx->amount,
            type: 'refund',
            reffNo: $reffNo,
            terminalId: $terminalId,
            outletId: $ctx->outlet?->id,
            idempotencyKey: $refundKey,
            deviceId: $ctx->terminal?->terminal_code,
            description: 'Refund kartu (palang gagal)',
        );

        return [
            'card_id'      => (int) $card->id,
            'card_uid'     => (string) $card->card_uid,
            'refunded'     => (int) $deductTx->amount,
            'balance_after'=> $result['last'],
            'reff_no'      => $reffNo,
        ];
    }

    // ── helper ────────────────────────────────────────────────────────────

    /**
     * Cari kartu milik tenant konteks + pastikan bisa dipakai.
     */
    private function findCard(array $p, PrepaidContext $ctx): Card
    {
        $uid    = trim((string) (self::field($p, 'card_uid') ?? ''));
        $number = trim((string) (self::field($p, 'card_number') ?? ''));

        if ($uid === '' && $number === '') {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_INVALID_CARD,
                'card_uid atau card_number wajib diisi'
            );
        }

        $card = Card::query()
            ->where('merchant_id', $ctx->merchant->id)
            ->where(function ($q) use ($uid, $number) {
                if ($uid !== '') {
                    $q->where('card_uid', $uid);
                }
                if ($number !== '') {
                    $q->orWhere('card_number', $number);
                }
            })
            ->first();

        if (! $card) {
            throw PrepaidBusinessException::cardNotFound();
        }

        if ((bool) $card->is_block) {
            throw PrepaidBusinessException::blocked();
        }
        if ($card->status !== null && $card->status !== 'active') {
            throw PrepaidBusinessException::invalidCard();
        }
        if ($card->card_expirity !== null && $card->card_expirity !== '') {
            try {
                if (\Illuminate\Support\Carbon::parse($card->card_expirity)->isPast()) {
                    throw PrepaidBusinessException::cardExpired();
                }
            } catch (\Throwable $e) {
                if ($e instanceof PrepaidBusinessException) {
                    throw $e;
                }
                // Tanggal tidak bisa diparse → abaikan (jangan gagalkan tap).
            }
        }

        return $card;
    }

    /**
     * ⭐ Fee gate = `gate_sectors → product_sectors → product_prices`.
     *
     * Mengikuti pola yang sudah dipakai `GateController::sync()` — harga
     * efektif terbaru yang masih berlaku.
     */
    private function feeForTerminal(int $terminalId, int $merchantId): int
    {
        $gateSector = GateSector::query()
            ->where('merchant_id', $merchantId)
            ->where('terminal_id', $terminalId)
            ->orderBy('id')
            ->first();

        if (! $gateSector) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Terminal ini tidak punya produk yang boleh dijual'
            );
        }

        $productId = DB::table('product_sectors')
            ->where('id', $gateSector->product_sector_id)
            ->value('product_id');

        if (! $productId) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Produk untuk gate ini tidak ditemukan'
            );
        }

        $price = ProductPrice::query()
            ->where('product_id', $productId)
            ->where(function ($q) {
                $q->whereNull('effective_to')->orWhere('effective_to', '>=', now());
            })
            ->orderByDesc('effective_from')
            ->first();

        if (! $price) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Harga produk untuk gate ini belum ditetapkan'
            );
        }

        return (int) $price->price;
    }

    /**
     * Idempotensi sesi — `session_id` dari payload, atau diturunkan dari reff_no.
     */
    private function sessionIdFor(array $p, string $reffNo): string
    {
        $sessionId = trim((string) (self::field($p, 'session_id') ?? ''));

        return $sessionId !== '' ? $sessionId : 'SES-'.$reffNo;
    }

    /**
     * Ambil field dari payload (snake_case + fallback camelCase).
     */
    private static function field(array $p, string $snake): mixed
    {
        if (array_key_exists($snake, $p)) {
            return $p[$snake];
        }
        $camel = lcfirst(str_replace(' ', '', ucwords(str_replace('_', ' ', $snake))));

        return $p[$camel] ?? null;
    }
}
