<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\License;
use App\Models\LicenseActivation;
use App\Models\LicenseEvent;
use App\Services\License\CloudLicenseProvider;
use App\Services\License\InvalidActivationCodeException;
use App\Services\License\LicenseEventWriter;
use App\Services\License\LicenseGuard;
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
    /** Batas default jumlah event yang dikembalikan. */
    private const EVENTS_DEFAULT_LIMIT = 50;

    /** Batas maksimum jumlah event yang dikembalikan. */
    private const EVENTS_MAX_LIMIT = 200;

    /**
     * ⭐ Header pembawa `device_secret` untuk heartbeat perangkat.
     *
     * Header (bukan body) karena body request bisa ikut ter-log oleh
     * proxy/APM/access-log — secret tidak boleh bocor ke sana.
     */
    private const DEVICE_TOKEN_HEADER = 'X-License-Device-Token';

    public function __construct(
        private readonly ManualCodeProvider $codes,
        private readonly LicenseEventWriter $events,
        private readonly LicenseGuard $guard,
        private readonly CloudLicenseProvider $cloud,
    ) {}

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
                'id'          => $license->id,
                'merchant_id' => $license->merchant_id,
                'period'      => $license->period,
                'starts_at'   => $license->starts_at?->toIso8601String(),
                'not_after'   => $license->not_after?->toIso8601String(),
                'status'      => $license->status?->value,
            ],
            'activation' => $activation === null ? null : [
                'id'           => $activation->id,
                'device_id'    => $activation->device_id,
                'activated_at' => $activation->activated_at?->toIso8601String(),
                // ⭐ `device_secret` dikembalikan HANYA di sini (saat aktivasi).
                //   Secret ini = bearer token heartbeat — tanpa dikembalikan ke
                //   perangkat, perangkat tidak akan bisa melapor heartbeat.
                //   ⚠️ Jangan pernah ditampilkan lagi di endpoint lain
                //   (status / activations / events) — hanya di respons aktivasi.
                'device_secret' => $activation->device_secret,
            ],
        ], 'Kode aktivasi berhasil diredeem.');
    }

    /**
     * Status lisensi tenant.
     *
     * ⭐ `status` & `remaining_days` dihitung oleh `LicenseGuard` — SATU-SATUNYA
     * sumber kebenaran status lisensi (status tersimpan bisa `locked`, sisanya
     * diturunkan dari tanggal kedaluwarsa).
     */
    public function status(Request $request): JsonResponse
    {
        $license = $this->currentLicense($request);

        if ($license === null) {
            return $this->error(404, 'Lisensi tidak ditemukan untuk tenant ini.');
        }

        $status = $this->guard->status($license);

        return $this->ok([
            'status'            => $status->value,
            'label'             => $status->label(),
            'period'            => $license->period,
            'starts_at'         => $license->starts_at?->toIso8601String(),
            'not_after'         => $license->not_after?->toIso8601String(),
            'remaining_days'    => $this->guard->remainingDays($license),
            'activations_count' => $license->activations()->count(),
            'issued_at'         => $license->issued_at?->toIso8601String(),
        ]);
    }

    /**
     * Daftar perangkat yang teraktivasi pada lisensi tenant.
     */
    public function activations(Request $request): JsonResponse
    {
        $license = $this->currentLicense($request);

        if ($license === null) {
            return $this->ok([]);
        }

        $rows = LicenseActivation::where('license_id', $license->id)
            ->orderBy('id')
            ->get()
            ->map(fn (LicenseActivation $a) => [
                'id'            => $a->id,
                'device_id'     => $a->device_id,
                'terminal_id'   => $a->terminal_id,
                'imei'          => $a->imei,
                'hw_fingerprint' => $a->hw_fingerprint,
                'activated_at'  => $a->activated_at?->toIso8601String(),
                'last_seen_at'  => $a->last_seen_at?->toIso8601String(),
                'revoked_at'    => $a->revoked_at?->toIso8601String(),
            ])
            ->all();

        return $this->ok($rows);
    }

    /**
     * Riwayat event lisensi (terbaru lebih dulu), dibatasi `limit`.
     */
    public function events(Request $request): JsonResponse
    {
        $limit = (int) $request->query('limit', self::EVENTS_DEFAULT_LIMIT);
        $limit = max(1, min($limit, self::EVENTS_MAX_LIMIT));

        $merchantId = (int) $request->user()->merchant_id;

        $rows = LicenseEvent::where('merchant_id', $merchantId)
            // ⭐ Terakhir lebih dulu; `id` sebagai pemutus seri karena
            //   beberapa event bisa punya `created_at` yang sama (detik sama).
            ->orderByDesc('created_at')
            ->orderByDesc('id')
            ->limit($limit)
            ->get()
            ->map(fn (LicenseEvent $e) => [
                'id'         => $e->id,
                'license_id' => $e->license_id,
                'event_type' => $e->event_type,
                'source'     => $e->source,
                'detail'     => $e->detail,
                'created_at' => $e->created_at?->toIso8601String(),
            ])
            ->all();

        return $this->ok($rows);
    }

    /**
     * Permintaan perpanjangan lisensi.
     *
     * ⭐ Yang direkam hanya PERMINTAAN — penerbitan tetap di sisi vendor
     * (kode baruissued dari mesin penerbit, bukan dari server klien).
     */
    public function renewRequest(Request $request): JsonResponse
    {
        $merchantId = (int) $request->user()->merchant_id;
        $license = $this->currentLicense($request);

        $this->events->record(
            licenseId: $license?->id,
            merchantId: $merchantId,
            eventType: 'renewal_requested',
            source: 'agent',
            detail: array_filter([
                'period'    => $license?->period,
                'requested_by' => $request->user()->username,
            ], fn ($v) => $v !== null),
        );

        return $this->ok([
            'requested_at' => now()->toIso8601String(),
            'period'       => $license?->period,
        ], 'Permintaan perpanjangan tercatat.');
    }

    /**
     * Heartbeat perangkat.
     *
     * ⭐ AUTH (keputusan desain):
     *   Endpoint ini dipakai BRIDGE NATIVE — bukan user admin. Bridge tidak
     *   punya cookie sesi dan tidak bisa membawa token CSRF, jadi endpoint ini
     *   TIDAK memakai middleware `auth`/session, melainkan otentikasi lewat
     *   `device_secret` (bearer token per perangkat, 32 byte acak).
     *
     *   ⭐ Secret dikirim lewat HEADER `X-License-Device-Token` (utama) atau
     *   body `device_secret` (fallback untuk klien sederhana). Alasannya:
     *   header tidak pernah masuk body request yang bisa ikut ter-log oleh
     *   proxy/APM/access-log, sedangkan `device_id` (bukan rahasia) tetap
     *   dikirim di body supaya bridge tetap sederhana.
     *
     * ⭐ Perbandingan secret memakai `hash_equals` (timing-safe) supaya
     *   secret tidak bisa ditebak lewat selisih waktu respons.
     *
     * ⭐ Endpoint ini TIDAK memakai middleware `license`: heartbeat adalah
     *   laporan perangkat masih hidup — harus tetap diterima walau lisensi
     *   kedaluwarsa, justru di saat itu diagnosesnya paling dibutuhkan.
     */
    public function heartbeat(Request $request): JsonResponse
    {
        $validated = $request->validate([
            'device_id'     => ['required', 'string', 'max:128'],
            'device_secret' => ['nullable', 'string', 'max:255'],
        ]);

        $secret = (string) ($request->header(self::DEVICE_TOKEN_HEADER) ?? '');
        if ($secret === '') {
            $secret = (string) ($validated['device_secret'] ?? '');
        }

        if ($secret === '') {
            return $this->error(422, 'Device secret wajib diisi (header '.self::DEVICE_TOKEN_HEADER.' atau body device_secret).');
        }

        $deviceId = $validated['device_id'];

        // ⭐-device_id TIDAK unik lintas tenant (UNIQUE-nya per lisensi),
        //   jadi kandidat dicari lebih dulu, lalu dicocokkan dengan secret.
        $candidates = LicenseActivation::where('device_id', $deviceId)->get();

        if ($candidates->isEmpty()) {
            return $this->error(404, 'Perangkat belum teraktivasi.');
        }

        $activation = null;
        foreach ($candidates as $candidate) {
            $stored = (string) $candidate->device_secret;
            if ($stored !== '' && hash_equals($stored, $secret)) {
                $activation = $candidate;
                break;
            }
        }

        if ($activation === null) {
            return $this->error(403, 'Device secret tidak valid.');
        }

        if ($activation->revoked_at !== null) {
            return $this->error(403, 'Aktivasi perangkat sudah dicabut.');
        }

        $activation->forceFill(['last_seen_at' => now()])->save();

        $this->events->record(
            licenseId: $activation->license_id,
            merchantId: (int) $activation->license?->merchant_id,
            eventType: 'heartbeat',
            source: 'device',
            detail: [
                'device_id' => $activation->device_id,
                'terminal_id' => $activation->terminal_id,
            ],
        );

        return $this->ok([
            'device_id'    => $activation->device_id,
            'last_seen_at' => $activation->last_seen_at?->toIso8601String(),
            'license_id'   => $activation->license_id,
        ], 'Heartbeat diterima.');
    }

    /**
     * Status koneksi cloud ("Test Koneksi Cloud" di panel).
     *
     * ⭐ Endpoint ini SELALU menjawab 200 — bahkan cloud gagal atau tidak
     *   dikonfigurasi. Status `offline` dilaporkan di `data.status`, bukan
     *   lewat HTTP error, supaya panel admin tetap hidup dan operator bisa
     *   langsung beralih ke redeem kode manual.
     */
    public function cloudStatus(Request $request): JsonResponse
    {
        $merchantId = (int) $request->user()->merchant_id;

        $result = $this->cloud->fetch($merchantId);

        return $this->ok([
            'status'  => $result['status'],
            'updated' => $result['updated'],
            'message' => $result['message'],
        ], $result['status'] === CloudLicenseProvider::STATUS_OK
            ? 'Koneksi cloud aktif.'
            : 'Cloud tidak aktif — mode kode manual.');
    }

    /**
     * Cabut aktivasi perangkat.
     *
     * ⭐ Perangkat yang dicabut TIDAK lagi bisa heartbeat (dijawab 403) — ini
     *   jaluroperative untuk mencabut perangkat yang hilang/dicuri tanpa
     *   menerbitkan lisensi baru.
     */
    public function revoke(Request $request, int $id): JsonResponse
    {
        $activation = $this->tenantActivation($request, $id);

        if ($activation === null) {
            return $this->error(404, 'Aktivasi perangkat tidak ditemukan.');
        }

        if ($activation->revoked_at === null) {
            $activation->forceFill(['revoked_at' => now()])->save();

            $this->events->record(
                licenseId: $activation->license_id,
                merchantId: (int) $request->user()->merchant_id,
                eventType: 'revoked',
                source: 'server',
                detail: array_filter([
                    'device_id'     => $activation->device_id,
                    'hw_fingerprint' => $activation->hw_fingerprint,
                ], fn ($v) => $v !== null),
            );
        }

        return $this->ok([
            'id'          => $activation->id,
            'device_id'   => $activation->device_id,
            'revoked_at'  => $activation->revoked_at?->toIso8601String(),
        ], 'Aktivasi perangkat dicabut.');
    }

    /**
     * Pulihkan aktivasi perangkat yang dicabut.
     *
     * ⭐ `device_secret` TIDAK diubah saat dipulihkan — perangkat yang sudah
     *   heartbeat tetap punya secret yang sama (kalau secret berubah, perangkat
     *   yang sebenarnya akan kehilangan akses heartbeat).
     */
    public function restore(Request $request, int $id): JsonResponse
    {
        $activation = $this->tenantActivation($request, $id);

        if ($activation === null) {
            return $this->error(404, 'Aktivasi perangkat tidak ditemukan.');
        }

        if ($activation->revoked_at !== null) {
            $activation->forceFill(['revoked_at' => null])->save();

            $this->events->record(
                licenseId: $activation->license_id,
                merchantId: (int) $request->user()->merchant_id,
                eventType: 'restored',
                source: 'server',
                detail: array_filter([
                    'device_id' => $activation->device_id,
                ], fn ($v) => $v !== null),
            );
        }

        return $this->ok([
            'id'         => $activation->id,
            'device_id'  => $activation->device_id,
            'revoked_at' => $activation->revoked_at?->toIso8601String(),
        ], 'Aktivasi perangkat dipulihkan.');
    }

    // ── Helper ─────────────────────────────────────────────

    /**
     * Aktivasi perangkat milik tenant yang sedang login.
     *
     * ⭐ Discope lewat `license_id` milik tenant → perangkat tenant lain
     *   menghasilkan **404** (bukan 403), supaya keberadaannya tidak bocor.
     */
    private function tenantActivation(Request $request, int $id): ?LicenseActivation
    {
        $merchantId = (int) $request->user()->merchant_id;

        $licenseIds = License::where('merchant_id', $merchantId)->pluck('id');

        return LicenseActivation::whereIn('license_id', $licenseIds)->find($id);
    }

    /** Lisensi terbaru milik tenant yang sedang login. */
    private function currentLicense(Request $request): ?License
    {
        $merchantId = (int) $request->user()->merchant_id;

        return License::where('merchant_id', $merchantId)
            ->latest('id')
            ->first();
    }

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
