<?php

namespace App\Services\Prepaid;

use App\Exceptions\PrepaidBusinessException;
use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\TopupIntent;
use App\Models\TopupTransaction;
use App\Services\Card\GateScope;
use App\Services\Card\GateScopeResolver;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Str;

/**
 * ⭐⭐ FASE 4 — Alur top-up 2 FASE **per-gate**.
 *
 * Plan induk: `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md`
 * §Fase 4 butir 4 & 5, §10.1 O1.
 *
 * Fase 1 (inquiry)  → server membuat intent + `approval_code` **+ mengikat
 *                     `kode_gate`**. ⭐ TIDAK ADA saldo yang dikreditkan.
 * Fase 2 (confirm)  → server **validasi ulang** `kode_gate`, baru_then
 *                     mengkreditkan saldo ke **bucket gate** & menulis ledger
 *                     + `topup_amount_items`.
 *
 * ⭐ **Kenapa gate diikat di fase 1** (bukan di fase 2):
 *   Confirm bisa datang dari request/device BERBEDA. Kalau gate tidak
 *   diikat sejak inquiry, confirm tidak tahu bucket mana ⇒ **uang masuk
 *   bucket salah ⇒ uang hilang** (D4).
 *
 * ⭐ **O1 — top-up generic wajib pilih wahana**:
 *   - `kode_gate` eksplisit (dari layar picker) ⇒ dipakai.
 *   - terminal memetakan tepat 1 gate ⇒ gate itu yang dipakai (mis. Loket
 *     Wahana N & Gate N resolve ke `kode_gate` sama).
 *   - terminal memetakan >1 gate ⇒ **TOLAK** (wajib pilih), BUKAN default.
 */
class TopupService
{
    /** Masa berlaku approval code. */
    public const APPROVAL_TTL_MINUTES = 5;

    public function __construct(
        private readonly CardLedger $ledger,
        private readonly GateScopeResolver $scope,
    ) {}

