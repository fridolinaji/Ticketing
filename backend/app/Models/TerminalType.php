<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

/**
 * Tipe terminal. `code` memakai angka dari sistem existing (wire contract):
 * EDC=1, Gate=2, POS=4, Kiosk=5, Locker=6, Dashboard=7
 */
class TerminalType extends Model
{
    /** Tabel ini tidak memiliki created_at/updated_at. */
    public $timestamps = false;
    /** Tabel ini tidak memiliki created_at/updated_at. */
    protected $table = 'terminal_types';
    protected $fillable = ['code','name'];
    public function terminals() { return $this->hasMany(Terminal::class); }
}
