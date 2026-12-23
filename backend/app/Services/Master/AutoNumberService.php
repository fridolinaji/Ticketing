<?php

namespace App\Services\Master;

use App\Models\Product;
use App\Models\ProductSector;
use App\Models\Terminal;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ Auto-numbering untuk setup gerbang & wahana (design doc 22 Des 2026, D2).
 *
 * Tujuan: manusia **tidak memilih nomor** — baik `terminal_code` maupun
 * `kode_gate` dibuat sistem. Sebelumnya operator harus menghitung sendiri
 * dan bentrok jadi error ⇒ setup terasa rumit & sering gagal.
 *
 * ⭐ Anti-bentrok: nomor dicari dari data yang SUDAH ADA (max + 1) lalu
 *   diverifikasi ulang di dalam transaksi. Kalau ternyata dipakai (race /
 *   data lama), naikkan lagi sampai free.
 */
class AutoNumberService
{
    /**
     * ⭐ `kode_gate` berikutnya untuk merchant ini.
     *
     * Sifat: mulai dari 1, naik monoton. Wahana baru ⇒ kode gate baru,
     * tidak menabrak kode wahana lama.
     */
    public function nextKodeGate(int $merchantId): int
    {
        $max = ProductSector::query()
            ->where('merchant_id', $merchantId)
            ->max('kode_gate');

        $candidate = max(1, ((int) $max) + 1);

        // ⭐ Anti-bentrok: cek ulang (data lama bisa punya nomor lebih besar
        //   dari max, mis. dihapus lalu dipakai lagi).
        while (ProductSector::query()
            ->where('merchant_id', $merchantId)
            ->where('kode_gate', $candidate)
            ->exists()) {
            $candidate++;
        }

        return $candidate;
    }

    /**
     * ⭐ `product_code` berikutnya untuk merchant ini (wajib unique).
     *
     * Format: `WHA-<3 digit>`. Wahana lama (kode acak hex) tidak interferes
     * karena prefix berbeda.
     */
    public function nextProductCode(int $merchantId): string
    {
        $used = Product::query()
            ->where('merchant_id', $merchantId)
            ->where('code', 'like', 'WHA-%')
            ->pluck('code')
            ->all();

        $highest = 0;

        foreach ($used as $code) {
            if (preg_match('/^WHA-(\d+)$/', (string) $code, $m)) {
                $highest = max($highest, (int) $m[1]);
            }
        }

        $candidate = $highest + 1;

        while (in_array('WHA-'.str_pad((string) $candidate, 3, '0', STR_PAD_LEFT), $used, true)) {
            $candidate++;
        }

        return 'WHA-'.str_pad((string) $candidate, 3, '0', STR_PAD_LEFT);
    }

    /**
     * ⭐ Prefix `terminal_code` dari tipe terminal.
     *
     * ⚠️ `terminal_types.code` itu **ANGKA** (wire contract existing:
     *    EDC=1, Gate=2, POS=4, Kiosk=5, Locker=6, Dashboard=7) ⇒ JANGAN
     *    dipakai sebagai prefix (hasilnya `2-01`, bukan `GTE-01`).
     *    Label human ada di `terminal_types.name` ⇒ dipakai ini.
     */
    public function terminalCodePrefix(string $typeName): string
    {
        $normalized = strtoupper(preg_replace('/[^A-Za-z0-9]/', '', $typeName) ?: '');

        return match ($normalized) {
            'GATE' => 'GTE',
            'LOKET' => 'LOK',
            'EDC' => 'EDC',
            'POS' => 'POS',
            'KIOSK' => 'KSK',
            'LOCKER' => 'LCK',
            'DASHBOARD' => 'DSH',
            default => substr($normalized !== '' ? $normalized : 'TRM', 0, 3),
        };
    }

    /**
     * ⭐ `terminal_code` berikutnya untuk merchant ini.
     *
     * Format: `<PREFIX>-<2 digit ke-N>`, contoh `GTE-01`, `GTE-02`.
     *
     * @param string $typePrefix prefix tipe terminal (mis. `GTE` untuk Gate).
     *                            Kalau kosong ⇒ `TRM`.
     */
    public function nextTerminalCode(int $merchantId, string $typePrefix = 'TRM'): string
    {
        $prefix = strtoupper(preg_replace('/[^A-Za-z0-9]/', '', $typePrefix) ?: 'TRM');

        $used = Terminal::query()
            ->where('merchant_id', $merchantId)
            ->where('terminal_code', 'like', $prefix.'-%')
            ->pluck('terminal_code')
            ->all();

        $highest = 0;

        foreach ($used as $code) {
            if (preg_match('/^'.preg_quote($prefix, '/').'-(\d+)$/', (string) $code, $m)) {
                $highest = max($highest, (int) $m[1]);
            }
        }

        $candidate = $highest + 1;

        // ⭐ Anti-bentrok: prefix sama, nomor beda tetap bentrok.
        while (in_array($prefix.'-'.str_pad((string) $candidate, 2, '0', STR_PAD_LEFT), $used, true)) {
            $candidate++;
        }

        return $prefix.'-'.str_pad((string) $candidate, 2, '0', STR_PAD_LEFT);
    }
}
