<?php

namespace App\Services\License;

use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Log;

/**
 * ⭐ F5.1 — Penyimpanan public key tepercaya.
 *
 * Sumber: file JSON milik root (`license.trusted_keys_path`) sebagai sumber
 * kebenaran, dengan fallback tabel `license_trusted_keys` (global, bukan
 * per-tenant) untuk dev/test.
 *
 * ⭐⭐ F8.3 — PERAN PENGAMAN (server lokal milik klien):
 *
 *   Server lokal ada di tangan klien. Kalau sumber public key ada di DB,
 *   klien bisa:
 *     UPDATE license_trusted_keys SET pem = '<public key milik klien>';
 *   lalu menandatangani lisensi sendiri dengan private key-nya ⇒
 *   "perpetual" atau "berlaku 10 tahun" tanpa membayar. Proteksi pembayaran
 *   runtuh dari satu query SQL.
 *
 *   ⇒ Karena itu: kalau `license.trusted_keys_path` diset, FILE adalah
 *     **sumber kebenaran tunggal**. Tabel DB diabaikan SEPENUHNYA.
 *     File dimiliki root, di luar web root.
 *
 * ⭐ Fail-closed: file diset tapi tidak ada / tidak terbaca ⇒ **tidak ada key
 *   yang dipercaya** ⇒ kode aktivasi apa pun ditolak. Gagal MEMBUKA, bukan
 *   gagal MENERIMA semua.
 *
 * ⭐ Rotasi kunci: beberapa key boleh hidup bersamaan. `valid_to` NULL =
 * berlaku tanpa batas; `valid_to` terisi = key lama berhenti berlaku setelah
 * waktu itu (serta kodenya ditolak) — rotasi tidak memutus lisensi aktif.
 */
class TrustedKeyStore
{
    /**
     * Key penerbit yang boleh dipakai untuk verifikasi tanda tangan.
     *
     * @return array<int, array{key_id:string,pem:string,valid_from:string,valid_to:?string}>
     */
    public function all(): array
    {
        $path = config('license.trusted_keys_path');

        if (is_string($path) && trim($path) !== '') {
            // ⭐ FILE = sumber kebenaran. Tabel DB sengaja TIDAK dipakai.
            return $this->fromFile($path);
        }

        // Fallback DB — hanya untuk dev/test yang belum menyiapkan file.
        return $this->fromDatabase();
    }

    /** @return array{key_id:string,pem:string,valid_from:string,valid_to:?string}|null */
    public function find(string $keyId): ?array
    {
        foreach ($this->all() as $key) {
            if ($key['key_id'] === $keyId) {
                return $key;
            }
        }

        return null;
    }

    // ── Sumber FILE (sumber kebenaran di produksi) ───────────────────────────

    /**
     * @return array<int, array{key_id:string,pem:string,valid_from:string,valid_to:?string}>
     */
    private function fromFile(string $path): array
    {
        if (! is_file($path) || ! is_readable($path)) {
            // ⭐ Fail-closed: file hilang ⇒ tidak ada key yang dipercaya.
            Log::error('Trusted key file tidak bisa dibaca: '.$path.' — verifikasi lisensi akan menolak semua kode.');

            return [];
        }

        $raw = @file_get_contents($path);
        if ($raw === false || trim($raw) === '') {
            Log::error('Trusted key file kosong: '.$path);

            return [];
        }

        $decoded = json_decode($raw, true);
        if (! is_array($decoded) || ! isset($decoded['keys']) || ! is_array($decoded['keys'])) {
            Log::error('Trusted key file tidak valid (JSON dengan property "keys"): '.$path);

            return [];
        }

        $keys = [];
        foreach ($decoded['keys'] as $entry) {
            if (! is_array($entry)) {
                continue;
            }
            $keyId = (string) ($entry['key_id'] ?? '');
            $pem = (string) ($entry['pem'] ?? '');
            if ($keyId === '' || $pem === '') {
                continue;
            }
            $keys[] = [
                'key_id'     => $keyId,
                'pem'        => $pem,
                'valid_from' => (string) ($entry['valid_from'] ?? '1970-01-01T00:00:00+00:00'),
                'valid_to'   => isset($entry['valid_to']) && $entry['valid_to'] !== null
                    ? (string) $entry['valid_to']
                    : null,
            ];
        }

        return $keys;
    }

    // ── Sumber DB (fallback dev/test) ───────────────────────────────────────

    /**
     * @return array<int, array{key_id:string,pem:string,valid_from:string,valid_to:?string}>
     */
    private function fromDatabase(): array
    {
        $rows = DB::table('license_trusted_keys')->orderBy('id')->get();

        return $rows->map(fn ($r) => [
            'key_id'     => (string) $r->key_id,
            'pem'        => (string) $r->pem,
            'valid_from' => (string) $r->valid_from,
            'valid_to'   => $r->valid_to !== null ? (string) $r->valid_to : null,
        ])->all();
    }
}
