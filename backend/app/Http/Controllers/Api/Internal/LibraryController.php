<?php

namespace App\Http\Controllers\Api\Internal;

use App\Exceptions\PrepaidBusinessException;
use App\Http\Controllers\Controller;
use App\Services\Library\LibraryCardService;
use App\Services\Library\LibraryContext;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

/**
 * ⭐ Surface internal `library/v1/*` — dipanggil oleh CRYPTO SERVICE.
 *
 * ⭐ CATATAN ARTEFAKTUR: crypto-service sudah mendekripsi body sebelum
 * meneruskannya ke sini. Jadi controller ini bekerja dengan JSON biasa.
 * Endpoint PUBLIK `/library/v1/*` (body terenkripsi) TIDAK ada di server
 * ticketing — hanya di crypto-service.
 *
 * ⭐ Bentuk respons mengikuti APK existing:
 *   · `TicketingResult { code, message, readerCode, ticket }`
 *   · `HistoryCardResponse { data, response }` (khusus audit-history)
 *
 * ⭐ Error bisnis = HTTP 200 + `code` (device hanya mem-parse saat 200).
 */
class LibraryController extends Controller
{
    public function __construct(private readonly LibraryCardService $service) {}

    public function cardInfo(Request $request): JsonResponse
    {
        return $this->handle($request, fn (array $p, LibraryContext $c) => $this->service->cardInfo($p, $c));
    }

    public function topupBalance(Request $request): JsonResponse
    {
        return $this->handle($request, fn (array $p, LibraryContext $c) => $this->service->topupBalance($p, $c));
    }

    public function topupTickets(Request $request): JsonResponse
    {
        return $this->handle($request, fn (array $p, LibraryContext $c) => $this->service->topupTickets($p, $c));
    }

    public function deductBalance(Request $request): JsonResponse
    {
        return $this->handle($request, fn (array $p, LibraryContext $c) => $this->service->deductBalance($p, $c));
    }

    public function voidBalance(Request $request): JsonResponse
    {
        return $this->handle($request, fn (array $p, LibraryContext $c) => $this->service->voidBalance($p, $c));
    }

    public function cardRefund(Request $request): JsonResponse
    {
        return $this->handle($request, fn (array $p, LibraryContext $c) => $this->service->cardRefund($p, $c));
    }

    public function redeemTicket(Request $request): JsonResponse
    {
        return $this->handle($request, fn (array $p, LibraryContext $c) => $this->service->redeemTicket($p, $c));
    }

    public function postPerso(Request $request): JsonResponse
    {
        return $this->handle($request, fn (array $p, LibraryContext $c) => $this->service->postPerso($p, $c));
    }

    /**
     * ⭐ Bentuknya beda: `HistoryCardResponse { data, response }`.
     */
    public function auditHistory(Request $request): JsonResponse
    {
        try {
            $payload = $this->payload($request);
            $ctx = LibraryContext::fromPayload($payload);
            $data = $this->service->auditHistory($payload, $ctx);

            return response()->json([
                'data'     => $data,
                'response' => $this->responseEnvelope(TicketingCode::NO_ERROR, 'OK', $request),
            ]);
        } catch (PrepaidBusinessException $e) {
            return response()->json([
                'data'     => [],
                'response' => $this->responseEnvelope($e->ticketingCode, $e->getMessage(), $request),
            ]);
        }
    }

    /**
     * @param  callable(array<string,mixed>, LibraryContext): array<string,mixed>  $callback
     */
    private function handle(Request $request, callable $callback): JsonResponse
    {
        try {
            $payload = $this->payload($request);
            $ctx = LibraryContext::fromPayload($payload);
            $ticket = $callback($payload, $ctx);

            return response()->json([
                'code'       => TicketingCode::NO_ERROR,
                'message'    => 'OK',
                'readerCode' => 0,
                'ticket'     => $ticket,
            ]);
        } catch (PrepaidBusinessException $e) {
            // ⭐ Error bisnis = HTTP 200 + code (device hanya parse saat 200).
            return response()->json([
                'code'       => $e->ticketingCode,
                'message'    => $e->getMessage(),
                'readerCode' => 0,
                'ticket'     => null,
            ]);
        }
    }

    /**
     * @return array<string,mixed>
     */
    private function payload(Request $request): array
    {
        $payload = $request->all();

        return is_array($payload) ? $payload : [];
    }

    /**
     * @return array<string,mixed>
     */
    private function responseEnvelope(int $code, string $message, Request $request): array
    {
        return [
            'code'           => $code,
            'message'        => $message,
            'host_timestamp' => (string) now()->toAtomString(),
            'ip'             => (string) $request->ip(),
            'latency'        => 0,
        ];
    }
}
