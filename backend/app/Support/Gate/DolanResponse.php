<?php

namespace App\Support\Gate;

use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

/**
 * ⭐ Envelope respons device gate — HARUS PERSIS dengan yang di-parse APK gate.
 *
 * Dari decompile `co.id.mdd.p18qlib.api.dolan.DolanResponse`:
 *   { "data": <T>, "details": String, "response": StandardResponse }
 * dan `StandardResponse`:
 *   { "code": int, "message": String, "host_timestamp": String, "ip": String, "latency": int }
 *
 * ⭐ PENTING: client hanya mem-parse body bila HTTP == 200.
 *   Jadi hasil bisnis (tiket expired / sudah dipakai / tidak ditemukan)
 *   HARUS dikembalikan dengan HTTP 200 + kode bisnis di `response.code`.
 */
class DolanResponse
{
    public const RC_OK                  = 200;
    public const RC_GENERAL_ERROR       = 600;
    public const RC_TICKET_EXPIRED      = 601;
    public const RC_TICKET_ALREADY_USED = 602;
    public const RC_TICKET_NOT_FOUND    = 404;
    public const RC_UNAUTHORIZED        = 401;

    public static function make(
        int $code = self::RC_OK,
        string $message = 'OK',
        mixed $data = null,
        ?Request $request = null,
        int $httpStatus = 200,
    ): JsonResponse {
        $request ??= request();
        $started = (float) (defined('LARAVEL_START') ? LARAVEL_START : microtime(true));

        $payload = [
            'data'    => $data,
            'details' => '',
            'response' => [
                'code'           => $code,
                'message'        => $message,
                'host_timestamp' => now()->format(config('gate.datetime_format', 'Y-m-d H:i:s')),
                'ip'             => (string) $request->ip(),
                'latency'        => (int) round((microtime(true) - $started) * 1000),
            ],
        ];

        return response()->json($payload, $httpStatus);
    }

    /** Error dengan HTTP 200 + kode bisnis (client parse body karena HTTP 200). */
    public static function business(int $code, string $message, mixed $data = null): JsonResponse
    {
        return self::make($code, $message, $data);
    }

    /** Error protokol (HTTP non-200) -> client set response.code = HTTP code. */
    public static function protocol(int $httpStatus, string $message): JsonResponse
    {
        return self::make($httpStatus, $message, null, null, $httpStatus);
    }
}
