<?php

namespace App\Http\Controllers\Api\Device;

use App\Exceptions\DevicePairingException;
use App\Http\Controllers\Controller;
use App\Services\Audit\CryptoAuditLogger;
use App\Services\Device\DevicePairingService;
use App\Support\Gate\DolanResponse;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Validation\ValidationException;

/**
 * ⭐⭐⭐ Endpoint CLAIM (P-A) — provisioning device tanpa kode gate.
 *
 * Plan: `docs/superpowers/plans/2026-12-22-sederhanakan-setup-provisioning-gate-loket.md`
 * Task 1.3.
 *
 * `POST /dolan/v1/device/claim`
 * body: `{ terminal_code: "GTE-01", code: "8char", sn: "ANDROID-..." }`
 *
 * ⭐ BEDA dari `/dolan/v1/device/pairing`:
 *   - device TIDAK perlu tahu `kode_gate` — server menentukannya dari
 *     mapping `gate_sectors` (fail-closed kalau ambigu).
 *   - endpoint LAMA (`pairing`) TETAP ADA untuk device lapangan.
 *
 * ⚠️ Kontrak claim: HTTP status NYATA (401/404/409) + body JSON berisi
 *   `response.code` & `response.message`. Beda dari `pairing` yang memakai
 *   HTTP 200 + `response.code` ≠ 200 (karena device lama cuma parse body
 *   saat HTTP 200).
 *
 * ⭐ Tidak lewat `device.auth` — device belum punya token saat provisioning.
 *    Dibatasi `throttle:claim` (5/menit per IP + terminal_code).
 *
 * ⭐ Validasi ⇒ 422 JSON, bukan 302 (pelajaran 22 Des 2026).
 */
class DeviceClaimController extends Controller
{
    public function __construct(
        private readonly DevicePairingService $pairing,
        private readonly CryptoAuditLogger $audit,
    ) {}

    public function claim(Request $request): JsonResponse
    {
        // ⭐⭐⭐ VALIDASI ⇒ 422 JSON, BUKAN 302 REDIRECT (pelajaran 22 Des 2026).
        //   Device Retrofit TIDAK mengirim header `Accept: application/json`
        //   ⇒ tanpa penanganan ini, device menerima redirect & tak bisa baca
        //   pesan errornya (operator cuma lihat "gagal" tanpa alasan).
        try {
            $data = $request->validate([
                'terminal_code' => ['required', 'string', 'max:50'],
                'code' => ['required', 'string', 'max:64'],
                'sn' => ['required', 'string', 'max:64'],
            ]);
        } catch (ValidationException $e) {
            return response()->json([
                'response' => [
                    'code' => 600,
                    'message' => $e->getMessage(),
                ],
                'errors' => $e->errors(),
            ], 422);
        }

        $terminalCode = (string) $data['terminal_code'];
        $code = (string) $data['code'];
        $sn = (string) $data['sn'];

        try {
            $result = $this->pairing->claim($terminalCode, $code, $sn);
        } catch (DevicePairingException $e) {
            // ⭐ Error bisnis ⇒ HTTP status NYATA (401/404/409) + body JSON.
            //   `pairingCode` = 600 → 401, 404 → 404, 409 → 409.
            $this->audit->log(
                CryptoAuditLogger::ACTION_PAIRING_FAILED,
                [
                    'reason' => 'claim_failed',
                    'sn' => $sn,
                    'terminal_code' => $terminalCode,
                    'source' => 'device',
                ],
                // ⭐ Kode pairing tidak selalu mengidentifikasi tenant ⇒ jangan
                //  ebak merchant pertama yang kebetulan memakai kode sama.
                null,
                null,
                'device',
                $request->ip(),
            );

            return response()->json([
                'response' => [
                    'code' => $e->pairingCode,
                    'message' => $e->getMessage(),
                ],
            ], $e->httpStatus());
        } catch (ValidationException $e) {
            return response()->json([
                'response' => [
                    'code' => 600,
                    'message' => $e->getMessage(),
                ],
                'errors' => $e->errors(),
            ], 422);
        }

        // ⭐ Jejak audit: claim BERHASIL. ⭐ Token & shared key TIDAK ikut
        //   ke metadata audit (whitelist juga menolak).
        $snReplaced = (bool) ($result['sn_replaced'] ?? false);

        $this->audit->log(
            CryptoAuditLogger::ACTION_PAIRING_CONSUMED,
            [
                'reason' => $snReplaced ? 'replaced_sn' : 'claim_ok',
                'sn' => $sn,
                'terminal_code' => (string) $result['terminal_code'],
                'source' => 'device',
            ],
            (int) ($result['merchant_id'] ?? 0) ?: null,
            null,
            'device',
            $request->ip(),
        );

        // ⭐⭐⭐ SN lama TIDAK boleh keluar ke device (info internal tenant)
        //   dan tidak ada di whitelist metadata audit.
        unset($result['merchant_id'], $result['sn_replaced'], $result['previous_sn']);

        return DolanResponse::make(DolanResponse::RC_OK, 'OK', $result);
    }
}
