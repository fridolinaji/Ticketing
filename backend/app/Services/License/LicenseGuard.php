<?php

namespace App\Services\License;

use App\Models\License;
use Carbon\CarbonImmutable;
use Illuminate\Support\Facades\Log;

/**
 * Penjaga lisensi — SATU-SATUNYA sumber kebenaran status lisensi.
 *
 * Aturan:
 *  - `not_after` NULL           -> PERPETUAL
 *  - now > not_after            -> EXPIRED (read/export boleh, write tidak)
 *  - now > not_after - 3 hari   -> WARNING (semua fitur tetap jalan)
 *  - selain itu                 -> ACTIVE
 *  - status tersimpan `locked`  -> tetap LOCKED (kunci eksplisit tidak dibuka otomatis waktu)
 *
 * Durasi bulanan, TANPA kuota transaksi.
 *
 * ⭐⭐ F8.3 — VERIFIKASI GRANT (server lokal milik klien).
 *
 *   Di production, `not_after` & `status` TIDAK lagi dibaca mentah dari DB.
 *   Yang dipakai:
 *   - `not_after`  -> dari **payload bertanda tangan** (`licenses.grant_code`),
 *                     diverifikasi ulang tiap request dengan public key
 *                     penerbit dari file milik root.
 *   - `status`     -> dari DB, TAPI HANYA untuk kill switch `locked`.
 *   - `perpetual`  -> HANYA sah bila payload bertanda tangan menyatakan
 *                     `not_after = null`.
 *
 *   ⇒ `UPDATE licenses SET not_after = NULL, status = 'perpetual'` tidak lagi
 *     membebaskan apa pun: status tetap dihitung dari grant.
 */
class LicenseGuard
{
    /** Jumlah hari sebelum berakhir agar status menjadi WARNING. */
    public const WARNING_DAYS = 3;

    /** Signer dipakai untuk verifikasi grant (di-resolve lazily). */
    private ?LicenseSigner $signer = null;

    public function __construct(?LicenseSigner $signer = null)
    {
        $this->signer = $signer;
    }

    public function status(License|LicenseState $license, ?CarbonImmutable $now = null): LicenseStatus
    {
        $state = $license instanceof License ? $this->stateFromLicense($license) : $license;
        $now ??= CarbonImmutable::now();

        // Kunci eksplisit menang — tidak dibuka otomatis oleh waktu.
        if ($state->stored === LicenseStatus::Locked) {
            return LicenseStatus::Locked;
        }

        // ⭐ F8.3 — grant wajib & valid (production). Tanpa itu lisensi tidak valid.
        if ($this->requiresSignedGrant() && ! $state->trusted) {
            return LicenseStatus::Invalid;
        }

        if ($state->notAfter === null) {
            return LicenseStatus::Perpetual;
        }

        if ($now->greaterThan($state->notAfter)) {
            return LicenseStatus::Expired;
        }

        // Batas bawah inklusif: tepat H-3 sudah WARNING (keputusan Aji: "H-3 sampai periode berakhir").
        if ($now->greaterThanOrEqualTo($state->notAfter->subDays(self::WARNING_DAYS))) {
            return LicenseStatus::Warning;
        }

        return LicenseStatus::Active;
    }

    /**
     * ⭐ Keadaan lisensi dari baris DB — dengan verifikasi grant bila diwajibkan.
     */
    private function stateFromLicense(License $license): LicenseState
    {
        $raw = LicenseState::fromModel($license);

        // Kill switch tetap dihormati apa pun grant-nya.
        if ($raw->stored === LicenseStatus::Locked) {
            return $raw;
        }

        $code = $license->grant_code;
        if (! is_string($code) || trim($code) === '') {
            // Tidak ada grant ⇒ tidak bisa dibuktikan.
            return LicenseState::untrusted($raw->notAfter, $raw->stored);
        }

        try {
            $payload = $this->signer()->verify($code);

            // ⭐ Payload harus milik merchant yang sama (anti cross-tenant).
            $payloadMerchant = (int) ($payload['merchant_id'] ?? 0);
            if ($payloadMerchant !== (int) $license->merchant_id) {
                Log::warning('Grant lisensi merchant tidak cocok: payload='.$payloadMerchant.', row='.$license->merchant_id);

                return LicenseState::untrusted($raw->notAfter, $raw->stored);
            }

            return LicenseState::fromSignedPayload($payload);
        } catch (\Throwable $e) {
            // ⭐ Tanda tangan tidak cocok / grant rusak ⇒ tidak dipercaya.
            Log::warning('Verifikasi grant lisensi gagal: '.get_class($e).' — '.$e->getMessage());

            return LicenseState::untrusted($raw->notAfter, $raw->stored);
        }
    }

    /**true bila operasi tulis (top-up, transaksi, redeem, konfigurasi) boleh. */
    public function allowsWrite(License|LicenseState $license, ?CarbonImmutable $now = null): bool
    {
        return $this->status($license, $now)->allowsWrite();
    }

    /** true bila baca/export boleh — selalu true. */
    public function allowsRead(License|LicenseState $license, ?CarbonImmutable $now = null): bool
    {
        return $this->status($license, $now)->allowsRead();
    }

    /** Lempar exception bila operasi tulis tidak diizinkan. */
    public function assertCanWrite(License|LicenseState $license, ?CarbonImmutable $now = null): void
    {
        $status = $this->status($license, $now);
        if (! $status->allowsWrite()) {
            throw new LicenseLockedException($status, match ($status) {
                LicenseStatus::Expired => 'Lisensi kedaluwarsa. Transaksi dan top-up dinonaktifkan.',
                LicenseStatus::Locked  => 'Lisensi terkunci. Transaksi dan top-up dinonaktifkan.',
                LicenseStatus::Invalid => 'Lisensi belum diaktivasi atau tidak valid. Hubungi vendor untuk kode aktivasi.',
                default                => 'Lisensi tidak mengizinkan operasi tulis.',
            });
        }
    }

    /** Sisa hari lisensi; null untuk perpetual, negatif bila sudah habis. */
    public function remainingDays(License|LicenseState $license, ?CarbonImmutable $now = null): ?int
    {
        $state = $license instanceof License ? $this->stateFromLicense($license) : $license;
        if ($state->notAfter === null) {
            return null;
        }
        $now ??= CarbonImmutable::now();

        return (int) $now->diffInDays($state->notAfter, false);
    }

    /** ⭐ Apakah lisensi wajib punya grant bertanda tangan yang valid. */
    public function requiresSignedGrant(): bool
    {
        // ⭐ Aman tanpa container: unit test murni (LicenseGuardTest) tidak
        //   punya aplikasi ter-boot ⇒ `config()` tidak tersedia. Di sana
        //   selalu pakai jalur legacy (perilaku lama), sama seperti sebelum.
        if (! function_exists('config')) {
            return false;
        }

        try {
            return (bool) config('license.require_signed_grant', false);
        } catch (\Throwable) {
            return false;
        }
    }

    private function signer(): LicenseSigner
    {
        if ($this->signer !== null) {
            return $this->signer;
        }

        // ⭐ Tanpa container (unit test murni) tidak bisa resolve → null,
        //   pemanggil wajib tolerate (grant dianggap tidak terverifikasi).
        if (! function_exists('app')) {
            throw new \RuntimeException('LicenseSigner tidak tersedia tanpa container aplikasi.');
        }

        return $this->signer = app(LicenseSigner::class);
    }
}
