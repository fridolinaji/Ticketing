<?php

namespace App\Http\Controllers\Api\Gate;

use App\Http\Controllers\Controller;
use App\Models\Terminal;
use App\Services\Audit\CryptoAuditLogger;
use App\Support\Gate\DolanResponse;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

/**
 * ⭐⭐⭐ JEJAK AUDIT PALANG GATE (P3.4 — 28 Des 2026).
 *
 * Device gate membuka palang **karena perintah server** (deduct sukses).
 * Tapi ada 2 kasus yang TIDAK punya jejak di server:
 *   1. **Buka manual** oleh operator (mis. pelanggan minta bantuan /
 *      kartu bermasalah) ⇒ palang terbuka **tanpa** potong saldo.
 *   2. **Tes palang** oleh teknisi ⇒ palang buka-tutup tanpa transaksi.
 *
 * Dua-duanya harus **tercatat di server** ⇒ supaya bisa diaudit (siapa,
 * gerbang mana, jam berapa, berhasil atau tidak).
 *
 * ⭐ Endpoint ini **TIDAK** memberi izin apa pun — hanya mencatat.
 *   Izin buka palang tetap datang dari `dolan/v1/card/deduct`
 *   (`may_open_barrier`). Endpoint ini tidak bisa dipakai membuka palang.
 *
 * ⭐ Prefix `dolan/v1` ⇒ envelope `DolanResponse` (HTTP 200 untuk sukses).
 *   Middleware `device.auth` ⇒ merchant & terminal dari **kredensial
 *   device**, bukan dari payload (anti cross-tenant).
 */
class GateBarrierController extends Controller
{
    public function __construct(private readonly CryptoAuditLogger $audit) {}

    /** Buka manual oleh operator. */
    public const ACTION_MANUAL_OPEN = 'gate.barrier.manual_open';

    /** Tes palang oleh teknisi (buka-tutup, tanpa transaksi). */
    public const ACTION_TEST = 'gate.barrier.test';

    /**
     * ⭐ Catat peristiwa palang.
     *
     * Body: `{ "terminal": "...", "event": "manual_open"|"test", "ok": bool }`
     *
     * - `event` di luar whitelist ⇒ **ditolak** (400 ⇒ HTTP 401? tidak:
     *   protokol ⇒ HTTP 200 + kode bisnis 600, supaya device tahu).
     * - `terminal` **diabaikan** — terminal asli dari kredensial device.
     */
    public function event(Request $request): JsonResponse
    {
        /** @var Terminal|null $terminal */
        $terminal = $request->attributes->get('gate_terminal');
        if (! $terminal instanceof Terminal || ! $terminal->active) {
            return DolanResponse::protocol(401, 'Unknown or inactive terminal');
        }

        $event = (string) $request->input('event', '');
        if (! in_array($event, [self::ACTION_MANUAL_OPEN, self::ACTION_TEST], true)) {
            return DolanResponse::business(
                DolanResponse::RC_GENERAL_ERROR,
                'Jenis peristiwa palang tidak dikenal.',
            );
        }

        $ok = (bool) $request->input('ok', false);
        $merchant = $terminal->merchant()->first();

        $this->audit->log(
            $event,
            [
                'state' => $ok ? 'SUCCESS' : 'FAILED',
                'reason' => 'barrier_event',
                'terminal_code' => (string) $terminal->terminal_code,
                'sn' => (string) ($request->attributes->get('gate_credential')?->sn ?? ''),
                'source' => 'device_gate',
            ],
            merchantId: $merchant ? (int) $merchant->id : null,
            actorType: 'device',
            ip: $request->ip(),
            entityType: 'gate',
        );

        return DolanResponse::business(DolanResponse::RC_OK, 'OK', [
            'recorded' => true,
            'event' => $event,
        ]);
    }
}
