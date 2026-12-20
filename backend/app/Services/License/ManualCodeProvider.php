<?php

namespace App\Services\License;

use App\Models\License;
use App\Models\LicenseActivation;
use Carbon\CarbonImmutable;
use Illuminate\Support\Str;

/**
 * ⭐ F5.4 — Penyedia lisensi dari kode aktivasi manual (offline-safe).
 *
 * ⭐ Kontrak:
 *  - `redeem()` memverifikasi tanda tangan kode (ASIMETRIS), lalu menulis
 *    lisensi + aktivasi perangkat dari isi payload.
 *  - Kode yang valid tapi milik tenant lain DITOLAK (`LicenseMerchantMismatchException`).
 *  - Kode rusak / tanda tangan tidak cocok DITOLAK (`InvalidActivationCodeException`).
 *  - ⭐ IDEMPOTEN: redeem kode yang sama dua kali tidak menggandakan baris
 *    (`licenses` upsert per merchant+periode, `license_activations` per lisensi+device).
 *
 * ⭐ Payload kode adalah "grant lisensi mandiri": memuat merchant_id, period,
 * starts_at, not_after — jadi kode tetap berlaku walau server klien belum
 * pernah tersinkron ke cloud.
 */
class ManualCodeProvider
{
    public function __construct(
        private readonly LicenseSigner $signer,
        private readonly LicenseEventWriter $events,
        private readonly LicenseGuard $guard,
    ) {}

    /**
     * Redeem kode aktivasi.
     *
     * @param  string  $code  kode `LIC1.<payload>.<signature>`
     * @param  int  $merchantId  tenant yang sedang login
     * @param  string|null  $deviceId  perangkat yang diaktivasi
     * @return array{license:License,activation:?LicenseActivation}
     *
     * @throws InvalidActivationCodeException  kode tidak valid / tanda tangan tidak cocok
     * @throws LicenseMerchantMismatchException  kode milik tenant lain
     */
    public function redeem(
        string $code,
        int $merchantId,
        ?string $deviceId = null,
        ?int $terminalId = null,
        ?string $imei = null,
        ?string $hwFingerprint = null,
    ): array {
        // 1. Verifikasi tanda tangan. Payload TIDAK dibaca sebelum otentik.
        $payload = $this->signer->verify($code);

        // 2. Kode harus milik tenant ini.
        $payloadMerchantId = (int) ($payload['merchant_id'] ?? 0);
        if ($payloadMerchantId !== $merchantId) {
            throw new LicenseMerchantMismatchException($merchantId, $payloadMerchantId);
        }

        // 3. Tulis lisensi dari payload (upsert per merchant + periode).
        //    ⭐ F8.3: kode aktivasi ikut disimpan sebagai GRANT bertanda tangan.
        //    Grant inilah yang jadi sumber kebenaran status (bukan kolom DB).
        $license = $this->upsertLicense($payload, $merchantId, $code);

        // 4. Aktifkan perangkat (idempoten per lisensi + device).
        $activation = $this->upsertActivation(
            $license,
            $deviceId,
            $terminalId,
            $imei,
            $hwFingerprint,
        );

        // 5. Catat event `activated`.
        $this->events->record(
            licenseId: $license->id,
            merchantId: $merchantId,
            eventType: 'activated',
            source: 'server',
            detail: array_filter([
                'period'    => $license->period,
                'device_id' => $deviceId,
                'code_id'   => $payload['code_id'] ?? null,
            ], fn ($v) => $v !== null),
        );

        return [
            'license'    => $license,
            'activation' => $activation,
        ];
    }

    /**
     * Catat penolakan kode (kode rusak / tenant lain).
     *
     * Event ditulis dengan `license_id` NULL karena belum ada lisensi yang
     * bisa dipercaya — `license_events.license_id` memang nullable.
     */
    public function recordRejection(int $merchantId, string $reason, string $message): void
    {
        $this->events->record(
            licenseId: null,
            merchantId: $merchantId,
            eventType: 'activation_rejected',
            source: 'server',
            detail: [
                'reason'  => $reason,
                'message' => $message,
            ],
        );
    }

