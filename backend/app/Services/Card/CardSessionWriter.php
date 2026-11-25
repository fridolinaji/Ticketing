<?php

namespace App\Services\Card;

use App\Models\CardSession;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ F8.4 — Writer tabel `card_sessions`.
 *
 * ⭐ Tabel & report sudah ada; yang belum ada adalah **writer**-nya
 * (design doc §5.1 — "tabel & report sudah ada, writer-nya belum").
 *
 * ⭐ **Idempoten**: `card_sessions` punya `UNIQUE (merchant_id, session_id)`.
 *   Tablet yang sedang offline bisa mengirim ulang sesi yang sama saat
 *   sync ⇒ menulis ulang **TIDAK** boleh menduplikasi baris.
 *
 * ⭐ **Jangan** dipakai untuk menulis `card_transactions` — itu sudah
 *   ditangani `CardLedger` (satu transaksi: `card_transactions` +
 *   `card_balances` + `cards.balance_cached` + `card_histories`).
 *   Tabel `card_transactions` punya `UNIQUE (merchant_id, idempotency_key)`
 *   ⇒ insert kedua akan gagal.
 */
class CardSessionWriter
{
    /**
     * Tulis satu sesi kartu.
     *
     * @param int $merchantId     Tenant pemilik sesi.
     * @param int $cardId         Kartu yang dipakai.
     * @param string $sessionId    Idempotensi sesi (UNIQUE per merchant).
     * @param int $initialBalance Saldo saat sesi dibuka.
     * @param int $lastBalance    Saldo saat sesi ditutup.
     * @param int|null $terminalId Terminal tempat sesi terjadi (null = offline).
     * @param int|null $gateId     Gate tempat sesi terjadi (null = offline).
     * @param string|null $readerDate Tanggal dari reader (format device).
     * @param int|null $acak       Nonce anti-replay (dibuat otomatis bila null).
     */
    public function write(
        int $merchantId,
        int $cardId,
        string $sessionId,
        int $initialBalance,
        int $lastBalance,
        ?int $terminalId = null,
        ?int $gateId = null,
        ?string $readerDate = null,
        ?int $acak = null,
    ): CardSession {
        $existing = CardSession::query()
            ->where('merchant_id', $merchantId)
            ->where('session_id', $sessionId)
            ->first();

        if ($existing) {
            // ⭐ Sudah ada ⇒ kembalikan yang lama, jangan diduplikasi.
            return $existing;
        }

        $row = [
            'merchant_id'      => $merchantId,
            'card_id'          => $cardId,
            'terminal_id'      => $terminalId,
            'gate_id'          => $gateId,
            'session_id'       => $sessionId,
            'reader_date'      => $readerDate,
            'request_timestamp'=> now(),
            'initial_balance'  => $initialBalance,
            'last_balance'     => $lastBalance,
            'diff'             => $lastBalance - $initialBalance,
            'acak'             => $acak ?? random_int(1, PHP_INT_MAX),
            'synced_at'        => now(),
        ];

        // ⭐ `updateOrInsert` agar aman dari race saat 2 request bersamaan
        //   mengirim sesi yang sama (upsert pada UNIQUE key).
        DB::table('card_sessions')->updateOrInsert(
            [
                'merchant_id' => $merchantId,
                'session_id'  => $sessionId,
            ],
            $row,
        );

        return CardSession::query()
            ->where('merchant_id', $merchantId)
            ->where('session_id', $sessionId)
            ->firstOrFail();
    }
}
