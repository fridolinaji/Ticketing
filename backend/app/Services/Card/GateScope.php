<?php

namespace App\Services\Card;

/**
 * ⭐ Resolusi gate — hasil final mapping terminal/wahana → `kode_gate`.
 *
 * Fase 4 — `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md`.
 *
 * Mengandung semua yang dibutuhkan untuk satu operasi di satu gate:
 *  - `kode_gate` = key bucket saldo `(card_id, kode_gate)` (D1).
 *  - `product_id` = wahana yang dijual terminal itu.
 *  - `fee` = harga efektif gate (rupiah integer, `price_type='default'` — D6).
 *
 * ⚠️ `fee` boleh 0 (gate masuk gratis — O2). `quotaNumber` = kuota master
 * wahana (snapshot, bukan counter ride — D1).
 */
final class GateScope
{
    public function __construct(
        public readonly int $kodeGate,
        public readonly int $productId,
        public readonly int $productSectorId,
        public readonly int $fee,
        public readonly int $quotaNumber,
    ) {}

    /**
     * Sisa kuota ride **turunan** dari saldo bucket & harga gate (D1):
     * `floor(saldo / harga)`. `null` kalau harga 0 (gratis — kuota tak
     * terdefinisi), `null` juga kalau saldo negatif (tidak mungkin terjadi).
     */
    public function remainingQuota(int $balance): ?int
    {
        if ($this->fee <= 0) {
            return null;
        }

        if ($balance <= 0) {
            return 0;
        }

        return intdiv($balance, $this->fee);
    }
}
