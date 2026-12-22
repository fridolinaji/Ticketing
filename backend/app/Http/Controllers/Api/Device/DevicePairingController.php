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
    ) {}

    public function pair(Request $request): JsonResponse
    {
        // ⭐⭐⭐ VALIDASI ⇒ 422 JSON, BUKAN 302 REDIRECT (fix 22 Des 2026).
        //
        // `$request->validate()` di luar try/catch `ValidationException`
        // ⇒ Laravel melempar exception yang di-render sebagai **HTTP 302**
        // redirect ke halaman HTML bila request tidak meminta JSON.
        //
        // Bukti (probe 22 Des 2026):
        // ```
        // POST /dolan/v1/device/pairing  body={}                    -> HTTP 302
        // POST /dolan/v1/device/pairing  body={} + Accept: application/json
        //                                                          -> HTTP 422 JSON
        // ```
        //
        // Device Retrofit TIDAK mengirim header `Accept: application/json`
        // ⇒ device menerima redirect, tidak bisa baca pesan errornya ⇒
        // operator cuma lihat "gagal" tanpa alasan.
        //
        // ⇒ Di sini dipaksa JSON: exception ditangkap, dikembalikan sebagai
        // 422 + body JSON yang bisa dibaca device.
        try {
            $data = $request->validate([
                'base_url' => ['nullable', 'string', 'max:255'],
                'kode_gate' => ['required', 'integer', 'min:1', 'max:100000'],
                // ⭐ 22 Des 2026: terima 6 digit (LAMA) ATAU 8 karakter (BARU).
                // `size:6` lama would've menolak kode 8 karakter.
                'code' => ['required', 'string', 'regex:/^(\d{6}|[A-Za-z0-9]{8})$/'],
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

        $kodeGate = (int) $data['kode_gate'];
        $code = (string) $data['code'];
        $sn = (string) $data['sn'];

        try {
            $result = $this->pairing->redeem($kodeGate, $code, $sn);
        } catch (DevicePairingException $e) {
            // ⭐ Error bisnis ⇒ HTTP 200 + response.code ≠ 200.
            $this->audit->log(
                CryptoAuditLogger::ACTION_PAIRING_FAILED,
                ['reason' => 'redeem_failed', 'sn' => $sn, 'terminal_code' => '', 'source' => 'device'],
                // Kode Gate dapat dipakai lintas merchant; kode salah tidak
                // mengidentifikasi tenant. Jangan tebak/atribusi ke merchant
                // pertama yang kebetulan memakai kode sama.
                null,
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
        //
        // ⭐⭐⭐ JEJAK DEVICE REPLACEMENT (fix 22 Des 2026): pairing dengan SN
        //   berbeda = perangkat BARU mengambil alih terminal yang sudah ada.
        //   Sah (kode pairing diterbitkan admin), tapi sebelumnya **tanpa
        //   jejak** ⇒ device lama tiba-tiba kehilangan akses tanpa alasan.
        //   Sekarang dicatat sebagai `reason=replaced_sn`.
        $snReplaced = (bool) ($result['sn_replaced'] ?? false);

        $this->audit->log(
            CryptoAuditLogger::ACTION_PAIRING_CONSUMED,
            [
                'reason' => $snReplaced ? 'replaced_sn' : 'redeem_ok',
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
