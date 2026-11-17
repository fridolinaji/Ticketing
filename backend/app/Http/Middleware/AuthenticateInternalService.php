<?php

namespace App\Http\Middleware;

use Closure;
use Illuminate\Http\Request;
use Symfony\Component\HttpFoundation\Response;

/**
 * ⭐ Autentikasi service internal (crypto-service -> server ticketing).
 *
 * ⭐ Credential TIDAK boleh sama dengan credential device/user.
 *   - Header: `X-Internal-Token`
 *   - Sumber token: env `INTERNAL_SERVICE_TOKEN`
 *
 * ⭐ FAIL-CLOSED: kalau token belum dikonfigurasi, request DITOLAK (503),
 *   bukan diloloskan. Ini mencegah "k unintentionally open" di produksi.
 */
class AuthenticateInternalService
{
    public function handle(Request $request, Closure $next): Response
    {
        $expected = (string) config('services.internal.token', '');

        if ($expected === '') {
            return response()->json([
                'error'   => 'internal_service_not_configured',
                'message' => 'INTERNAL_SERVICE_TOKEN belum dikonfigurasi',
            ], Response::HTTP_SERVICE_UNAVAILABLE);
        }

        // ⭐ Token boleh dikirim sebagai `X-Internal-Token` (eksplisit) atau
        //   `Authorization: Bearer <token>` (standar RFC 6750).
        $provided = (string) ($request->header('X-Internal-Token') ?? '');

        if ($provided === '') {
            $authorization = (string) ($request->header('Authorization') ?? '');

            if (stripos($authorization, 'Bearer ') === 0) {
                $provided = trim(substr($authorization, 7));
            }
        }

        // ⭐ hash_equals: timing-safe perbandingan.
        if ($provided === '' || ! hash_equals($expected, $provided)) {
            return response()->json([
                'error'   => 'unauthorized',
                'message' => 'Token internal tidak valid',
            ], Response::HTTP_UNAUTHORIZED);
        }

        return $next($request);
    }
}
