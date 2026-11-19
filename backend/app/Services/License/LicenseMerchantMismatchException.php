<?php

namespace App\Services\License;

/**
 * ⭐ F5.4 — Kode aktivasi milik merchant lain.
 *
 * Kode valid secara tanda tangan, tapi lisensinya untuk tenant berbeda.
 * Server klien WAJIB menolak: kalau tidak, satu akun bisa mengaktifkan
 * lisensi orang lain di server ini.
 */
class LicenseMerchantMismatchException extends \RuntimeException
{
    public function __construct(
        public readonly int $expectedMerchantId,
        public readonly int $payloadMerchantId,
        string $message = 'Kode aktivasi tidak berlaku untuk tenant ini.',
    ) {
        parent::__construct($message);
    }
}
