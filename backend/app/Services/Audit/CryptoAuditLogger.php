<?php

namespace App\Services\Audit;

use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Log;

/**
 * ⭐ F6.8 — Jejak audit untuk operasi kriptografi (crypto-service) & kartu.
 *
 * Kenapa: `audit_logs` sudah ada di skema tapi **tidak pernah ditulis** →
 * tidak ada jejak kapan kunci dipakai, kapan key ceremony dijalankan, kapan
 * master key dirotasi. Untuk sistem ticketing, jejak ini penting untuk audit
 * klien & investigasi insiden.
 *
 * Aturan keras:
 *  1. ⭐ **TIDAK PERNAH** memuat materi kunci (raw key, ciphertext, private key).
 *     Hanya metadata: versi, fingerprint, jumlah, state. Daftar putih di bawah.
 *  2. `audit_logs.merchant_id` NOT NULL → kalau tenant tidak diketahui, baris
 *     **dilewati** (bukan diisi asal-asalan).
 *  3. Kegagalan menulis audit **tidak boleh** menggagalkan operasi bisnis
 *     (mis. scan tiket di gerbang) → try/catch + log.
 */
class CryptoAuditLogger
{
    /** Key ceremony — sertifikat kunci berhasil diterbitkan ke device. */
    public const ACTION_KEY_CEREMONY_ISSUED = 'crypto.key_ceremony.issued';

    /** Key ceremony — gagal (mis. device key belum diprovisioning). */
    public const ACTION_KEY_CEREMONY_FAILED = 'crypto.key_ceremony.failed';

    /** Rotasi master key at-rest. */
    public const ACTION_MASTER_KEY_ROTATED = 'crypto.master_key_rotated';

    /** Provisioning shared key device (kunci dibuat & disimpan terenkripsi). */
    public const ACTION_DEVICE_KEY_PROVISIONED = 'crypto.device_key_provisioned';

    /**
     * Shared key device **diekspor** ke terminal operator ( provisioning).
     *
     * ⚠️ Nilai kunci TIDAK ikut — hanya sidik jari (non-reversible).
     */
    public const ACTION_DEVICE_KEY_EXPORTED = 'crypto.device_key_exported';

    /** Shared key device **diimpor** (mis. dari QR code fisik). */
    public const ACTION_DEVICE_KEY_IMPORTED = 'crypto.device_key_imported';

    /**
     * ⭐ Pairing device (Opsi A) — kode pairing DITERBITKAN oleh admin.
     *
     * ⚠️ Kode pairing TIDAK ikut — hanya metadata (terminal, gate, sn).
     */
    public const ACTION_PAIRING_ISSUED = 'device.pairing.issued';

    /**
     * ⭐ Pairing device (Opsi A) — kode pairing DITUKAR jadi kredensial.
     */
    public const ACTION_PAIRING_CONSUMED = 'device.pairing.consumed';

    /**
     * ⭐ Pairing device (Opsi A) — percobaan pairing GAGAL.
     */
    public const ACTION_PAIRING_FAILED = 'device.pairing.failed';

    /**
     * ⭐ Mutasi kartu (topup / deduct / refund / redeem / void / postPerso).
     *
     * Bukan operasi kripto murni, TAPI menyentuh saldo kartu → harus ada
     * jejaknya di `audit_logs` (tabel audit yang sama).
     */
    public const ACTION_CARD_OPERATION = 'card.operation';

    /**
     * ⭐ Daftar putih metadata yang boleh masuk jejak audit.
     *
     * Key di luar daftar ini **dibuang** — termasuk apa pun yangodds bisa
     * menyerupai materi kunci.
     */
    private const ALLOWED_META = [
        'state', 'reason', 'sn', 'terminal_code', 'device_id', 'merchant_id',
        'imei', 'card_id', 'key_version', 'master_key_version', 'algorithm', 'fingerprint',
        'rotated', 'failed', 'skipped', 'count', 'duration_ms', 'source',
        // ⭐⭐⭐ Laporan diagnosa perangkat (30 Des 2026).
        //
        // Gate asli Decard P18Q tidak bisa dipakai ADB/USB ⇒ app gate
        // mengirim laporan mentahnya (alasan gagal buka port, byte tertulis,
        // respons mentah board) lewat endpoint `gate/diagnostics`.
        'report',
    ];

    /**
     * ⭐⭐⭐ Batas panjang per-key metadata (30 Des 2026).
     *
     * Default 200 karakter cukup untuk jejak audit biasa. Laporan diagnosa
     * perangkat jauh lebih panjang ⇒ batas khusus.
     *
     * @var array<string, int>
     */
    private const META_MAX_LEN = [
        'report' => 60000,
    ];

    /** Batas panjang default metadata (string). */
    private const META_MAX_LEN_DEFAULT = 200;

    /**
     * Catat satu peristiwa kriptografi.
     *
     * @param  array<string, mixed>  $meta
     * @param  string|null  $entityType  tipe entitas pada `audit_logs`.
     *   Default = `crypto` (jejak operasi kripto). Peristiwa non-kripto
     *   (mis. palang gate) ⇒ `gate` supaya bisa disaring di laporan.
     */
    public function log(
        string $action,
        array $meta = [],
        ?int $merchantId = null,
        ?int $actorId = null,
        string $actorType = 'system',
        ?string $ip = null,
        ?string $entityType = null,
    ): bool {
        try {
            // 1. Tenant wajib ada (kolom NOT NULL) → kalau tidak, lewati.
            if ($merchantId === null || $merchantId <= 0) {
                Log::warning('CryptoAuditLogger: tenant tidak diketahui, baris dilewati.', [
                    'action' => $action,
                ]);

                return false;
            }

            // 2. Sanitasi metadata (daftar putih + tipe skalar + panjang batas).
            $clean = $this->sanitize($meta);

            DB::table('audit_logs')->insert([
                'merchant_id'  => $merchantId,
                'actor_id'     => $actorId,
                'actor_type'   => $actorType,
                'action'       => $action,
                'entity_type'  => $entityType ?? 'crypto',
                'entity_id'    => null,
                'before_data'  => null,
                'after_data'   => json_encode($clean),
                'ip_address'   => $ip,
                'created_at'   => now(),
            ]);

            return true;
        } catch (\Throwable $e) {
            // 3. Audit tidak boleh menjatuhkan operasi bisnis.
            Log::error('CryptoAuditLogger: gagal menulis audit log.', [
                'action' => $action,
                'error'  => $e->getMessage(),
            ]);

            return false;
        }
    }

    /**
     * Buang metadata di luar daftar putih / non-scalar / kepanjangan.
     *
     * @param  array<string, mixed>  $meta
     * @return array<string, scalar|null>
     */
    private function sanitize(array $meta): array
    {
        $clean = [];

        foreach ($meta as $key => $value) {
            if (! is_string($key) || ! in_array($key, self::ALLOWED_META, true)) {
                continue;
            }

            if ($value === null || is_bool($value) || is_int($value) || is_float($value)) {
                $clean[$key] = $value;

                continue;
            }

            if (is_string($value)) {
                $max = self::META_MAX_LEN[$key] ?? self::META_MAX_LEN_DEFAULT;
                $clean[$key] = mb_substr($value, 0, $max);
            }
        }

        return $clean;
    }
}