    /**
     * Upsert baris `licenses` dari payload kode.
     *
     * ⭐ UNIQUE (merchant_id, period) → jadi KUNCI upsert. Redeem kode yang
     * sama dua kali memperbarui baris yang sama, bukan membuat baris baru.
     *
     * @param  array<string,mixed>  $payload
     */
    private function upsertLicense(array $payload, int $merchantId, string $code = ''): License
    {
        $period = (string) $payload['period'];

        $startsAt = CarbonImmutable::parse((string) $payload['starts_at']);
        $notAfter = $payload['not_after'] === null
            ? null
            : CarbonImmutable::parse((string) $payload['not_after']);

        $existing = License::where('merchant_id', $merchantId)->where('period', $period)->first();

        // ⭐ Status TIDAK diambil dari payload — dihitung oleh LicenseGuard
        //   (sumber kebenaran tunggal). `locked` yang tersimpan tetap `locked`:
        //   kunci eksplisit tidak dibuka oleh redeem.
        $stored = $existing?->status ?? LicenseStatus::Active;
        $status = $this->guard->status(new LicenseState($notAfter, $stored));

        $attributes = [
            'starts_at'        => $startsAt,
            'not_after'        => $notAfter,
            'status'           => $status,
            // ⭐ `token` NOT NULL → selalu diisi.
            'token'            => $existing?->token ?? hash('sha256', Str::random(64)),
            'token_expires_at' => $notAfter,
            'issued_at'        => isset($payload['issued_at'])
                ? CarbonImmutable::parse((string) $payload['issued_at'])
                : ($existing?->issued_at ?? CarbonImmutable::now()),
            // ⭐ F8.3 — GRANT bertanda tangan. Tanpa ini, status lisensi hanya
            //   bisa dibaca dari kolom DB yang bisa diedit klien.
            'grant_code'       => $code !== '' ? $code : $existing?->grant_code,
            'grant_key_id'     => (string) ($payload['key_id'] ?? $existing?->grant_key_id ?? ''),
        ];

        /** @var License $license */
        $license = License::updateOrCreate(
            ['merchant_id' => $merchantId, 'period' => $period],
            $attributes,
        );

        return $license;
    }

    /**
     * Upsert baris `license_activations` untuk satu perangkat.
     *
     * ⭐ UNIQUE (license_id, device_id) → KUNCI upsert. Perangkat yang sama
     * pada lisensi yang sama tidak teraktivasi dua kali.
     *
     * ⭐ `device_id` boleh NULL (redeem dari panel tanpa memilih perangkat).
     *   PostgreSQL menganggap NULL != NULL pada UNIQUE, jadi kasus NULL
     *   dicek manual lewat `whereNull` — tanpa itu, redeem kode yang sama
     *   dua kali akan menambah baris.
     *
     * ⭐ `device_secret` hanya dibuat saat aktivasi PERTAMA. Redeem ulang kode
     * yang sama tidak boleh mengganti secret — kalau berubah, perangkat yang
     * sudah heartbeat akan ikut kehilangan akses.
     */
    private function upsertActivation(
        License $license,
        ?string $deviceId,
        ?int $terminalId,
        ?string $imei,
        ?string $hwFingerprint,
    ): LicenseActivation {
        $deviceId = ($deviceId === null || $deviceId === '') ? null : $deviceId;

        $query = LicenseActivation::where('license_id', $license->id);
        $existing = $deviceId === null
            ? $query->whereNull('device_id')->first()
            : $query->where('device_id', $deviceId)->first();

        if ($existing !== null) {
            $existing->fill(array_filter([
                'terminal_id'    => $terminalId,
                'imei'           => $imei,
                'hw_fingerprint' => $hwFingerprint,
            ], fn ($v) => $v !== null));

            if ($existing->isDirty()) {
                $existing->save();
            }

            return $existing;
        }

        /** @var LicenseActivation $activation */
        $activation = LicenseActivation::create([
            'license_id'     => $license->id,
            'terminal_id'    => $terminalId,
            'device_id'      => $deviceId,
            'imei'           => $imei,
            'hw_fingerprint' => $hwFingerprint,
            'activated_at'   => CarbonImmutable::now(),
            // ⭐ Secret acak per perangkat (32 byte hex = 64 karakter).
            'device_secret'  => bin2hex(random_bytes(32)),
        ]);

        return $activation;
    }
}