    /**
     * Fase 1 — inquiry / persetujuan.
     *
     * @return array<string,string>  payload `DataTopupInquiry`
     */
    public function inquiry(array $p, PrepaidContext $ctx): array
    {
        $cardNumber = (string) (self::field($p, 'card_number') ?? '');
        $amount     = $this->toAmount(self::field($p, 'amount'));

        if ($cardNumber === '') {
            throw new PrepaidBusinessException(TicketingCode::ERROR_INVALID_CARD, 'cardNumber wajib diisi');
        }
        if ($amount <= 0) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_TOPUP_BALANCE, 'amount harus > 0');
        }

        $card = $this->findCard($ctx, $cardNumber);
        $this->assertUsable($card);

        // ⭐ Gate diikat SEKARANG — dipakai di confirm.
        $scope = $this->resolveScope($p, $ctx);

        $prev = CardGateBalance::balanceOf((int) $card->id, $scope->kodeGate);
        $reffNo = (string) (self::field($p, 'reff_no') ?? '');

        $intent = TopupIntent::create([
            'merchant_id'  => $ctx->merchant->id,
            'card_id'      => $card->id,
            'card_number'  => $card->card_number,
            'kode_gate'    => $scope->kodeGate,
            'approval_code'=> $this->newApprovalCode(),
            'amount'       => $amount,
            'prev_balance' => $prev,
            'terminal_id'  => $ctx->terminal?->id,
            'outlet_id'    => $ctx->outlet?->id,
            'status'       => 'approved',
            'expires_at'   => now()->addMinutes(self::APPROVAL_TTL_MINUTES),
            'created_at'   => now(),
        ]);

        // ⭐ Nama field wire PERSIS @SerializedName model Kotlin APK.
        return [
            'approval_code' => (string) $intent->approval_code,
            'card_number'   => (string) $card->card_number,
            'topup_amount'  => (string) $amount,
            'prev_balance'  => (string) $prev,
            'reff_no'       => $reffNo !== '' ? $reffNo : (string) $intent->id,
            // ⭐ Gate terikat — device & UI bisa menampilkan gate mana.
            'kode_gate'     => (string) $scope->kodeGate,
        ];
    }

    /**
     * Fase 2 — confirm / eksekusi.
     *
     * @return array<string,string>  payload `DataTopupConfirm`
     */
    public function confirm(array $p, PrepaidContext $ctx): array
    {
        $approvalCode = (string) (self::field($p, 'approval_code') ?? '');
        if ($approvalCode === '') {
            throw new PrepaidBusinessException(TicketingCode::ERROR_HOST_VALIDATION_FAILED, 'approvalCode wajib diisi');
        }

        return DB::transaction(function () use ($p, $ctx, $approvalCode) {
            $intent = TopupIntent::query()
                ->where('merchant_id', $ctx->merchant->id)
                ->where('approval_code', $approvalCode)
                ->lockForUpdate()
                ->first();

            if (! $intent) {
                throw new PrepaidBusinessException(TicketingCode::ERROR_HOST_VALIDATION_FAILED, 'Approval code tidak dikenal');
            }

            // ⭐ IDEMPOTENSI: confirm ulang dengan kode yang sama tidak boleh
            //    mengkreditkan saldo dua kali — cukup kembalikan hasil lama.
            $existing = TopupTransaction::query()
                ->where('merchant_id', $ctx->merchant->id)
                ->where('approval_code', $approvalCode)
                ->first();

            if ($existing) {
                return $this->confirmPayload($existing, $intent);
            }

            if ($intent->status !== 'approved') {
                throw new PrepaidBusinessException(TicketingCode::ERROR_HOST_VALIDATION_FAILED, 'Approval code sudah dipakai');
            }
            if ($intent->expires_at?->isPast() === true) {
                $intent->forceFill(['status' => 'expired'])->save();

                throw new PrepaidBusinessException(TicketingCode::ERROR_HOST_VALIDATION_FAILED, 'Approval code kedaluwarsa');
            }

            $card = $intent->card_id ? Card::query()->find($intent->card_id) : null;
            if (! $card) {
                throw PrepaidBusinessException::cardNotFound();
            }
            $this->assertUsable($card);

            // ⭐⭐ VALIDASI ULANG `kode_gate` — gate yang diikat saat inquiry
            //    harus MASIH valid & aktif (D4: jangan pakai binding basi).
            $scope = $this->revalidateScope($intent, $ctx);

            $reffNo = (string) (self::field($p, 'reff_no') ?? '');
            $ledger = $this->ledger->credit(
                card: $card,
                amount: (int) $intent->amount,
                type: 'topup',
                reffNo: $reffNo !== '' ? $reffNo : null,
                terminalId: $ctx->terminal?->id,
                outletId: $ctx->outlet?->id,
                kodeGate: $scope->kodeGate,
                idempotencyKey: 'topup:'.$approvalCode,
                description: 'Topup balance gate '.$scope->kodeGate,
            );

            $tx = TopupTransaction::create([
                'merchant_id'     => $ctx->merchant->id,
                'topup_intent_id' => $intent->id,
                'card_id'         => $card->id,
                'approval_code'   => $approvalCode,
                'amount'          => (int) $intent->amount,
                'deduct_amount'   => (int) $intent->amount,
                'prev_balance'    => $ledger['prev'],
                'last_balance'    => $ledger['last'],
                'reff_no'         => $reffNo !== '' ? $reffNo : null,
                'terminal_id'     => $ctx->terminal?->id,
                'outlet_id'       => $ctx->outlet?->id,
                'payment_method'  => (string) (self::field($p, 'payment_method') ?? 'cash'),
                'payment_ref'     => $this->paymentRef($p),
                'idempotency_key' => 'topup:'.$approvalCode,
                'created_at'      => now(),
            ]);

            // ⭐⭐ WRITER PERTAMA `topup_amount_items` — 4 kolom terisi:
            //   `product_sector_id`, `kode_gate`, `amount`, `quota_after`.
            $this->writeAmountItem($tx, $scope, (int) $intent->amount);

            $intent->forceFill(['status' => 'confirmed'])->save();

            return $this->confirmPayload($tx, $intent);
        });
    }

    /**
     * Potong saldo (deduct) — dipakai untuk pencairan ride balance.
     *
     * @return array<string,string>  payload `DataDeductPrepaid`
     */
    public function deduct(array $p, PrepaidContext $ctx): array
    {
        $cardNumber = (string) (self::field($p, 'card_number') ?? '');
        $amount     = $this->toAmount(self::field($p, 'amount'));
        $reffNo     = (string) (self::field($p, 'reff_no') ?? '');

        if ($cardNumber === '') {
            throw new PrepaidBusinessException(TicketingCode::ERROR_INVALID_CARD, 'cardNumber wajib diisi');
        }
        if ($amount <= 0) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_DEDUCT_BALANCE, 'amount harus > 0');
        }

        $card = $this->findCard($ctx, $cardNumber);
        $this->assertUsable($card);

        $scope = $this->resolveScope($p, $ctx);

        // ⭐ idempotensi: reff_no yang sama tidak boleh memotong dua kali.
        //    Key diperiksa PERSIS sama dengan turunan `CardLedger`.
        $idempotencyKey = $reffNo !== '' ? 'deduct:'.$reffNo : null;
        if ($idempotencyKey) {
            $existing = \App\Models\CardTransaction::query()
                ->where('merchant_id', $ctx->merchant->id)
                ->where('idempotency_key', CardLedger::scopedIdempotencyKey($idempotencyKey, $scope->kodeGate))
                ->first();
            if ($existing) {
                return $this->deductPayload($card, $existing);
            }
        }

        $ledger = $this->ledger->debit(
            card: $card,
            amount: $amount,
            type: 'deduct',
            reffNo: $reffNo !== '' ? $reffNo : null,
            terminalId: $ctx->terminal?->id,
            outletId: $ctx->outlet?->id,
            kodeGate: $scope->kodeGate,
            idempotencyKey: $idempotencyKey,
            description: 'Deduct balance gate '.$scope->kodeGate,
        );

        return [
            'card_number'   => (string) $card->card_number,
            'deduct_amount' => (string) $amount,
            'last_balance'  => (string) $ledger['last'],
            'prev_balance'  => (string) $ledger['prev'],
            'reff_no'       => $reffNo,
        ];
    }

    /**
     * Refund — mengembalikan saldo ke kartu.
     *
     * @return array{amounts:list<int>}  payload `DataRefundPrepaid`
     */
    public function refund(array $p, PrepaidContext $ctx): array
    {
        $cardNumber = (string) (self::field($p, 'card_number') ?? '');
        $amount     = $this->toAmount(self::field($p, 'amount'));
        $reffNo     = (string) (self::field($p, 'reff_no') ?? '');

        if ($cardNumber === '') {
            throw new PrepaidBusinessException(TicketingCode::ERROR_INVALID_CARD, 'cardNumber wajib diisi');
        }
        if ($amount <= 0) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_REFUND_CARD, 'amount harus > 0');
        }

        $card = $this->findCard($ctx, $cardNumber);

        $scope = $this->resolveScope($p, $ctx);

        $idempotencyKey = $reffNo !== '' ? 'refund:'.$reffNo : null;
        if ($idempotencyKey) {
            $existing = \App\Models\CardTransaction::query()
                ->where('merchant_id', $ctx->merchant->id)
                ->where('idempotency_key', CardLedger::scopedIdempotencyKey($idempotencyKey, $scope->kodeGate))
                ->first();
            if ($existing) {
                return ['amounts' => [(int) $existing->amount]];
            }
        }

        $this->ledger->credit(
            card: $card,
            amount: $amount,
            type: 'refund',
            reffNo: $reffNo !== '' ? $reffNo : null,
            terminalId: $ctx->terminal?->id,
            outletId: $ctx->outlet?->id,
            kodeGate: $scope->kodeGate,
            idempotencyKey: $idempotencyKey,
            description: 'Refund balance gate '.$scope->kodeGate,
        );

        return ['amounts' => [$amount]];
    }

    // ── helper ───────────────────────────────────────────────────────────

    /**
     * ⭐ Resolusi gate untuk operasi top-up/deduct/refund.
     *
     * - `kode_gate` eksplisit ⇒ dipakai (divalidasi merchant + aktif).
     * - terminal 1 gate ⇒ gate itu.
     * - terminal >1 gate ⇒ **TOLAK** (O1: wajib pilih, jangan default).
     * - tanpa terminal & tanpa pilihan ⇒ **TOLAK** (D4).
     */
    private function resolveScope(array $p, PrepaidContext $ctx): GateScope
    {
        $explicit = $this->intField($p, 'kode_gate');

        return $this->scope->resolve(
            $explicit,
            (int) $ctx->merchant->id,
            $ctx->terminal?->id !== null ? (int) $ctx->terminal->id : null,
        );
    }

    /**
     * ⭐ Validasi ulang gate yang diikat saat inquiry.
     */
    private function revalidateScope(TopupIntent $intent, PrepaidContext $ctx): GateScope
    {
        $kodeGate = $intent->kode_gate !== null ? (int) $intent->kode_gate : 0;

        if ($kodeGate <= 0) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Top-up ini tidak terikat ke gate mana pun — tidak boleh dieksekusi'
            );
        }

        // ⭐ Gate harus MASIH dikenal & aktif untuk tenant ini.
        return $this->scope->forKodeGate((int) $ctx->merchant->id, $kodeGate);
    }

    /**
     * ⭐⭐ Writer pertama `topup_amount_items`.
     *
     * `quota_after` = snapshot **kuota master** (`product_sectors.quota_number`)
     * saat top-up — bukan counter ride (D1: kuota ride = turunan saldo/harga).
     */
    private function writeAmountItem(TopupTransaction $tx, GateScope $scope, int $amount): void
    {
        DB::table('topup_amount_items')->insert([
            'topup_transaction_id' => $tx->id,
            'product_sector_id'    => $scope->productSectorId,
            'kode_gate'            => $scope->kodeGate,
            'amount'               => $amount,
            'quota_after'          => $scope->quotaNumber,
        ]);
    }

    /**
     * Ambil field dari payload request.
     *
     * ⭐ Nama wire kanonik = `snake_case` (dari @SerializedName model Kotlin).
     *    Fallback `camelCase` dipakai untuk toleransi client lama.
     */
    private static function field(array $p, string $snake): mixed
    {
        if (array_key_exists($snake, $p)) {
            return $p[$snake];
        }
        $camel = lcfirst(str_replace(' ', '', ucwords(str_replace('_', ' ', $snake))));

        return $p[$camel] ?? null;
    }

    /**
     * Baca field integer (snake_case + fallback camelCase).
     */
    private function intField(array $p, string $snake): ?int
    {
        $raw = self::field($p, $snake);

        if ($raw === null || $raw === '') {
            return null;
        }

        return (int) $raw;
    }

    private function confirmPayload(TopupTransaction $tx, TopupIntent $intent): array
    {
        return [
            'approval_code' => (string) $tx->approval_code,
            'card_number'   => (string) ($tx->card?->card_number ?? $intent->card_number),
            'topup_amount'  => (string) $tx->deduct_amount,
            'last_balance'  => (string) $tx->last_balance,
            'prev_balance'  => (string) $tx->prev_balance,
            'reff_no'       => (string) ($tx->reff_no ?? ''),
            'kode_gate'     => (string) ($intent->kode_gate ?? ''),
        ];
    }

    private function deductPayload(Card $card, \App\Models\CardTransaction $tx): array
    {
        return [
            'card_number'   => (string) $card->card_number,
            'deduct_amount' => (string) $tx->amount,
            'last_balance'  => (string) $tx->last_balance,
            'prev_balance'  => (string) $tx->prev_balance,
            'reff_no'       => (string) ($tx->reff_no ?? ''),
        ];
    }

    private function findCard(PrepaidContext $ctx, string $cardNumber): Card
    {
        $card = Card::query()
            ->where('merchant_id', $ctx->merchant->id)
            ->where(function ($q) use ($cardNumber) {
                $q->where('card_number', $cardNumber)->orWhere('card_uid', $cardNumber);
            })
            ->first();

        if (! $card) {
            throw PrepaidBusinessException::cardNotFound();
        }

        return $card;
    }

    private function assertUsable(Card $card): void
    {
        if ((bool) $card->is_block) {
            throw PrepaidBusinessException::blocked();
        }
        if ($card->status !== null && $card->status !== 'active') {
            throw PrepaidBusinessException::invalidCard();
        }
        if ($card->card_expirity !== null && $card->card_expirity !== '') {
            $expiry = \Illuminate\Support\Carbon::parse($card->card_expirity);
            if ($expiry->isPast()) {
                throw PrepaidBusinessException::cardExpired();
            }
        }
    }

    private function newApprovalCode(): string
    {
        do {
            $code = 'AP'.strtoupper(Str::random(14));
        } while (TopupIntent::query()->where('approval_code', $code)->exists());

        return $code;
    }

    private function toAmount(mixed $raw): int
    {
        if ($raw === null || $raw === '') {
            return 0;
        }
        if (is_int($raw) || is_float($raw)) {
            return (int) $raw;
        }
        $s = trim((string) $raw);
        $s = str_replace(['.', ',', ' '], '', $s);

        return is_numeric($s) ? (int) $s : 0;
    }

    private function paymentRef(array $p): ?string
    {
        $ref = trim((string) (self::field($p, 'payment_ref') ?? ''));

        return $ref !== '' ? $ref : null;
    }
}
