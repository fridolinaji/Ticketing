<?php

namespace App\Support\Prepaid;

use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

/**
 * ⭐ Envelope respons prepaid/loket.
 *
 * SUMBER: decompile APK loket — `ApiStandardResponse`:
 *   { "data": <T>,
 *     "response": { "code": Int, "message": String, "host_timestamp": String,
 *                   "ip": String, "latency": Double },
 *     "errors": [ { "source": { "parameter": String }, "details": [] } ] }
 *
 * ⭐ ATURAN: client hanya mem-parse body bila HTTP == 200, jadi hasil bisnis
 *   (kartu tidak ditemukan / expired / dana kurang) WAJIB HTTP 200 dengan
 *   kode bisnis di `response.code`.
 *
 * ⭐ Tipe wire: Hampir semua field numerik diserialisasi sebagai **String**
 *   (amount, prev_balance, last_balance, deduct_amount) — PERSIS seperti
 *   model di APK. Pengecualian: `amounts` pada `DataTopupAmountList` dan
 *   `DataRefundPrepaid` bertipe `List<Integer>`.
 */
class PrepaidResponse
{
    public static function make(
        int $code = TicketingCode::NO_ERROR,
        ?string $message = null,
        mixed $data = null,
        ?Request $request = null,
        int $httpStatus = 200,
        array $errors = [],
    ): JsonResponse {
        $request ??= request();
        $started = (float) (defined('LARAVEL_START') ? LARAVEL_START : microtime(true));

        $payload = [
            'data'     => $data,
            'response' => [
                'code'           => $code,
                'message'        => $message ?? TicketingCode::message($code),
                'host_timestamp' => now()->format(config('gate.datetime_format', 'Y-m-d H:i:s')),
                'ip'             => (string) $request->ip(),
                'latency'        => (int) round((microtime(true) - $started) * 1000),
            ],
            'errors'   => $errors,
        ];

        return response()->json($payload, $httpStatus);
    }

    /** Hasil bisnis: HTTP 200 + kode enum TicketingCode. */
    public static function business(int $code, ?string $message = null, mixed $data = null): JsonResponse
    {
        return self::make($code, $message, $data);
    }

    /** Error validasi payload (bukan kondisi bisnis kartu). */
    public static function invalid(string $parameter, string $detail): JsonResponse
    {
        return self::make(
            TicketingCode::ERROR_UNKNOWN,
            $detail,
            null,
            null,
            200,
            [[ 'source' => ['parameter' => $parameter], 'details' => [$detail] ]]
        );
    }
}
