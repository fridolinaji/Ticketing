<?php

namespace App\Services\Library;

use App\Exceptions\PrepaidBusinessException;
use App\Models\Card;
use App\Models\CardTransaction;
use App\Models\CardGateBalance;
use App\Services\Prepaid\CardLedger;
use App\Support\Library\LibraryTicket;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ Logika bisnis surface `library/v1/*` (9 endpoint).
 *
 * ⭐ Kontrak & bentuk respons BERSAMA DARI APK EXISTING
 *    (DEX `id.mdd.mifare_mdd_lib.model.*`):
 *      · Request  : `SecureApiRequest { data }` → wire JSON `{"_": "<base64>"}`
 *      · Payload  : `BalanceRequest` (snake_case) untuk operasi saldo
 *      · Respons  : `TicketingResult { code, message, readerCode, ticket }`
 *      · Kartu    : `Ticket` (camelCase) — bentuknya persis ditiru di
 *                   `LibraryTicket`.
 *
 * ⭐ Surface ini dipanggil lewat CRYPTO SERVICE (layer plaintext di dalam),
 * jadi controller-nya bekerja dengan JSON biasa, bukan ciphertext.
 *
 * ⭐ Semua angka uang = INTEGER rupiah (TIDAK float).
 * ⭐ Semua mutasi saldo = ATOMIK (lockForUpdate di CardLedger).
 */
class LibraryCardService
{
    public function __construct(private readonly CardLedger $ledger) {}

    // ─────────────────────────────────────────────────────────────
    // 1. card-info
    // ─────────────────────────────────────────────────────────────

    /**
     * @param  array<string,mixed>  $payload
     * @return array<string,mixed>
     */
    public function cardInfo(array $payload, LibraryContext $ctx): array
    {
        $card = $this->findCard($payload, $ctx);

        return LibraryTicket::fromCard(
            card: $card,
            balance: $card->currentBalance(),
            acak: $this->acak($payload),
            bankMid: (string) ($ctx->merchant->code ?? ''),
            bankTid: $ctx->terminal ? (string) $ctx->terminal->id : '',
        );
    }

    // ─────────────────────────────────────────────────────────────
    // 2. topup-balance
    // ─────────────────────────────────────────────────────────────

