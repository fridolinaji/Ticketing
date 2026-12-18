<?php

namespace App\Support\Prepaid;

/**
 * ⭐ Kode error resmi untuk prepaid/loket.
 *
 * SUMBER: enum `id.mdd.mifare_mdd_lib.model.TicketingCode` (TicketingResult.kt)
 * di-decompile dari APK loket `com.mdd.dolan_tablet` v2.0.54.
 * Nilai int diambil PERSIS dari deklarasi enum (bukan ditebak) —
 * beberapa di antaranya dirujuk lewat konstanta Android yang nilainya
 * sudah ikutTer verifikasi:
 *   InputDeviceCompat.SOURCE_GAMEPAD            = 2049
 *   FragmentTransaction.TRANSIT_FRAGMENT_FADE   = 4106
 *   OrganicDriver.ERROR_MIFARE_AUTH             = 20481
 *
 * ⚠️ INI BERBEDA dengan kode gate (200/401/404/600/601/602).
 *    Endpoint prepaid/loket memakai enum ini; endpoint gate memakai gate.php.
 */
final class TicketingCode
{
    public const NO_ERROR                          = 0;

    public const ERROR_INVALID_CARD                = 5;
    public const ERROR_CARD_INFO                   = 514;
    public const ERROR_GET_TICKET_LIST             = 515;
    public const ERROR_GET_TICKET_QUOTA            = 516;
    public const ERROR_GET_REG_DB                  = 517;
    public const ERROR_POST_PERSO                  = 518;
    public const ERROR_GET_CARD_TYPE               = 519;
    public const ERROR_TOPUP_TICKET                = 520;
    public const ERROR_TOPUP_BALANCE               = 521;
    public const ERROR_REDEEM_TICKET               = 522;
    public const ERROR_DEDUCT_BALANCE              = 523;
    public const ERROR_REFUND_CARD                 = 524;
    public const ERROR_REFUND_DEPOSIT_BALANCE_CARD = 525;
    public const ERROR_MULTIBINDING                = 526;
    public const ERROR_VOID_BALANCE                = 527;
    public const ERROR_HOST_VALIDATION_FAILED      = 1025;
    public const ERROR_CARD_NOT_FOUND              = 65488;
    public const ERROR_UNKNOWN                     = 65535;
    public const ERROR_INSUFFICIENT_FUND           = 4099;
    public const ERROR_INSUFFICIENT_FUND1          = 4107;
    public const ERROR_CARD_EXPIRED                = 4111;
    public const ERROR_TICKET_NOT_FOUND            = 4112;
    public const ERROR_TICKET_EXPIRED              = 4113;
    public const ERROR_HOST_VALIDATION             = 4114;
    public const ERROR_DAILY_VALIDATION            = 4115;
    /**
     * ⭐ Tap ganda di gate yang sama ditolak.
     *
     * Kode 4116 (dipilih karena 4111–4115 & 4135 sudah dipakai vendor;
     * 4116 terverifikasi bebas di `TicketingCode.php` 17 Des 2026).
     */
    public const ERROR_DOUBLE_SCAN                 = 4116;
    public const ERROR_CRC_ERROR                   = 4135;
    public const ERROR_MIFARE_AUTH                 = 20481;
    public const ERROR_WRONG_CARD_TYPE             = 20482;
    public const ERROR_MIFARE_READ                 = 20485;
    public const ERROR_MIFARE_WRITE                = 20486;
    public const ERROR_BROKEN_CARD                 = 20489;
    public const ERROR_MIFARE_SUSPECT_EXP_DATE     = 20489;

    /**
     * Pesan default per kode (dipakai kalau pemanggil tidak mengirim pesan).
     *
     * @return array<int,string>
     */
    public static function messages(): array
    {
        return [
            self::NO_ERROR                          => 'OK',
            self::ERROR_INVALID_CARD                => 'Invalid card',
            self::ERROR_CARD_INFO                   => 'Card info error',
            self::ERROR_GET_TICKET_LIST             => 'Get ticket list error',
            self::ERROR_GET_TICKET_QUOTA            => 'Get ticket quota error',
            self::ERROR_GET_REG_DB                  => 'Get register db error',
            self::ERROR_POST_PERSO                  => 'Post perso error',
            self::ERROR_GET_CARD_TYPE               => 'Get card type error',
            self::ERROR_TOPUP_TICKET                => 'Topup ticket error',
            self::ERROR_TOPUP_BALANCE               => 'Topup balance error',
            self::ERROR_REDEEM_TICKET               => 'Redeem ticket error',
            self::ERROR_DEDUCT_BALANCE              => 'Deduct balance error',
            self::ERROR_REFUND_CARD                 => 'Refund card error',
            self::ERROR_REFUND_DEPOSIT_BALANCE_CARD => 'Refund deposit balance card error',
            self::ERROR_MULTIBINDING                => 'Multibinding error',
            self::ERROR_VOID_BALANCE                => 'Void balance error',
            self::ERROR_HOST_VALIDATION_FAILED      => 'Host validation failed',
            self::ERROR_CARD_NOT_FOUND              => 'Card not found',
            self::ERROR_UNKNOWN                     => 'Unknown error',
            self::ERROR_INSUFFICIENT_FUND           => 'Insufficient fund',
            self::ERROR_INSUFFICIENT_FUND1          => 'Insufficient fund',
            self::ERROR_CARD_EXPIRED                => 'Card expired',
            self::ERROR_TICKET_NOT_FOUND            => 'Ticket not found',
            self::ERROR_TICKET_EXPIRED              => 'Ticket expired',
            self::ERROR_HOST_VALIDATION             => 'Host validation error',
            self::ERROR_DAILY_VALIDATION            => 'Daily validation error',
            self::ERROR_CRC_ERROR                   => 'CRC error',
            self::ERROR_MIFARE_AUTH                 => 'Mifare auth error',
            self::ERROR_WRONG_CARD_TYPE             => 'Wrong card type',
            self::ERROR_MIFARE_READ                 => 'Mifare read error',
            self::ERROR_MIFARE_WRITE                => 'Mifare write error',
            self::ERROR_BROKEN_CARD                 => 'Broken card',
            self::ERROR_MIFARE_SUSPECT_EXP_DATE     => 'Mifare suspect expire date',
        ];
    }

    public static function message(int $code): string
    {
        return self::messages()[$code] ?? 'Unknown error';
    }
}
