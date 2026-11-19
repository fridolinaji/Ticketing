<?php

namespace App\Services\License;

use Illuminate\Support\Facades\DB;

/**
 * ⭐ F5.1 — Penyimpanan public key tepercaya.
 *
 * Sumber: tabel `license_trusted_keys` (global, bukan per-tenant).
 *
 * ⭐ Rotasi kunci: beberapa key boleh hidup bersamaan. `valid_to` NULL = berlaku
 * tanpa batas; `valid_to` terisi = key lama berhenti berlaku setelah waktu itu
 * (serta kodenya ditolak) — ini yang membuat rotasi tidak memutus lisensi aktif.
 */
class TrustedKeyStore
{
    /**
     * @return array<int, array{key_id:string,pem:string,valid_from:string,valid_to:?string}>
     */
    public function all(): array
    {
        $rows = DB::table('license_trusted_keys')->orderBy('id')->get();

        return $rows->map(fn ($r) => [
            'key_id'     => (string) $r->key_id,
            'pem'        => (string) $r->pem,
            'valid_from' => (string) $r->valid_from,
            'valid_to'   => $r->valid_to !== null ? (string) $r->valid_to : null,
        ])->all();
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
}
