<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

/**
 * ⭐ Profil I/O (reader & palang) untuk satu terminal.
 *
 * 28 Des 2026 — konfigurasi I/O datang dari server supaya perangkat berbeda
 * (USB vs board/SPI, port palang berbeda, palang networked) **tidak butuh
 * rebuild APK**.
 *
 * ⚠️ Isi profil **bukan** izin membuka palang — palang hanya boleh terbuka
 * bila transaksi server mengizinkan (K-A1).
 *
 * @property int $id
 * @property int $merchant_id
 * @property int $terminal_id
 * @property array<string,mixed> $profile
 */
class TerminalIoProfile extends Model
{
    protected $table = 'terminal_io_profiles';

    protected $fillable = ['merchant_id', 'terminal_id', 'profile', 'updated_by'];

    protected $casts = [
        'profile' => 'array',
    ];

    public function terminal(): BelongsTo
    {
        return $this->belongsTo(Terminal::class, 'terminal_id');
    }

    /**
     * ⭐ Ambil profil (ter-normalisasi) untuk satu terminal.
     *
     * @return array<string,mixed> profil kosong kalau belum diset.
     */
    public static function forTerminal(int $terminalId, int $merchantId): array
    {
        $row = self::query()
            ->where('terminal_id', $terminalId)
            ->where('merchant_id', $merchantId)
            ->first();

        if (! $row) {
            return [];
        }

        return self::normalize(is_array($row->profile) ? $row->profile : []);
    }

    /**
     * ⭐ Simpan profil (upsert) untuk satu terminal.
     *
     * @param  array<string,mixed>  $profile
     */
    public static function saveForTerminal(int $terminalId, int $merchantId, array $profile, ?int $updatedBy = null): void
    {
        $normalized = self::normalize($profile);

        self::query()->updateOrCreate(
            ['terminal_id' => $terminalId, 'merchant_id' => $merchantId],
            ['profile' => $normalized, 'updated_by' => $updatedBy, 'updated_at' => now()],
        );
    }

    /**
     * ⭐ Normalisasi & whitelist profil.
     *
     * ⭐ Field di luar whitelist **dibuang** ⇒ profil server tidak bisa
     * menyuntikkan perintah/parameter asing ke perangkat.
     *
     * @param  array<string,mixed>  $raw
     * @return array<string,mixed>
     */
    public static function normalize(array $raw): array
    {
        $out = [];

        if (isset($raw['reader']) && is_array($raw['reader'])) {
            $r = $raw['reader'];
            $reader = [];
            // ⭐ Default aman SELALU ditulis (mode tak dikenal ⇒ auto_usb).
            $reader['mode'] = 'auto_usb';
            $mode = strtolower((string) ($r['mode'] ?? 'auto_usb'));
            if (in_array($mode, ['auto_usb', 'usb_vidpid', 'com', 'uart'], true)) {
                $reader['mode'] = $mode;
            }
            if (isset($r['path']) && is_string($r['path']) && $r['path'] !== '') {
                $reader['path'] = mb_substr($r['path'], 0, 120);
            }
            if (isset($r['baud'])) {
                $reader['baud'] = max(0, min(1_000_000, (int) $r['baud']));
            }
            if (isset($r['vid_pid']) && is_string($r['vid_pid']) && $r['vid_pid'] !== '') {
                $reader['vid_pid'] = mb_substr($r['vid_pid'], 0, 40);
            }
            if ($reader !== []) {
                $out['reader'] = $reader;
            }
        }

        if (isset($raw['barrier']) && is_array($raw['barrier'])) {
            $b = $raw['barrier'];
            $media = strtolower((string) ($b['media'] ?? 'serial'));
            $barrier = [];

            // ⭐ Default aman SELALU ditulis (media tak dikenal ⇒ serial).
            $barrier['media'] = 'serial';
            if (in_array($media, ['serial', 'tcp'], true)) {
                $barrier['media'] = $media;
            }
            if (isset($b['port']) && is_string($b['port']) && $b['port'] !== '') {
                $barrier['port'] = mb_substr($b['port'], 0, 120);
            }
            if (isset($b['host']) && is_string($b['host']) && $b['host'] !== '') {
                $barrier['host'] = mb_substr($b['host'], 0, 120);
            }
            if (isset($b['baud'])) {
                $barrier['baud'] = max(0, min(1_000_000, (int) $b['baud']));
            }
            if (isset($b['channel'])) {
                $barrier['channel'] = max(1, min(4, (int) $b['channel']));
            }
            if (isset($b['open_hold_ms'])) {
                $barrier['open_hold_ms'] = max(500, min(60_000, (int) $b['open_hold_ms']));
            }
            foreach (['open_command', 'close_command'] as $key) {
                if (isset($b[$key]) && is_string($b[$key]) && $b[$key] !== '') {
                    $barrier[$key] = mb_substr($b[$key], 0, 64);
                }
            }
            foreach (['expect_open', 'expect_close'] as $key) {
                if (isset($b[$key]) && is_string($b[$key]) && $b[$key] !== '') {
                    $barrier[$key] = mb_substr($b[$key], 0, 64);
                }
            }
            if (isset($b['timeout_ms'])) {
                $barrier['timeout_ms'] = max(200, min(10_000, (int) $b['timeout_ms']));
            }

            if ($barrier !== []) {
                $out['barrier'] = $barrier;
            }
        }

        return $out;
    }
}
