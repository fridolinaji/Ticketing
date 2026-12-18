<?php

namespace App\Services\Card;

use App\Exceptions\PrepaidBusinessException;
use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\CardSession;
use App\Models\CardTransaction;
use App\Services\Prepaid\CardLedger;
use App\Services\Prepaid\PrepaidContext;
use App\Support\Prepaid\TicketingCode;
use Carbon\Carbon;

/**
 * ⭐⭐ FASE 4 — Orchestrasi tap kartu di gerbang, **per-gate**.
 *
 * Plan induk: `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md`
 * §Fase 4 butir 1, 2, 3, 9.
 *
 * ⭐ **Perubahan kunci Fase 4** (sebelumnya scalar global):
 * ```
 * SEBELUM:  fee = gate_sectors.first()      saldo = card.currentBalance()  (agregat)
 * SESUDAH:  fee = GateScopeResolver         saldo = card_gate_balances[(card,kode_gate)]
 * ```
 *
 * Konsekuensinya (sengaja, sesuai D1/D3):
 *  - Otorisasi memakai **bucket gate**, bukan jumlah semua bucket.
 *    Uang di gate lain **tidak** bisa membiayai gate ini.
 *  - `feeForTerminal()` lama (ambil `->first()`) **dihapus** — satu terminal
 *    yang memetakan >1 gate itu **data rusak** ⇒ **tolak** (R2), bukan menebak.
 *  - Idempotency memakai **key turunan gate yang sama persis** dengan
 *    `CardLedger` ⇒ replay `reff_no` sama = 1 efek, tanpa session ke-2,
 *    dan **tanpa** izin buka palang kedua.
 */
class CardGateService
{
    /**
     * ⭐ Jendela anti-double-scan (detik).
     *
     * ⭐ Nilai 5 detik dipilih karena `CardReaderPoller` sudah menunggu kartu
     *   dicabut (`cardRemovalTimeoutMs = 2500L`) ⇒ kartu tertinggal tidak
     *   memicu tap ulang dari sisi device. Jendela server ini hanya menutup
     *   tap ganda yang SENGAJA (pelanggan tap 2x dalam 1 detik) tanpa
     *   menolak tap sah kedua (mis. pelanggan keluar-masuk wahana).
     */
    public const DOUBLE_SCAN_WINDOW_SEC = 5;

    public function __construct(
        private readonly CardLedger $ledger,
        private readonly CardSessionWriter $sessions,
        private readonly GateScopeResolver $scope,
    ) {}

    /**
     * ⭐ Tahap 1 — baca kartu + hitung fee. **TIDAK mengubah saldo.**
     *
     * @return array{
     *     card_id:int, card_uid:string, card_number:?string, kode_gate:int,
     *     balance_before:int, fee:int, balance_after:int, sufficient:bool,
     *     quota_remaining:?int
     * }
     */
    public function inquiry(array $p, PrepaidContext $ctx, int $terminalId): array
    {
        $card = $this->findCard($p, $ctx);
        $scope = $this->scope->forTerminal($terminalId, (int) $ctx->merchant->id);

        $balance = CardGateBalance::balanceOf((int) $card->id, $scope->kodeGate);

        return [
            'card_id'        => (int) $card->id,
            'card_uid'       => (string) $card->card_uid,
            'card_number'    => $card->card_number !== null ? (string) $card->card_number : null,
            'kode_gate'      => $scope->kodeGate,
            'balance_before' => $balance,
            'fee'            => $scope->fee,
            'balance_after'  => $balance - $scope->fee,
            'sufficient'     => $balance >= $scope->fee,
            'quota_remaining'=> $scope->remainingQuota($balance),
        ];
    }

