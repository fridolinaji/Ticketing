<?php

namespace App\Services\License;

use App\Models\License;
use Illuminate\Http\Client\ConnectionException;
use Illuminate\Support\Carbon;
use Illuminate\Support\Facades\Auth;
use Illuminate\Support\Facades\Http;
use Illuminate\Support\Facades\Log;
use Throwable;

/**
 * ⭐ F5.9 — `CloudLicenseProvider` (polling cloud, STUB AMAN).
 *
 * Perannya: jalur SINKRONISASI opsional. Jalur utama lisensi adalah kode
 * manual (`ManualCodeProvider`) yang jalan offline — cloud cuma pelengkap
 * untuk konfirmasi cepat dari sisi kami.
 *
 * ⭐ Prinsip: **GAGAL ≠ FATAL.**
 *   - Tanpa `license.cloud_api_url` -> status `offline`, tidak ada HTTP sama sekali.
 *   - Timeout / 500 / JSON rusak / koneksi ditolak -> status `offline`, pesan
 *     singkat, TIDAK ada exception yang lolos ke pemanggil.
 *   Panel admin tetap hidup walau cloud mati; cloud tidak boleh jadi
 *   alasan seluruh halaman error.
 *
 * ⭐ Timeout pendek (`license.cloud_timeout`, default 5 detik) supaya polling
 * tidak menggantung UI.
 *
 * ⭐ Testability: seluruh HTTP lewat facade `Http` -> bisa di-stub `Http::fake()`.
 */
class CloudLicenseProvider
{
    /** Status cloud: tidak dikonfigurasi / tidak terjangkau. */
    public const STATUS_OFFLINE = 'offline';

    /** Status cloud: merespons dan lisensi berhasil sinkron. */
    public const STATUS_OK = 'ok';

    /** Field yang boleh dipakai untuk memperbarui lisensi. */
    private const SYNCABLE_FIELDS = ['period', 'starts_at', 'not_after', 'status'];

    /**
     * Ambil status lisensi dari cloud.
     *
     * @param  int|null  $merchantId  Tenant yang dicek (null = tenant aktif).
     * @return array{status:string,updated:bool,message:string,license:?License}
     */
    public function fetch(?int $merchantId = null): array
    {
        $url = (string) config('license.cloud_api_url', '');

        // ⭐ Tanpa URL -> mode offline. Tidak ada HTTP, tidak ada error.
        if ($url === '') {
            return $this->offline('Cloud tidak dikonfigurasi.');
        }

        try {
            $response = Http::withHeaders($this->headers())
                ->timeout($this->timeout())
                ->connectTimeout($this->timeout())
                ->acceptJson()
                ->get($url, $this->query($merchantId));

            if (! $response->successful()) {
                return $this->offline('Cloud merespons status '.$response->status().'.');
            }

            $payload = $response->json();

            if (! is_array($payload)) {
                return $this->offline('Respons cloud bukan JSON yang valid.');
            }

            $license = $this->apply($payload, $merchantId);

            return [
                'status'  => self::STATUS_OK,
                'updated' => $license !== null,
                'message' => 'Lisensi disinkronkan dari cloud.',
                'license' => $license,
            ];
        } catch (ConnectionException $e) {
            // ☐ Koneksi ditolak / timeout -> diserap, bukan exception.
            return $this->offline('Cloud tidak terjangkau: '.$e->getMessage());
        } catch (Throwable $e) {
            // ☐ Apa pun yang tidak terduga juga diserap — cloud tidak boleh
            //   menjatuhkan halaman admin.
            Log::warning('CloudLicenseProvider gagal: '.$e->getMessage());

            return $this->offline('Cloud tidak bisa dibaca: '.$e->getMessage());
        }
    }

    /**
     * Terapkan data cloud ke baris lisensi.
     *
     * ⭐ Hanya field yang ada & valid yang dipakai. Tanpa `period`, lisensi
     *   TIDAK diubah — cloud yang mengirim data tak lengkap tidak boleh
     *   menimpa data lokal yang sah.
     */
    private function apply(array $payload, ?int $merchantId): ?License
    {
        $merchantId ??= $this->currentMerchantId();

        $license = License::where('merchant_id', $merchantId)->latest('id')->first();

        if ($license === null) {
            return null;
        }

        $changes = [];

        foreach (self::SYNCABLE_FIELDS as $field) {
            if (! array_key_exists($field, $payload)) {
                continue;
            }

            $value = $payload[$field];

            if ($field === 'starts_at' || $field === 'not_after') {
                $parsed = $this->parseDate($value);
                if ($parsed === null) {
                    continue;
                }
                $changes[$field] = $parsed;
            } elseif ($field === 'status') {
                $status = $this->parseStatus($value);
                if ($status === null) {
                    continue;
                }
                $changes[$field] = $status;
            } else {
                if (! is_string($value) || $value === '') {
                    continue;
                }
                $changes[$field] = $value;
            }
        }

        if ($changes === []) {
            return $license;
        }

        $license->fill($changes);

        if ($license->isDirty()) {
            $license->save();
        }

        return $license;
    }

    /** Parse tanggal ISO8601 -> Carbon (null kalau tidak valid). */
    private function parseDate(mixed $value): ?Carbon
    {
        if (! is_string($value) || $value === '') {
            return null;
        }

        try {
            return Carbon::parse($value);
        } catch (Throwable) {
            return null;
        }
    }

    /** Parse status cloud -> enum `LicenseStatus` (null kalau tak dikenal). */
    private function parseStatus(mixed $value): ?LicenseStatus
    {
        if ($value instanceof LicenseStatus) {
            return $value;
        }

        if (! is_string($value)) {
            return null;
        }

        return LicenseStatus::tryFrom(strtolower(trim($value)));
    }

    /** @return array<string,string> */
    private function headers(): array
    {
        $headers = ['Accept' => 'application/json'];

        $key = config('license.cloud_api_key');
        if (is_string($key) && $key !== '') {
            $headers['X-License-Key'] = $key;
        }

        return $headers;
    }

    /** @return array<string,mixed> */
    private function query(?int $merchantId): array
    {
        $merchantId ??= $this->currentMerchantId();

        return array_filter([
            'merchant_id' => $merchantId,
            'period'      => now()->format('Y-m'),
        ], fn ($v) => $v !== null);
    }

    private function currentMerchantId(): ?int
    {
        $user = Auth::user();

        return $user === null ? null : (int) $user->merchant_id;
    }

    /** Timeout polling (detik) — pendek, biar UI tidak menggantung. */
    private function timeout(): int
    {
        $timeout = (int) config('license.cloud_timeout', 5);

        return $timeout > 0 ? $timeout : 5;
    }

    /** @return array{status:string,updated:bool,message:string,license:null} */
    private function offline(string $message): array
    {
        return [
            'status'  => self::STATUS_OFFLINE,
            'updated' => false,
            'message' => $message,
            'license' => null,
        ];
    }
}
