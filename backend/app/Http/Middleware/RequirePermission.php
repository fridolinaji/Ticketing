<?php

namespace App\Http\Middleware;

use Closure;
use Illuminate\Http\Request;
use Symfony\Component\HttpFoundation\Response;

/**
 * Membatasi akses route berdasarkan permission role.
 * Dipakai: ->middleware('permission:report.revenue')
 *
 * SuperAdmin (role `SuperAdmin`) selalu boleh — sesuai peran sistem.
 */
class RequirePermission
{
    public function handle(Request $request, Closure $next, string ...$codes): Response
    {
        $user = $request->user();
        if ($user === null) {
            return $request->expectsJson()
                ? response()->json(['response' => ['code' => 401, 'message' => 'Belum login'], 'data' => null], 401)
                : redirect()->route('login');
        }

        // ⭐ SuperAdmin dicek dari role EFEKTIF (FK + kode wire harus sepakat),
        //    bukan dari `role_name` mentah — supaya role_name yang sudah
        //    tidak sinkron dengan role_id tidak memberi akses liar.
        if ($user->isSuperAdmin()) {
            return $next($request);
        }

        foreach ($codes as $code) {
            if ($user->hasPermission($code)) {
                return $next($request);
            }
        }

        if ($request->expectsJson()) {
            return response()->json([
                'response' => ['code' => 403, 'message' => 'Akses ditolak: permission tidak cukup'],
                'data' => null,
            ], 403);
        }
        abort(403, 'Akses ditolak: permission tidak cukup');
    }
}
