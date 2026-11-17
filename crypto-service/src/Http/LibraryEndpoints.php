<?php

declare(strict_types=1);

namespace Ticketing\CryptoService\Http;

/**
 * ⭐⭐ Daftar endpoint permukaan `library/v1/*`.
 *
 * ⭐ Sembilan endpoint, dari `id.mdd.mifare_mdd_lib.services.ApiServices`
 * (APK loket existing):
 *
 * | Path                      | Metode | Operasi kartu                  |
 * |:--------------------------|:------:|:------------------------------|
 * | `/library/v1/card-info`    | POST   | info kartu                     |
 * | `/library/v1/topup-balance`| POST   | top up saldo                   |
 * | `/library/v1/topup-tickets`| POST   | top up tiket                   |
 * | `/library/v1/deduct-balance`| POST  | potong saldo                   |
 * | `/library/v1/void-balance` | POST   | void / batal                   |
 * | `/library/v1/card-refund`  | POST   | refund kartu                   |
 * | `/library/v1/redeem-ticket`| POST   | redeem tiket                   |
 * | `/library/v1/post-perso`   | POST   | tulis perso kartu              |
 * | `/library/v1/audit-history`| POST   | riwayat audit kartu            |
 */
final class LibraryEndpoints
{
    /**
     * @return array<string, string> path => nama operasi internal
     */
    public static function all(): array
    {
        return [
            '/library/v1/card-info' => 'card-info',
            '/library/v1/topup-balance' => 'topup-balance',
            '/library/v1/topup-tickets' => 'topup-tickets',
            '/library/v1/deduct-balance' => 'deduct-balance',
            '/library/v1/void-balance' => 'void-balance',
            '/library/v1/card-refund' => 'card-refund',
            '/library/v1/redeem-ticket' => 'redeem-ticket',
            '/library/v1/post-perso' => 'post-perso',
            '/library/v1/audit-history' => 'audit-history',
        ];
    }

    public static function supports(string $path): bool
    {
        return array_key_exists($path, self::all());
    }

    /**
     * ⭐ Path di server ticketing (internal, JSON biasa).
     */
    public static function upstreamPath(string $path): string
    {
        return '/internal/library/v1'.substr($path, strlen('/library/v1'));
    }
}
