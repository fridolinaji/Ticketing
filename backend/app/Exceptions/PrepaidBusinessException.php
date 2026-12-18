<?php

namespace App\Exceptions;

use App\Support\Prepaid\TicketingCode;
use RuntimeException;

/**
 * ⭐ Error BISNIS prepaid/loket.
 *
 * ⭐ Dipakai untuk kondisi kartu (tidak ditemukan / expired / dana kurang /
 *   approval code invalid) — BUKAN error validasi payload.
 *
 * ⚠️ Semua error bisnis dikembalikan sebagai **HTTP 200** dengan
 *    `response.code` = TicketingCode, karena client loket hanya mem-parse
 *    body saat HTTP 200.
 */
class PrepaidBusinessException extends RuntimeException
{
    public function __construct(
        public readonly int $ticketingCode = TicketingCode::ERROR_UNKNOWN,
        ?string $message = null,
        public readonly array $errors = [],
    ) {
        parent::__construct($message ?? TicketingCode::message($ticketingCode));
    }

    public static function cardNotFound(): self
    {
        return new self(TicketingCode::ERROR_CARD_NOT_FOUND);
    }

    public static function insufficientFund(): self
    {
        return new self(TicketingCode::ERROR_INSUFFICIENT_FUND);
    }

    public static function cardExpired(): self
    {
        return new self(TicketingCode::ERROR_CARD_EXPIRED);
    }

    public static function invalidCard(): self
    {
        return new self(TicketingCode::ERROR_INVALID_CARD);
    }

    public static function blocked(): self
    {
        return new self(TicketingCode::ERROR_INVALID_CARD, 'Card is blocked');
    }

    public static function hostValidation(string $message = 'Host validation failed'): self
    {
        return new self(TicketingCode::ERROR_HOST_VALIDATION_FAILED, $message);
    }

    /**
     * ⭐ Tap ganda di gate yang sama ditolak (Hard Rule 11).
     *
     * Dipakai `CardGateService::assertNotDoubleScan()` — kartu tidak lagi
     * ditulis, jadi counter MIFARE tidak bisa lagi mencegah tap ganda.
     */
    public static function doubleScan(string $message = 'Tap kedua ditolak.'): self
    {
        return new self(TicketingCode::ERROR_DOUBLE_SCAN, $message);
    }
}
