<?php

namespace App\Http\Controllers\Api\Gate;

use App\Http\Controllers\Controller;
use App\Models\Terminal;
use App\Models\Ticket;
use App\Models\TicketUsage;
use App\Support\Gate\DolanResponse;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ Alur tiket QR di gerbang (device gate).
 *
 * Kontrak diambil dari decompile APK gate:
 *   POST dolan/v1/ticket/inquiry  body { ticket_no, terminal }
 *   POST dolan/v1/ticket/redeem   body { ticket_no, terminal }
 *   POST dolan/v1/ticket/exit     body { ticket_no, terminal }
 *
 * ⭐ Semua hasil bisnis dikembalikan HTTP 200 + `response.code`:
 *   200 OK · 404 Ticket Not Found · 601 Ticket Expired · 602 Ticket Already Used
 */
class TicketController extends Controller
{
    /** Validasi tiket tanpa memotong kuota. */
    public function inquiry(Request $request): JsonResponse
    {
        $data = $this->validateTicketRequest($request);
        if ($data instanceof JsonResponse) {
            return $data;
        }

        [$ticket, $terminal] = $data;

        $payload = $ticket->toDolanPayload();

        $this->logUsage($ticket, $terminal, 'inquiry', $request);

        // Server bersifat otoritatif; client juga memvalidasi ulang (belt & braces).
        if ($ticket->expired_at !== null && $ticket->expired_at->lt(now())) {
            return DolanResponse::business(DolanResponse::RC_TICKET_EXPIRED, 'Ticket Expired', $payload);
        }

        if ($ticket->redeemed_at !== null) {
            return DolanResponse::business(DolanResponse::RC_TICKET_ALREADY_USED, 'Ticket Already Used', $payload);
        }

        return DolanResponse::business(DolanResponse::RC_OK, 'OK', $payload);
    }

    /** ⭐ Redeem (potong kuota / tanda tiket terpakai) — ATOMIK. */
    public function redeem(Request $request): JsonResponse
    {
        $data = $this->validateTicketRequest($request);
        if ($data instanceof JsonResponse) {
            return $data;
        }

        [$ticket, $terminal] = $data;

        $payload = $ticket->toDolanPayload();

        if ($ticket->expired_at !== null && $ticket->expired_at->lt(now())) {
            $this->logUsage($ticket, $terminal, 'reject', $request);

            return DolanResponse::business(DolanResponse::RC_TICKET_EXPIRED, 'Ticket Expired', $payload);
        }

        // ⭐ Conditional UPDATE = row lock Postgres.
        // Hanya satu transaksi yang bisa mengubah redeemed_at dari NULL -> nilai.
        //(read-then-write akan race dan bisa redeemed dua kali.)
        $affected = DB::table('tickets')
            ->where('id', $ticket->id)
            ->whereNull('redeemed_at')
            ->update([
                'redeemed_at' => now(),
                'status'      => 'redeemed',
                'updated_at'  => now(),
            ]);

        if ($affected === 0) {
            //Tiket sudah dipakai (mungkin scan paralel).
            $this->logUsage($ticket->fresh(), $terminal, 'reject', $request);

            return DolanResponse::business(
                DolanResponse::RC_TICKET_ALREADY_USED,
                'Ticket Already Used',
                $ticket->fresh()->toDolanPayload()
            );
        }

        $ticket->refresh();
        $this->logUsage($ticket, $terminal, 'redeem', $request);

        return DolanResponse::business(DolanResponse::RC_OK, 'OK', $ticket->toDolanPayload());
    }

    /** Catat tiket keluar (idempoten). */
    public function exit(Request $request): JsonResponse
    {
        $data = $this->validateTicketRequest($request);
        if ($data instanceof JsonResponse) {
            return $data;
        }

        [$ticket, $terminal] = $data;

        DB::table('tickets')
            ->where('id', $ticket->id)
            ->whereNull('exited_at')
            ->update([
                'exited_at'  => now(),
                'status'     => DB::raw("CASE WHEN redeemed_at IS NOT NULL THEN 'exited' ELSE status END"),
                'updated_at' => now(),
            ]);

        $ticket->refresh();
        $this->logUsage($ticket, $terminal, 'exit', $request);

        return DolanResponse::business(DolanResponse::RC_OK, 'OK', $ticket->toDolanPayload());
    }

    /**
     * @return array{0: Ticket, 1: Terminal}|JsonResponse
     */
    private function validateTicketRequest(Request $request): array|JsonResponse
    {
        $ticketNo = $request->input('ticket_no');
        if (! is_string($ticketNo) || trim($ticketNo) === '') {
            return DolanResponse::business(DolanResponse::RC_GENERAL_ERROR, 'ticket_no required');
        }

        /** @var Terminal|null $terminal */
        $terminal = $request->attributes->get('gate_terminal');
        $merchantId = $terminal?->merchant_id;

        $ticket = Ticket::where('merchant_id', $merchantId)
            ->where('ticket_no', trim($ticketNo))
            ->first();

        if (! $ticket) {
            return DolanResponse::business(DolanResponse::RC_TICKET_NOT_FOUND, 'Ticket Not Found');
        }

        return [$ticket, $terminal];
    }

    private function logUsage(Ticket $ticket, ?Terminal $terminal, string $action, Request $request): void
    {
        TicketUsage::create([
            'merchant_id' => $ticket->merchant_id,
            'ticket_id'   => $ticket->id,
            'terminal_id' => $terminal?->id,
            'action'      => $action,
            'occurred_at' => now(),
            'raw_data'    => json_encode([
                'ticket_no' => $request->input('ticket_no'),
                'terminal'  => $request->input('terminal'),
                'ip'        => $request->ip(),
            ], JSON_UNESCAPED_UNICODE),
            'device_id'  => $request->header('X-Device-Id'),
        ]);
    }
}
