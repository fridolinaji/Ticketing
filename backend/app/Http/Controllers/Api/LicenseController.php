<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Services\License\InvalidActivationCodeException;
use App\Services\License\LicenseMerchantMismatchException;
use App\Services\License\ManualCodeProvider;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

/**
 * ⭐ F5 — API lisensi (panel operasional bulanan).
 *
 * ⭐ Envelope respons (sama untuk semua endpoint):
 *   { "response": { "code": <int>, "message": "<string>" }, "data": <object|array> }
 * `response.code` = kode HTTP yang setara (200 / 401 / 403 / 404 / 422).
 *
 * ⭐ RBAC (fail-closed, dicek server-side):
 *  - `license.view`   → baca status / perangkat / event
 *  - `license.manage` → redeem kode, minta perpanjangan
 *  Hanya Super Admin (pemilik kedua permission) yang punya akses.
 *
 * ⭐ Endpoint lisensi SENGAJA TIDAK memakai middleware `license`
 *   (`EnsureLicenseIsActive`): ketika lisensi kedaluwarsa/terkunci, operator
 *   justru PERLU redeem kode baru untuk memulihkan lisensi. Kalau middleware
 *   itu dipasang, jalur pemulihan ikut terkunci — deadlock.
 */
class LicenseController extends Controller
{
    public function __construct(private readonly ManualCodeProvider $codes) {}

    /**
     * Redeem kode aktivasi manual.
     *
     * ⭐ Kode = "grant lisensi mandiri": payload bertanda tangan memuat
     * merchant_id, period, starts_at, not_after → lisensi dibuat/perbarui
     * dari kode, tanpa perlu sinkronisasi cloud.
     *
     * Body: { code (wajib), device_id (opsional), terminal_id, imei, hw_fingerprint }
     */
    public function activate(Request $request): JsonResponse
    {
        $validated = $request->validate([
            'code'           => ['required', 'string', 'max:4096'],
            'device_id'      => ['nullable', 'string', 'max:128'],
            'terminal_id'    => ['nullable', 'integer', 'exists:terminals,id'],
            'imei'           => ['nullable', 'string', 'max:64'],
            'hw_fingerprint' => ['nullable', 'string', 'max:255'],
        ]);

        $merchantId = (int) $request->user()->merchant_id;

        try {
            $result = $this->codes->redeem(
                code: $validated['code'],
                merchantId: $merchantId,
                deviceId: $validated['device_id'] ?? null,
                terminalId: $validated['terminal_id'] ?? null,
                imei: $validated['imei'] ?? null,
                hwFingerprint: $validated['hw_fingerprint'] ?? null,
            );
        } catch (InvalidActivationCodeException $e) {
            // ⭐ Kode ditolak → dicatat sebagai event (`activation_rejected`)
            //   supaya operator tahu penyebabnya (tamper / kunci tak dikenal).
            $this->codes->recordRejection($merchantId, $e->reason, $e->getMessage());

            return $this->error(422, $e->getMessage());
        } catch (LicenseMerchantMismatchException $e) {
            $this->codes->recordRejection($merchantId, 'merchant_mismatch', $e->getMessage());

            return $this->error(403, $e->getMessage());
        }

        $license = $result['license'];
        $activation = $result['activation'];

        return $this->ok([
            'license' => [
                'id'         => $license->id,
                'merchant_id' => $license->merchant_id,
                'period'     => $license->period,
                'starts_at'  => $license->starts_at?->toIso8601String(),
                'not_after'  => $license->not_after?->toIso8601String(),
                'status'     => $license->status?->value,
            ],
            'activation' => $activation === null ? null : [
                'id'         => $activation->id,
                'device_id'  => $activation->device_id,
                'activated_at' => $activation->activated_at?->toIso8601String(),
            ],
        ], 'Kode aktivasi berhasil diredeem.');
    }

    // ── Helper envelope ────────────────────────────────────

    private function ok(mixed $data, string $message = 'OK'): JsonResponse
    {
        return response()->json([
            'response' => ['code' => 200, 'message' => $message],
            'data'     => $data,
        ]);
    }

    private function error(int $code, string $message): JsonResponse
    {
        return response()->json([
            'response' => ['code' => $code, 'message' => $message],
            'data'     => null,
        ], $code);
    }
}
