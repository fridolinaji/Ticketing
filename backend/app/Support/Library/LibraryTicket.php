<?php

namespace App\Support\Library;

use App\Models\Card;
use App\Models\CardTransaction;
use App\Models\Terminal;

/**
 * ⭐ Builder payload `Ticket` — BENTUK PERSIS dari APK existing.
 *
 * Sumber: DEX `id.mdd.mifare_mdd_lib.model.Ticket` (Kotlin data class,
 * TANPA @SerializedName ⇒ Gson memakai nama properti apa adanya: camelCase).
 *
 * ⭐ Field `listGate` / `listDataTicketRedeemed` berisi `Gate{kodeGate:int,
 * quantity:int}` — ⭐ sisa kuota per wahana HIDUP DI KARTU, jadi server
 * hanya bisa melaporkan slot yang DIKELUARKAN server (mis. redeem offline
 * yang sudah disinkronkan), bukan authoritative.
 */
final class LibraryTicket
{
    /**
     * @param  list<array{kodeGate:int,quantity:int}>  $listGate
     * @param  list<array{kodeGate:int,quantity:int}>  $listRedeemed
     * @param  list<array<string,mixed>>  $historyCard
     * @return array<string,mixed>
     */
    public static function fromCard(
        Card $card,
        int $balance = 0,
        int $amount = 0,
        int $acak = 0,
        int $readerCode = 0,
        ?string $bankMid = null,
        ?string $bankTid = null,
        ?int $minBalance = 0,
        bool $cashOutOnly = false,
        array $listGate = [],
        array $listRedeemed = [],
        array $historyCard = [],
    ): array {
        return [
            'acak'                   => $acak,
            'amount'                 => $amount,
            'balance'                => $balance,
            'bankMid'                => $bankMid ?? '',
            'bankTid'                => $bankTid ?? '',
            'bankType'               => (int) ($card->bank_type ?? 0),
            'bankTypeStr'            => '',
            'benefitMember'          => '',
            'cardExpirity'           => (string) ($card->card_expirity ?? ''),
            'cardNumber'             => (string) ($card->card_number ?? ''),
            'cardType'               => (int) ($card->card_type ?? 0),
            'cardUid'                => (string) ($card->card_uid ?? ''),
            'cashOutOnly'            => $cashOutOnly,
            'deposit'                => (int) ($card->deposit_amount ?? 0),
            'historyCard'            => $historyCard,
            'isMember'               => $card->member_id !== null,
            'listDataTicketRedeemed' => $listRedeemed,
            'listGate'               => $listGate,
            'minBalance'             => $minBalance,
            'name'                   => '',
        ];
    }

    /**
     * Riwayat kartu — bentuk `DataCard` dari APK existing.
     *
     * @return array<string,mixed>
     */
    public static function historyItem(CardTransaction $tx): array
    {
        return [
            'amount'       => (int) $tx->amount,
            'card_number'  => (string) ($tx->card?->card_number ?? ''),
            'created_at'   => (string) ($tx->created_at?->toAtomString() ?? ''),
            'last_balance' => (int) $tx->last_balance,
            'prev_balance' => (int) $tx->prev_balance,
            'terminal_id'  => $tx->terminal_id,
            'trx_desc'     => (string) ($tx->history?->trx_desc ?? ''),
            'trx_type'     => (string) $tx->transaction_type,
        ];
    }

    /**
     * @return array<string,mixed>
     */
    public static function terminalOf(?Terminal $terminal): array
    {
        return [
            'terminal_id' => $terminal?->id,
            'name'        => (string) ($terminal?->name ?? ''),
        ];
    }
}
