<?php

namespace App\Services\License;

use App\Models\LicenseEvent;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ F5.2 — Penulis event lisensi.
 *
 * Satu-satunya tempat yang menulis ke tabel `license_events`, supaya:
 *  - `event_type` & `source` konsisten (daftar di bawah)
 *  - `detail` selalu jsonb
 *  - `created_at` selalu diisi (tabel tidak punya default trigger)
 *
 * ⭐ Query memakai parameter binding (tidak ada nilai yang dirangkai ke SQL).
 */
class LicenseEventWriter
{
    /**
     * ⭐ Vocabulary `event_type` yang dipakai modul lisensi.
     * issued | activated | activation_rejected | heartbeat | renewal_requested | revoked | expired
     */
    public const EVENT_TYPES = [
        'issued', 'activated', 'activation_rejected', 'heartbeat',
        'renewal_requested', 'revoked', 'restored', 'expired',
    ];

    /**
     * ⭐ Vocabulary `source` — asal event.
     * server | device | vendor | agent
     */
    public const SOURCES = ['server', 'device', 'vendor', 'agent'];

    /**
     * Tulis satu event lisensi.
     *
     * @param  int|null  $licenseId  null bila lisensi belum ada (mis. kode ditolak)
     * @param  int  $merchantId
     * @param  string  $eventType  harus ada di self::EVENT_TYPES
     * @param  string  $source     harus ada di self::SOURCES
     * @param  array<string,mixed>  $detail  isi jsonb
     * @return int  id event yang dibuat
     */
    public function record(
        ?int $licenseId,
        int $merchantId,
        string $eventType,
        string $source,
        array $detail = [],
    ): int {
        if (! in_array($eventType, self::EVENT_TYPES, true)) {
            throw new \InvalidArgumentException("event_type lisensi tidak dikenal: {$eventType}");
        }

        if (! in_array($source, self::SOURCES, true)) {
            throw new \InvalidArgumentException("source event lisensi tidak dikenal: {$source}");
        }

        return (int) DB::table('license_events')->insertGetId([
            'license_id'  => $licenseId,
            'merchant_id' => $merchantId,
            'event_type'  => $eventType,
            'source'      => $source,
            'detail'      => $detail === [] ? null : json_encode($detail, JSON_UNESCAPED_UNICODE),
            'created_at'  => now(),
        ]);
    }

    /**
     * Tulis event via model (mengembalikan instance model).
     *
     * @param  array<string,mixed>  $detail
     */
    public function write(
        ?int $licenseId,
        int $merchantId,
        string $eventType,
        string $source,
        array $detail = [],
    ): LicenseEvent {
        return LicenseEvent::create([
            'license_id'  => $licenseId,
            'merchant_id' => $merchantId,
            'event_type'  => $eventType,
            'source'      => $source,
            'detail'      => $detail === [] ? null : $detail,
            'created_at'  => now(),
        ]);
    }
}
