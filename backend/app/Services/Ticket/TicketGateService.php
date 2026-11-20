<?php

namespace App\Services\Ticket;

use App\Models\Ticket;
use App\Support\Gate\DolanResponse;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ Hasil aturan tiket gerbang (dipakai web app, device API, dan sinkron offline).
 */
final class TicketGateResult
{
    public function __construct(
        public readonly int $code,
        public readonly string $message,
        public readonly ?array $payload,
        /** Aksi yang dicatat ke `ticket_usages`: inquiry · redeem · exit · reject */
        public readonly string $action,
    ) {
    }

    public function isOk(): bool
    {
        return $this->code === DolanResponse::RC_OK;
    }
}

/**
 * ⭐ Aturan tiket gerbang — **satu sumber kebenaran**.
 *
 * Dipakai oleh:
 *  1. `TicketController` (device API `/dolan/v1/ticket/*`) — tidak berubah perilakunya;
 *  2. `GateWebController` (web app PWA) — mendelegasikan ke device API;
 *  3. `SyncBatchService` (sinkron antrean offline F6.13) — redeem tiket offline.
 *
 * ⭐ Redeem memakai **conditional UPDATE** (`WHERE redeemed_at IS NULL`) ⇒
 *   Postgres mengunci baris ⇒ satu tiket tidak bisa terpakai dua kali walau
 *   scan paralel.
 */
class TicketGateService
{
    /** Validasi tiket tanpa memotong kuota. */
    public function inquiry(Ticket $ticket): TicketGateResult
    {
        $payload = $ticket->toDolanPayload();

        if ($this->isExpired($ticket)) {
            return new TicketGateResult(DolanResponse::RC_TICKET_EXPIRED, 'Ticket Expired', $payload, 'inquiry');
        }

        if ($ticket->redeemed_at !== null) {
            return new TicketGateResult(DolanResponse::RC_TICKET_ALREADY_USED, 'Ticket Already Used', $payload, 'inquiry');
        }

        return new TicketGateResult(DolanResponse::RC_OK, 'OK', $payload, 'inquiry');
    }

    /** Redeem (tandai tiket terpakai) — ATOMIK. */
    public function redeem(Ticket $ticket): TicketGateResult
    {
        $payload = $ticket->toDolanPayload();

        if ($this->isExpired($ticket)) {
            return new TicketGateResult(DolanResponse::RC_TICKET_EXPIRED, 'Ticket Expired', $payload, 'reject');
        }

        // ⭐ Conditional UPDATE = row lock Postgres.
        // Hanya satu transaksi yang bisa mengubah redeemed_at dari NULL -> nilai.
        $affected = DB::table('tickets')
            ->where('id', $ticket->id)
            ->whereNull('redeemed_at')
            ->update([
                'redeemed_at' => now(),
                'status'      => 'redeemed',
                'updated_at'  => now(),
            ]);

        if ($affected === 0) {
            // Tiket sudah dipakai (mungkin scan paralel, atau sinkron offline
            // dari tablet lain yang lebih dulu sampai).
            return new TicketGateResult(
                DolanResponse::RC_TICKET_ALREADY_USED,
                'Ticket Already Used',
                $ticket->fresh()->toDolanPayload(),
                'reject',
            );
        }

        $ticket->refresh();

        return new TicketGateResult(DolanResponse::RC_OK, 'OK', $ticket->toDolanPayload(), 'redeem');
    }

    /** Catat tiket keluar (idempoten). */
    public function exit(Ticket $ticket): TicketGateResult
    {
        DB::table('tickets')
            ->where('id', $ticket->id)
            ->whereNull('exited_at')
            ->update([
                'exited_at'  => now(),
                'status'     => DB::raw("CASE WHEN redeemed_at IS NOT NULL THEN 'exited' ELSE status END"),
                'updated_at' => now(),
            ]);

        $ticket->refresh();

        return new TicketGateResult(DolanResponse::RC_OK, 'OK', $ticket->toDolanPayload(), 'exit');
    }

    private function isExpired(Ticket $ticket): bool
    {
        return $ticket->expired_at !== null && $ticket->expired_at->lt(now());
    }
}
