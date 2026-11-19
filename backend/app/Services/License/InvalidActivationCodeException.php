<?php

namespace App\Services\License;

use RuntimeException;

/**
 * ⭐ F5.1 — Kode aktivasi ditolak.
 *
 * `reason` dipakai UI & log event supaya operator tahu penyebabnya:
 *  - malformed       : bentuk kode bukan `LIC1.<payload>.<signature>`
 *  - payload_invalid : isi payload tidak lengkap
 *  - unknown_key     : key_id tidak dikenal / public key tak terbaca
 *  - key_expired     : public key sudah melewati masa berlaku (rotasi)
 *  - bad_signature   : tanda tangan TIDAK cocok -> kode dimanipulasi
 */
class InvalidActivationCodeException extends RuntimeException
{
    public function __construct(
        public readonly string $reason,
        string $message,
    ) {
        parent::__construct($message);
    }
}