    /**
     * ⭐ Tahap 2 — potong saldo **bucket gate**.
     *
     * ⚠️ Ini dipanggil **SETELAH** palang siap dibuka, dan **SEBELAH**
     *    perintah palang dikirim. Bila palang gagal ⇒ panggil [rollback].
     *
     * @return array{
     *     card_id:int, card_uid:string, kode_gate:int, balance_before:int,
     *     balance_after:int, fee:int, reff_no:string, session_id:string,
     *     quota_remaining:?int, may_open_barrier:bool
     * }
     */
    public function deduct(array $p, PrepaidContext $ctx, int $terminalId): array
    {
        $card = $this->findCard($p, $ctx);
        $scope = $this->scope->forTerminal($terminalId, (int) $ctx->merchant->id);

        $reffNo = trim((string) (self::field($p, 'reff_no') ?? ''));
        if ($reffNo === '') {
            $reffNo = 'GATE-'.now()->format('YmdHis').'-'.random_int(1000, 9999);
        }

        // ⭐ Idempotensi: reff_no sama ⇒ jangan potong dua kali.
        //    Kunci yang dipakai PERSIS sama dengan turunan `CardLedger`
        //    ⇒ pemeriksaan di sini dan ledger tidak bisa berbeda pendapat.
        $idempotencyKey = 'cardgate:'.$reffNo;
        $scopedKey = self::scopedIdempotencyKey($idempotencyKey, $scope->kodeGate);

        $existing = CardTransaction::query()
            ->where('merchant_id', $ctx->merchant->id)
            ->where('idempotency_key', $scopedKey)
            ->first();

        if ($existing) {
            // ⭐ REPLAY — transaksi sudah ada. Kembalikan hasil yang SAMA,
            //    TIDAK potong lagi, TIDAK tulis session ke-2, dan
            //    `may_open_barrier = false` ⇒ palang tidak dibuka dua kali.
            $last = (int) $existing->last_balance;

            return [
                'card_id'         => (int) $card->id,
                'card_uid'        => (string) $card->card_uid,
                'kode_gate'       => $scope->kodeGate,
                'balance_before'  => (int) $existing->prev_balance,
                'balance_after'   => $last,
                'fee'             => (int) $existing->amount,
                'reff_no'         => $reffNo,
                'session_id'      => $this->sessionIdFor($p, $reffNo),
                'quota_remaining' => $scope->remainingQuota($last),
                'may_open_barrier'=> false,
            ];
        }

        $balanceBefore = CardGateBalance::balanceOf((int) $card->id, $scope->kodeGate);

        if ($balanceBefore < $scope->fee) {
            // ⭐ 4099 — kode yang sama dengan vendor & device (patch T-7).
            throw PrepaidBusinessException::insufficientFund();
        }

        $sessionId = $this->sessionIdFor($p, $reffNo);

        // ⭐⭐ REPLAY BY SESSION (G2).
        //
        // `session_id` yang sama = sesi fisik yang sama (mis. device retry
        // dengan `reff_no` baru). Itu BUKAN tap ganda ⇒ perlakukan sebagai
        // replay: jangan potong lagi, jangan buka palang lagi, jangan 4116.
        //
        // Dicek SEBELUM guard double-scan supaya sesi yang sama tidak salah
        // dianggap double-scan.
        $existingSession = CardSession::query()
            ->where('merchant_id', (int) $ctx->merchant->id)
            ->where('session_id', $sessionId)
            ->first();

        if ($existingSession) {
            $lastTx = CardTransaction::query()
                ->where('card_id', (int) $card->id)
                ->where('kode_gate', $scope->kodeGate)
                ->where('transaction_type', 'deduct')
                ->orderByDesc('created_at')
                ->first();

            return [
                'card_id'         => (int) $card->id,
                'card_uid'        => (string) $card->card_uid,
                'kode_gate'       => $scope->kodeGate,
                'balance_before'  => (int) ($lastTx->prev_balance ?? $balanceBefore),
                'balance_after'   => (int) ($lastTx->last_balance ?? $balanceBefore),
                'fee'             => (int) $scope->fee,
                'reff_no'         => $reffNo,
                'session_id'      => $sessionId,
                'quota_remaining' => $scope->remainingQuota((int) ($lastTx->last_balance ?? $balanceBefore)),
                'may_open_barrier'=> false,
            ];
        }

        $result = $this->ledger->debit(
            card: $card,
            amount: $scope->fee,
            type: 'deduct',
            reffNo: $reffNo,
            terminalId: $terminalId,
            outletId: $ctx->outlet?->id,
            kodeGate: $scope->kodeGate,
            idempotencyKey: $idempotencyKey,
            deviceId: $ctx->terminal?->terminal_code,
            description: 'Deduct kartu di gate',
            // ⭐⭐⭐ GUARD ANTI-DOUBLE-SCAN — dieksekusi DI DALAM transaksi ledger
            //   (setelah bucket terkunci, sebelum transaksi ditulis) ⇒ ATOMIC.
            guard: fn (Card $locked, int $kodeGate, string $type) =>
                $this->assertNotDoubleScan($locked, $kodeGate, $type),
        );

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
            'card_id'         => (int) $card->id,
            'card_uid'        => (string) $card->card_uid,
            'kode_gate'       => $scope->kodeGate,
            'balance_before'  => $balanceBefore,
            'balance_after'   => $result['last'],
            'fee'             => $scope->fee,
            'reff_no'         => $reffNo,
            'session_id'      => $sessionId,
            'quota_remaining' => $scope->remainingQuota($result['last']),
            'may_open_barrier'=> true,
        ];
    }

    /**
     * ⭐ Tahap 3 — rollback: kembalikan saldo ke bucket gate yang sama.
     *
     * Dipanggil kalau palang GAGAL dibuka setelah deduct sukses.
     *
     * ⭐ **2 baris**: `deduct` (sudah ada) lalu `refund` (baris ini).
     *   Bukan 1 baris `void` — supaya rekonsiliasi dengan mutasi di kartu mudah.
     *
     * @return array{card_id:int, card_uid:string, kode_gate:int, refunded:int, balance_after:int, reff_no:string}
     */
    public function rollback(array $p, PrepaidContext $ctx, int $terminalId): array
    {
        $card = $this->findCard($p, $ctx);
        $scope = $this->scope->forTerminal($terminalId, (int) $ctx->merchant->id);

        $reffNo = trim((string) (self::field($p, 'reff_no') ?? ''));
        if ($reffNo === '') {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'reff_no wajib diisi untuk rollback'
            );
        }

        $deductKey = self::scopedIdempotencyKey('cardgate:'.$reffNo, $scope->kodeGate);
        $refundKey = self::scopedIdempotencyKey('cardgate-refund:'.$reffNo, $scope->kodeGate);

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
                'kode_gate'    => $scope->kodeGate,
                'refunded'     => (int) $existingRefund->amount,
                'balance_after'=> (int) $existingRefund->last_balance,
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
            kodeGate: $scope->kodeGate,
            idempotencyKey: 'cardgate-refund:'.$reffNo,
            deviceId: $ctx->terminal?->terminal_code,
            description: 'Refund kartu (palang gagal)',
        );

        return [
            'card_id'      => (int) $card->id,
            'card_uid'     => (string) $card->card_uid,
            'kode_gate'    => $scope->kodeGate,
            'refunded'     => (int) $deductTx->amount,
            'balance_after'=> $result['last'],
            'reff_no'      => $reffNo,
        ];
    }

    // ── helper ────────────────────────────────────────────────────────────

    /**
     * ⭐⭐⭐ GUARD ANTI-DOUBLE-SCAN (server-side).
     *
     * ⭐ Latar: pada arsitektur kartu-token-UID (K-C) kartu **tidak pernah
     *   ditulis** lagi ⇒ counter MIFARE yang dulu mencegah tap ganda sudah
     *   mati. Proteksi WAJIB pindah ke server (Hard Rule 11).
     *
     * ⭐ Aturan:
     *   - Hanya `deduct` yang diblokir. `refund` (rollback palang gagal)
     *     TIDAK boleh memblokir tap berikutnya.
     *   - `session_id` sama ⇒ sesi yang sama ⇒ REPLAY, bukan double-scan.
     *     (Replay ditangani idempotency `reff_no`; `session_id` yang sama
     *     tanpa `reff_no` sama diperlakukan sebagai replay juga.)
     *   - Selain itu, tap sebelumnya < 5 detik di kartu+gate yang sama ⇒
     *     DOUBLE-SCAN ⇒ tolak dengan kode 4116.
     *
     * ⭐ Dipanggil dari dalam transaksi `CardLedger::mutatePerGate()` —
     *   setelah baris `Card` & bucket terkunci (`lockForUpdate`) dan
     *   SEBELUM transaksi ditulis ⇒ check + write ATOMIC (bukan
     *   read-then-write yang race).
     *
     * @param Card    $locked    Baris `Card` yang sudah terkunci.
     * @param int     $kodeGate  Gate tujuan.
     * @param string  $type      Jenis mutasi ('deduct'/'topup'/'refund').
     */
    private function assertNotDoubleScan(
        Card $locked,
        int $kodeGate,
        string $type,
    ): void {
        // ⭐ Hanya 'deduct' — refund (rollback) tidak boleh diblokir.
        if ($type !== 'deduct') {
            return;
        }

        $last = CardTransaction::query()
            ->where('card_id', (int) $locked->id)
            ->where('kode_gate', $kodeGate)
            ->where('transaction_type', 'deduct')
            ->orderByDesc('created_at')
            ->first();

        if (! $last) {
            return; // ⭐ Belum pernah deduct di gate ini — sah.
        }

        // ⭐ Catatan: G1 (`reff_no` sama) & G2 (`session_id` sama) sudah
        //   tertangani SEBELUM guard dipanggil (idempotency key & cek
        //   session) ⇒ sampai ke titik ini, `reff_no` & `session_id` sudah
        //   pasti BERBEDA dari tap sebelumnya. Jadi apa yang tersisa di sini
        //   tepat satu kasus: TAP GANDA yang disengaja.

        $lastAt = Carbon::parse($last->created_at);

        if ($lastAt->diffInSeconds(now()) >= self::DOUBLE_SCAN_WINDOW_SEC) {
            return; // ⭐ Tap sah (≥ 5 detik) — boleh potong.
        }

        // ⭐⭐ Tap kedua dalam jendela waktu ⇒ DOUBLE-SCAN.
        throw PrepaidBusinessException::doubleScan(
            'Kartu baru saja dipakai di gerbang ini — tap kedua ditolak.'
        );
    }

    /**
     * ⭐ Turunan idempotency key per gate.
     *
     * ⚠️ WAJIB PERSIS sama dengan logika `CardLedger::mutatePerGate()`:
     * ```php
     * 'gate:'.$kodeGate.':'.hash('sha256', $idempotencyKey)
     * ```
     * Kalau dua sisi beda ⇒ pemeriksaan replay di service dan ledger
     * menghitung kunci yang sama → double deduct diam-diam.
     */
    public static function scopedIdempotencyKey(?string $idempotencyKey, int $kodeGate): ?string
    {
        if ($idempotencyKey === null) {
            return null;
        }

        return 'gate:'.$kodeGate.':'.hash('sha256', $idempotencyKey);
    }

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
