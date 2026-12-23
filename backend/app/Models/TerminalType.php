<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

/**
 * Tipe terminal. `code` memakai angka dari sistem existing (wire contract):
 * EDC=1, Gate=2, **Loket=3**, POS=4, Kiosk=5, Locker=6, Dashboard=7
 *
 * ⭐ code 3 (Loket) memang DILOMPATI seeder — slot itu dari awal disediakan
 * untuk tipe kasir. 23 Des 2026 (Opsi B) slot itu diisi supaya terminal kasir
 * punya tipe sendiri (sebelumnya dipaksa memakai POS ⇒ tak bisa dapat kode pairing).
 */
class TerminalType extends Model
{
    /** Wire contract: Gate = gerbang wahana. */
    public const CODE_GATE = '2';

    /** Wire contract: Loket = alat kasir. */
    public const CODE_LOKET = '3';

    /** Tabel ini tidak memiliki created_at/updated_at. */
    public $timestamps = false;
    /** Tabel ini tidak memiliki created_at/updated_at. */
    protected $table = 'terminal_types';
    protected $fillable = ['code','name'];
    public function terminals() { return $this->hasMany(Terminal::class); }

    /**
     * ⭐ Terminal yang boleh fooled dengan kode pairing device: **Gate & Loket**.
     *
     * Gate = gerbang wahana, Loket = alat kasir. Keduanya device yang
     * menjalankan aplikasi Ticketing dan butuh alur pairing P-A.
     *
     * POS/Kiosk/EDC/Locker/Dashboard TIDAK: alat itu bukan device Ticketing,
     * dan membukanya membuat "kode pairing bisa untuk apa saja".
     *
     * @param  string|null  $name  `terminal_types.name` (mis. "Gate", "Loket")
     * @param  string|null  $code  `terminal_types.code` (wire contract: "2", "3")
     */
    public static function isGateOrLoket(?string $name, ?string $code): bool
    {
        $n = strtolower(trim((string) $name));
        $c = (string) $code;

        return $n === 'gate' || $c === self::CODE_GATE
            || $n === 'loket' || $c === self::CODE_LOKET;
    }
}
