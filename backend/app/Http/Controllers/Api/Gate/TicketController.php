<?php

namespace App\Http\Controllers\Api\Gate;

use App\Http\Controllers\Controller;
use App\Models\Terminal;
use App\Models\Ticket;
use App\Models\TicketUsage;
use App\Services\Ticket\TicketGateService;
use App\Support\Gate\DolanResponse;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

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
    public function __construct(
        private readonly TicketGateService $gate,
    ) {
    }

    /** Validasi tiket tanpa memotong kuota. */
    public function inquiry(Request $request): JsonResponse
    {
        $data = $this->validateTicketRequest($request);
        if ($data instanceof JsonResponse) {
            return $data;
        }

        [$ticket, $terminal] = $data;

        $this->logUsage($ticket, $terminal, 'inquiry', $request);

        // ⭐ Aturan bisnisdelegasi ke `TicketGateService` (sumber kebenaran
        //   tunggal: device API, web app, dan sinkron antrean offline).
        $result = $this->gate->inquiry($ticket);

        return DolanResponse::business($result->code, $result->message, $result->payload);
    }

    /** ⭐ Redeem (potong kuota / tanda tiket terpakai) — ATOMIK. */
    public function redeem(Request $request): JsonResponse
    {
        $data = $this->validateTicketRequest($request);
        if ($data instanceof JsonResponse) {
            return $data;
        }

        [$ticket, $terminal] = $data;

        // ⭐ Redeem ATOMIK (conditional UPDATE) — sekarang di `TicketGateService`.
        $result = $this->gate->redeem($ticket);

        $this->logUsage($ticket, $terminal, $result->action, $request);

        return DolanResponse::business($result->code, $result->message, $result->payload);
    }

    /** Catat tiket keluar (idempoten). */
    public function exit(Request $request): JsonResponse
    {
        $data = $this->validateTicketRequest($request);
        if ($data instanceof JsonResponse) {
            return $data;
        }

        [$ticket, $terminal] = $data;

        $result = $this->gate->exit($ticket);

        $this->logUsage($ticket, $terminal, 'exit', $request);

        return DolanResponse::business($result->code, $result->message, $result->payload);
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
