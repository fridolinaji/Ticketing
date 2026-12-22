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

    // ═══════════════════════════════════════════════════════════════════
    // ⭐ 22 Des 2026 — dukungan endpoint /dolan/v1/device/claim (BARU)
    // ═══════════════════════════════════════════════════════════════════

    /**
     * ⭐ Terminal tidak ditemukan (kode 404).
     *
     * Dipakai endpoint `claim` yang mengembalikan status HTTP nyata.
     */
    public const PAIRING_TERMINAL_NOT_FOUND = 404;

    /**
     * ⭐ Konflik state (kode 409) — terminal non-aktif, mapping ambigu,
     * atau mapping gerbang berubah.
     */
    public const PAIRING_STATE_CONFLICT = 409;

    /** ⭐ Terminal tidak ditemukan — untuk endpoint claim. */
    public static function terminalNotFound(string $message): self
    {
        return new self(self::PAIRING_TERMINAL_NOT_FOUND, $message);
    }

    /** ⭐ Konflik state — untuk endpoint claim. */
    public static function stateConflict(string $message): self
    {
        return new self(self::PAIRING_STATE_CONFLICT, $message);
    }

    /**
     * ⭐ Status HTTP per jenis kegagalan pairing.
     *
     * ⚠️ TIDAK mengubah kontrak `pairingCode` — `DolanResponse::business()`
     *    masih memakainya untuk endpoint `/dolan/v1/device/pairing` (LAMA)
     *    yang tetap mengembalikan HTTP 200 + `response.code` ≠ 200.
     *
     * ⚠️ Endpoint `/dolan/v1/device/claim` (BARU) memakai method ini karena
     *    client-nya baru dan punya kontrak sendiri (status HTTP nyata).
     *
     * @return int 401 (kode pairing salah/kedaluwarsa) · 404 (terminal tidak
     *               ditemukan) · 409 (konflik state)
     */
    public function httpStatus(): int
    {
        return match ($this->pairingCode) {
            self::PAIRING_TERMINAL_NOT_FOUND => 404,
            self::PAIRING_STATE_CONFLICT => 409,
            default => 401,
        };
    }
}