    /**
     * @param  array<string,mixed>  $payload
     * @return array<string,mixed>
     */
    public function topupBalance(array $payload, LibraryContext $ctx): array
    {
        $card = $this->findCard($payload, $ctx);
        $amount = $this->amount($payload, 'amount');

        if ($amount <= 0) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_TOPUP_BALANCE, 'amount harus > 0');
        }

        $existing = $this->existingByIdempotency($payload, $card, 'topup');

        if ($existing !== null) {
            return $this->afterMutation($card, $payload, $ctx, $existing->last_balance, $amount);
        }

        $result = $this->ledger->credit(
            card: $card,
            amount: $amount,
            type: 'topup',
            reffNo: $this->string($payload, 'reff_no'),
            terminalId: $ctx->terminal?->id,
            outletId: $ctx->outlet?->id,
            acak: $this->acak($payload),
            idempotencyKey: $this->string($payload, 'idempotency_key'),
            deviceId: $this->string($payload, 'device_id'),
            description: 'Topup balance (library)',
        );

        return $this->afterMutation($card, $payload, $ctx, $result['last'], $amount);
    }

    // ─────────────────────────────────────────────────────────────
    // 3. topup-tickets  (top up kuota wahana)
    // ─────────────────────────────────────────────────────────────

    /**
     * ⭐ Server MENGIZINKAN + MENCATAT issuance. Penulisan kuota ke kartu
     *   dilakukan oleh CLIENT (device), karena slot kuota authoritative
     *   berada di kartu, bukan di server.
     *
     * @param  array<string,mixed>  $payload
     * @return array<string,mixed>
     */
    public function topupTickets(array $payload, LibraryContext $ctx): array
    {
        $card = $this->findCard($payload, $ctx);
        $kodeGate = $this->int($payload, 'kodeGate') ?? $this->int($payload, 'kode_gate');
        $quantity = $this->int($payload, 'quantity') ?? 0;

        if ($kodeGate === null || $kodeGate <= 0) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_TOPUP_TICKET, 'kodeGate wajib diisi');
        }

        if ($quantity <= 0) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_TOPUP_TICKET, 'quantity harus > 0');
        }

        // ⭐ Idempotensi per-gate: key yang disimpan ledger = key TURUNAN gate.
        $existing = $this->existingByIdempotency($payload, $card, 'topup', $kodeGate);

        if ($existing !== null) {
            return $this->afterMutation($card, $payload, $ctx, $existing->last_balance, (int) $existing->amount);
        }

        // ⭐ Nominal rupiah = harga per wahana x jumlah kuota.
        $unitPrice = $this->amount($payload, 'amount');
        $total = $unitPrice > 0 ? $unitPrice * $quantity : $this->amount($payload, 'total_amount');

        if ($total > 0) {
            $result = $this->ledger->credit(
                card: $card,
                amount: $total,
                type: 'topup',
                reffNo: $this->string($payload, 'reff_no'),
                terminalId: $ctx->terminal?->id,
                outletId: $ctx->outlet?->id,
                kodeGate: $kodeGate,
                acak: $this->acak($payload),
                idempotencyKey: $this->string($payload, 'idempotency_key'),
                deviceId: $this->string($payload, 'device_id'),
                description: 'Topup tiket wahana '.$kodeGate.' x'.$quantity,
            );
            $last = $result['last'];
        } else {
            // ⭐ Topup kuota tanpa nominal (mis. paket gratis) — tetap dicatat.
            //   ⚠️ Saldo = BUCKET GATE, bukan jumlah semua gate (butir 6).
            $last = CardGateBalance::balanceOf((int) $card->id, $kodeGate);
            $this->recordIssuance($card, $payload, $ctx, $kodeGate, $quantity, 0, $last);
        }

        return $this->afterMutation($card, $payload, $ctx, $last, $total);
    }

    // ─────────────────────────────────────────────────────────────
    // 4. deduct-balance
    // ─────────────────────────────────────────────────────────────

    /**
     * @param  array<string,mixed>  $payload
     * @return array<string,mixed>
     */
    public function deductBalance(array $payload, LibraryContext $ctx): array
    {
        $card = $this->findCard($payload, $ctx);
        $amount = $this->amount($payload, 'amount');

        if ($amount <= 0) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_DEDUCT_BALANCE, 'amount harus > 0');
        }

        $existing = $this->existingByIdempotency($payload, $card, 'deduct');

        if ($existing !== null) {
            return $this->afterMutation($card, $payload, $ctx, $existing->last_balance, $amount);
        }

        $result = $this->ledger->debit(
            card: $card,
            amount: $amount,
            type: 'deduct',
            reffNo: $this->string($payload, 'reff_no'),
            terminalId: $ctx->terminal?->id,
            outletId: $ctx->outlet?->id,
            acak: $this->acak($payload),
            idempotencyKey: $this->string($payload, 'idempotency_key'),
            deviceId: $this->string($payload, 'device_id'),
            description: 'Deduct balance (library)',
        );

        return $this->afterMutation($card, $payload, $ctx, $result['last'], $amount);
    }

    // ─────────────────────────────────────────────────────────────
    // 5. void-balance
    // ─────────────────────────────────────────────────────────────

    /**
     * ⭐ Void = batalkan topup sebelumnya. Amount dikembalikan PERSIS
     *   sebesar transaksi yang di-void (bukan dari request), supaya tidak
     *   bisa dipakai untuk menambahkan saldo fiktif.
     *
     * @param  array<string,mixed>  $payload
     * @return array<string,mixed>
     */
    public function voidBalance(array $payload, LibraryContext $ctx): array
    {
        $card = $this->findCard($payload, $ctx);
        $reffNo = $this->string($payload, 'reff_no');

        $original = null;

        if ($reffNo !== null) {
            $original = CardTransaction::query()
                ->where('merchant_id', $ctx->merchant->id)
                ->where('card_id', $card->id)
                ->where('reff_no', $reffNo)
                ->where('transaction_type', 'topup')
                ->latest('id')
                ->first();
        }

        if ($original === null) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_VOID_BALANCE, 'Transaksi topup untuk void tidak ditemukan');
        }

        $existingVoid = CardTransaction::query()
            ->where('merchant_id', $ctx->merchant->id)
            ->where('card_id', $card->id)
            ->where('transaction_type', 'void')
            ->where('reff_no', $reffNo)
            ->first();

        if ($existingVoid !== null) {
            // ⭐ Void idempoten — tidak boleh dobel balik.
            return $this->afterMutation($card, $payload, $ctx, (int) $existingVoid->last_balance, (int) $original->amount);
        }

        // ⭐ VOID = MEMBATALKAN topup => saldo KEMBALI (debit), bukan credit.
        //   (Credit akan menaikkan saldo — itu kebalikan dari arti void.)
        //
        // ⭐⭐ Void membatalkan TRANSAKSI ASAL ⇒ harus membalik bucket yang
        //   SAMA (`kode_gate` transaksi asal), bukan gate lain. Void tanpa
        //   scope = saldo masuk bucket salah (D1).
        $originGate = $original->kode_gate !== null ? (int) $original->kode_gate : null;

        $result = $this->ledger->debit(
            card: $card,
            amount: (int) $original->amount,
            type: 'void',
            reffNo: $reffNo,
            terminalId: $ctx->terminal?->id,
            outletId: $ctx->outlet?->id,
            kodeGate: $originGate,
            acak: $this->acak($payload),
            idempotencyKey: $this->string($payload, 'idempotency_key'),
            deviceId: $this->string($payload, 'device_id'),
            description: 'Void topup '.$reffNo,
        );

        return $this->afterMutation($card, $payload, $ctx, $result['last'], (int) $original->amount);
    }

    // ─────────────────────────────────────────────────────────────
    // 6. card-refund
    // ─────────────────────────────────────────────────────────────

    /**
     * @param  array<string,mixed>  $payload
     * @return array<string,mixed>
     */
    public function cardRefund(array $payload, LibraryContext $ctx): array
    {
        $card = $this->findCard($payload, $ctx);
        $amount = $this->amount($payload, 'amount');

        if ($amount <= 0) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_REFUND_CARD, 'amount harus > 0');
        }

        $existing = $this->existingByIdempotency($payload, $card, 'refund');

        if ($existing !== null) {
            return $this->afterMutation($card, $payload, $ctx, $existing->last_balance, $amount);
        }

        $result = $this->ledger->credit(
            card: $card,
            amount: $amount,
            type: 'refund',
            reffNo: $this->string($payload, 'reff_no'),
            terminalId: $ctx->terminal?->id,
            outletId: $ctx->outlet?->id,
            acak: $this->acak($payload),
            idempotencyKey: $this->string($payload, 'idempotency_key'),
            deviceId: $this->string($payload, 'device_id'),
            description: 'Refund card (library)',
        );

        return $this->afterMutation($card, $payload, $ctx, $result['last'], $amount);
    }

    // ─────────────────────────────────────────────────────────────
    // 7. redeem-ticket  (beli tiket wahana di loket)
    // ─────────────────────────────────────────────────────────────

    /**
     * ⭐ Dari APK existing: `CardRedeemTicketRequest`
     *   `{ acak, amount, auto_switch_balance, card_uid, kodeGate, terminal }`
     *   ⭐ `amount` bertipe String, `kodeGate` String, `card_uid` String.
     *
     * @param  array<string,mixed>  $payload
     * @return array<string,mixed>
     */
    public function redeemTicket(array $payload, LibraryContext $ctx): array
    {
        $card = $this->findCard($payload, $ctx);
        $kodeGate = $this->int($payload, 'kodeGate') ?? $this->int($payload, 'kode_gate');

        if ($kodeGate === null || $kodeGate <= 0) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_REDEEM_TICKET, 'kodeGate wajib diisi');
        }

        $amount = $this->amount($payload, 'amount');

        if ($amount <= 0) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_REDEEM_TICKET, 'amount harus > 0');
        }

        $existing = $this->existingByIdempotency($payload, $card, 'redeem', $kodeGate);

        if ($existing !== null) {
            return $this->afterMutation($card, $payload, $ctx, $existing->last_balance, $amount);
        }

        $result = $this->ledger->debit(
            card: $card,
            amount: $amount,
            type: 'redeem',
            reffNo: $this->string($payload, 'reff_no'),
            terminalId: $ctx->terminal?->id,
            outletId: $ctx->outlet?->id,
            kodeGate: $kodeGate,
            acak: $this->acak($payload),
            idempotencyKey: $this->string($payload, 'idempotency_key'),
            deviceId: $this->string($payload, 'device_id'),
            description: 'Redeem tiket wahana '.$kodeGate,
        );

        return $this->afterMutation($card, $payload, $ctx, $result['last'], $amount);
    }

    // ─────────────────────────────────────────────────────────────
    // 8. post-perso  (personalisasi / aktivasi kartu)
    // ─────────────────────────────────────────────────────────────

    /**
     * ⭐ Menulis profil kartu ke server (member, tipe, masa berlaku, deposit).
     *   Penulisan FISIK ke kartu dilakukan device (native), server hanya
     *   menjadi sumber kebenaran data personalisasi.
     *
     * @param  array<string,mixed>  $payload
     * @return array<string,mixed>
     */
    public function postPerso(array $payload, LibraryContext $ctx): array
    {
        $card = $this->findCard($payload, $ctx, allowCreate: true);

        $attrs = [];

        if (array_key_exists('member_id', $payload) && $payload['member_id'] !== null) {
            $attrs['member_id'] = (int) $payload['member_id'];
        }

        if (array_key_exists('card_type', $payload) && $payload['card_type'] !== null) {
            $attrs['card_type'] = (int) $payload['card_type'];
        }

        if (! empty($payload['card_expirity'])) {
            $attrs['card_expirity'] = (string) $payload['card_expirity'];
        }

        if (! empty($payload['ticket_expirity'])) {
            $attrs['ticket_expirity'] = (string) $payload['ticket_expirity'];
        }

        if (array_key_exists('deposit_amount', $payload) && $payload['deposit_amount'] !== null) {
            $attrs['deposit_amount'] = (int) $payload['deposit_amount'];
        }

        if (! empty($payload['name'])) {
            $attrs['name'] = (string) $payload['name'];
        }

        if (! empty($payload['reg_db'])) {
            $attrs['reg_db'] = (string) $payload['reg_db'];
        }

        if ($attrs !== []) {
            $card->forceFill($attrs)->save();
        }

        if (! $card->registered_at) {
            $card->forceFill(['registered_at' => now()])->save();
        }

        return LibraryTicket::fromCard(
            card: $card->fresh(),
            balance: $card->fresh()->currentBalance(),
            acak: $this->acak($payload),
            bankMid: (string) ($ctx->merchant->code ?? ''),
            bankTid: $ctx->terminal ? (string) $ctx->terminal->id : '',
        );
    }

    // ─────────────────────────────────────────────────────────────
    // 9. audit-history
    // ─────────────────────────────────────────────────────────────

    /**
     * ⭐ Bentuk respons = `HistoryCardResponse { data, response }`
     *   dengan item `DataCard`.
     *
     * @param  array<string,mixed>  $payload
     * @return list<array<string,mixed>>
     */
    public function auditHistory(array $payload, LibraryContext $ctx): array
    {
        $limit = $this->int($payload, 'limit') ?? 50;
        $limit = max(1, min($limit, 500));

        $query = CardTransaction::query()
            ->where('merchant_id', $ctx->merchant->id)
            ->with('card')
            ->latest('id');

        $cardNumber = $this->string($payload, 'card_number');
        $cardUid = $this->string($payload, 'card_uid');

        if ($cardNumber !== null || $cardUid !== null) {
            $query->whereHas('card', function ($q) use ($cardNumber, $cardUid) {
                if ($cardNumber !== null) {
                    $q->where('card_number', $cardNumber);
                }

                if ($cardUid !== null) {
                    $q->where('card_uid', $cardUid);
                }
            });
        }

        return $query->limit($limit)->get()
            ->map(fn (CardTransaction $tx) => LibraryTicket::historyItem($tx))
            ->all();
    }

    // ─────────────────────────────────────────────────────────────
    // helper
    // ─────────────────────────────────────────────────────────────

    /**
     * @param  array<string,mixed>  $payload
     */
    private function findCard(array $payload, LibraryContext $ctx, bool $allowCreate = false): Card
    {
        $cardUid = $this->string($payload, 'card_uid');
        $cardNumber = $this->string($payload, 'card_number');

        $card = null;

        if ($cardUid !== null) {
            $card = Card::query()
                ->where('merchant_id', $ctx->merchant->id)
                ->where('card_uid', $cardUid)
                ->first();
        }

        if (! $card && $cardNumber !== null) {
            $card = Card::query()
                ->where('merchant_id', $ctx->merchant->id)
                ->where('card_number', $cardNumber)
                ->first();
        }

        if (! $card && $allowCreate && $cardUid !== null) {
            // ⭐ Aktivasi kartu: kartu belum terdaftar di server.
            $card = Card::create([
                'merchant_id'  => $ctx->merchant->id,
                'card_uid'     => $cardUid,
                'card_number'  => $cardNumber,
                'status'       => 'active',
                'is_block'     => false,
                'balance_cached'=> 0,
            ]);
        }

        if (! $card) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_CARD_NOT_FOUND, 'Kartu tidak ditemukan');
        }

        if ($card->is_block) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_INVALID_CARD, 'Kartu diblokir');
        }

        return $card;
    }

    /**
     * @param  array<string,mixed>  $payload
     * @return array<string,mixed>
     */
    private function afterMutation(Card $card, array $payload, LibraryContext $ctx, int $balance, int $amount): array
    {
        $card->refresh();

        // ⭐ F6.8 — jejak audit mutasi kartu. Semua jalur mutasi (topup/deduct/
        //   refund/redeem/void/postPerso) lewat fungsi ini → 1 titik audit.
        //   Yang dicatat: id kartu internal + saldo akhir — BUKAN nomor kartu
        //   dan BUKAN data kartu sensitif.
        app(\App\Services\Audit\CryptoAuditLogger::class)->log(
            \App\Services\Audit\CryptoAuditLogger::ACTION_CARD_OPERATION,
            [
                'source'  => 'library',
                'state'   => 'SUCCESS',
                'card_id' => (int) $card->id,
                'count'   => 1,
            ],
            merchantId: (int) $ctx->merchant->id,
            actorType: 'device',
        );

        return LibraryTicket::fromCard(
            card: $card,
            balance: $balance,
            amount: $amount,
            acak: $this->acak($payload),
            bankMid: (string) ($ctx->merchant->code ?? ''),
            bankTid: $ctx->terminal ? (string) $ctx->terminal->id : '',
        );
    }

    /**
     * @param  array<string,mixed>  $payload
     */
    private function existingByIdempotency(array $payload, Card $card, string $type, ?int $kodeGate = null): ?CardTransaction
    {
        $key = $this->string($payload, 'idempotency_key');

        if ($key === null) {
            return null;
        }

        // ⭐ Key yang disimpan `CardLedger` untuk jalur per-gate = key
        //   TURUNAN gate. Pencarian HARUS memakai format yang sama,
        //   kalau tidak replay tidak terdeteksi (butir 2 Fase 4).
        $storedKey = $kodeGate !== null
            ? CardLedger::scopedIdempotencyKey($key, $kodeGate)
            : $key;

        return CardTransaction::query()
            ->where('card_id', $card->id)
            ->where('transaction_type', $type)
            ->whereIn('idempotency_key', $kodeGate !== null ? [$storedKey, $key] : [$key])
            ->latest('id')
            ->first();
    }

    /**
     * @param  array<string,mixed>  $payload
     */
    private function recordIssuance(
        Card $card,
        array $payload,
        LibraryContext $ctx,
        int $kodeGate,
        int $quantity,
        int $amount,
        int $balance,
    ): void {
        DB::table('card_transactions')->insert([
            'merchant_id'      => $ctx->merchant->id,
            'card_id'          => $card->id,
            'terminal_id'      => $ctx->terminal?->id,
            'outlet_id'        => $ctx->outlet?->id,
            'transaction_type' => 'topup',
            'kode_gate'        => $kodeGate,
            'amount'           => $amount,
            'prev_balance'     => $balance,
            'last_balance'     => $balance,
            'diff'             => 0,
            'reff_no'          => $this->string($payload, 'reff_no'),
            'acak'             => $this->acak($payload),
            // ⭐ Key TURUNAN gate — sama seperti yang disimpan `CardLedger`,
            //   supaya pemeriksaan idempotensi tidak meleset (butir 2 Fase 4).
            'idempotency_key'  => CardLedger::scopedIdempotencyKey(
                $this->string($payload, 'idempotency_key'),
                $kodeGate
            ),
            'device_id'        => $this->string($payload, 'device_id'),
            'created_at'       => now(),
        ]);
    }

    /**
     * @param  array<string,mixed>  $payload
     */
    private function amount(array $payload, string $key): int
    {
        $raw = $payload[$key] ?? null;

        if ($raw === null || $raw === '') {
            return 0;
        }

        if (is_int($raw)) {
            return $raw;
        }

        if (! is_numeric($raw)) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_UNKNOWN, $key.' harus angka');
        }

        // ⭐ Angka desimal TIDAK diterima untuk uang (harus rupiah bulat).
        $value = (float) $raw;

        if (abs($value - round($value)) > 0.000001) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_UNKNOWN, $key.' harus bilangan bulat (rupiah)');
        }

        return (int) round($value);
    }

    /**
     * @param  array<string,mixed>  $payload
     */
    private function acak(array $payload): int
    {
        return $this->int($payload, 'acak') ?? 0;
    }

    /**
     * @param  array<string,mixed>  $payload
     */
    private function int(array $payload, string $key): ?int
    {
        $raw = $payload[$key] ?? null;

        if ($raw === null || $raw === '' || ! is_numeric($raw)) {
            return null;
        }

        return (int) $raw;
    }

    /**
     * @param  array<string,mixed>  $payload
     */
    private function string(array $payload, string $key): ?string
    {
        $raw = $payload[$key] ?? null;

        if ($raw === null) {
            return null;
        }

        $value = is_scalar($raw) ? (string) $raw : '';
        $value = trim($value);

        return $value === '' ? null : $value;
    }
}
