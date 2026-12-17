<?php

namespace App\Exceptions;

use RuntimeException;

/**
 * ⭐ Error BISNIS pada proses pairing device (provisioning gerbang).
 *
 * ⚠️ Dipakai untuk kondisi proses (kode salah / kedaluwarsa / sudah dipakai /
 *   mapping berubah), BUKAN error validasi payload (payload salah ⇒ 422).
 *
 * ⚠️ Semua error bisnis dikembalikan sebagai **HTTP 200** dengan
 *    `response.code` ≠ 200, karena client device HANYA mem-parse body saat
 *    HTTP 200.
 */
class DevicePairingException extends RuntimeException
{
    public function __construct(
        public readonly int $pairingCode = 600,
        string $message = 'Pairing gagal.',
    ) {
        parent::__construct($message);
    }

    /** Kode pairing salah / kedaluwarsa / sudah dipakai. */
    public static function invalidCode(string $message): self
    {
        return new self(600, $message);
    }

    /** Mapping gerbang tidak konsisten / belum ada. */
    public static function invalidMapping(string $message): self
    {
        return new self(600, $message);
    }

    /** Terminal / credential bermasalah. */
    public static function invalidTerminal(string $message): self
    {
        return new self(600, $message);
    }
}
