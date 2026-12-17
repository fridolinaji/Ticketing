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
 * ⭐⭐⭐ Endpoint pairing device — provisioning gerbang sederhana (Opsi A).
 *
 * Plan: `Plan-Provisioning-Gerbang-Sederhana-2026-12-17.md` Fase 3.
 *
 * `POST /dolan/v1/device/pairing`
 * body: `{ kode_gate: int, code: "6digit", sn: "..." }`
 *
 * ⭐ **TIDAK** lewat `device.auth` — device belum punya token saat pairing.
 *    Justru itu sebabnya route ini dibatasi `throttle:pairing` (5/menit per IP):
 *    kode pairing cuma 6 digit ⇒ tanpa limiter, kodenya bisa ditebak.
 *
 * ⭐ Device HANYA mem-parse body bila HTTP 200 ⇒ error bisnis juga HTTP 200
 *    dengan `response.code` ≠ 200 (lihat `DolanResponse`).
 */
class DevicePairingController extends Controller
{
    public function __construct(
        private readonly DevicePairingService $pairing,
        private readonly CryptoAuditLogger $audit,
    ) {
    }

    public function pair(Request $request): JsonResponse
    {
        $data = $request->validate([
            'base_url'  => ['nullable', 'string', 'max:255'],
            'kode_gate' => ['required', 'integer', 'min:1', 'max:100000'],
            'code'      => ['required', 'string', 'size:6'],
            'sn'        => ['required', 'string', 'max:64'],
        ]);

        $kodeGate = (int) $data['kode_gate'];
        $code     = (string) $data['code'];
        $sn       = (string) $data['sn'];

        try {
            $result = $this->pairing->redeem($kodeGate, $code, $sn);
        } catch (DevicePairingException $e) {
            // ⭐ Error bisnis ⇒ HTTP 200 + response.code ≠ 200.
            $this->audit->log(
                CryptoAuditLogger::ACTION_PAIRING_FAILED,
                ['reason' => 'redeem_failed', 'sn' => $sn, 'terminal_code' => '', 'source' => 'device'],
                $this->merchantIdFor($kodeGate),
                null,
                'device',
                $request->ip(),
            );

            return DolanResponse::business($e->pairingCode, $e->getMessage());
        } catch (ValidationException $e) {
            return DolanResponse::business(600, $e->getMessage());
        }

        // ⭐ Jejak audit: pairing BERHASIL. ⭐ Token & shared key TIDAK ikut
        //   ke metadata audit (whitelist juga menolak).
        $this->audit->log(
            CryptoAuditLogger::ACTION_PAIRING_CONSUMED,
            [
                'reason'        => 'redeem_ok',
                'sn'            => $sn,
                'terminal_code' => (string) $result['terminal_code'],
                'source'        => 'device',
            ],
            (int) ($result['merchant_id'] ?? 0) ?: null,
            null,
            'device',
            $request->ip(),
        );

        // ⭐ Jangan kirim merchant_id ke device (info internal tenant).
        unset($result['merchant_id']);

        return DolanResponse::make(DolanResponse::RC_OK, 'OK', $result);
    }

    /**
     * ⭐ Tenant untuk jejak audit. Pairing code tidak pernah disimpan plaintext
     *   ⇒ tenant dicari dari mapping gate; kalau tidak ketemu, audit dilewati
     *   (kebijakan `CryptoAuditLogger`: merchant_id NOT NULL).
     */
    private function merchantIdFor(int $kodeGate): ?int
    {
        $row = \App\Models\ProductSector::query()
            ->where('kode_gate', $kodeGate)
            ->orderBy('id')
            ->value('merchant_id');

        return $row !== null ? (int) $row : null;
    }
}
