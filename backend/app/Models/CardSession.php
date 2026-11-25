<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

/**
 * ⭐ F8.4 — Sesi pembacaan kartu di gerbang.
 *
 * ⭐ Tabel `card_sessions` **sudah ada** (migration
 * `0001_01_01_000004_create_card.php`) dan **report-nya sudah ada**
 * (`App\Http\Controllers\Api\Report\CardController::cardSessionReport`).
 * Yang belum ada sebelumnya: **model** ini.
 *
 * ⭐ "Sesi" = satu Episode interaksi kartu di sebuah terminal:
 *   - `initial_balance` — saldo kartu saat sesi dibuka
 *   - `last_balance`    — saldo kartu saat sesi ditutup
 *   - `diff`            — `last_balance - initial_balance` (bukan-absolut,
 *                         jadi negatif kalau saldo berkurang)
 *   - `session_id`      — UNIQUE per `(merchant_id, session_id)` ⇒ payload
 *                         yang terkirim ulang (offline sync) tidak menduplikasi
 *   - `acak`            — nonce anti-replay
 *
 * @property int $id
 * @property int $merchant_id
 * @property int $card_id
 * @property int|null $terminal_id
 * @property int|null $gate_id
 * @property string $session_id
 * @property string|null $reader_date
 * @property \Illuminate\Support\Carbon|null $request_timestamp
 * @property int $initial_balance
 * @property int $last_balance
 * @property int $diff
 * @property int|null $acak
 */
class CardSession extends Model
{
    protected $table = 'card_sessions';

    // ⭐ Tabel `card_sessions` TIDAK punya kolom `updated_at` (hanya `synced_at`).
    public $timestamps = false;

    protected $fillable = [
        'merchant_id', 'card_id', 'terminal_id', 'gate_id',
        'session_id', 'reader_date', 'request_timestamp',
        'initial_balance', 'last_balance', 'diff', 'acak',
        'synced_at',
    ];

    protected $casts = [
        'merchant_id'      => 'integer',
        'card_id'          => 'integer',
        'terminal_id'      => 'integer',
        'gate_id'          => 'integer',
        'request_timestamp'=> 'datetime',
        'initial_balance'  => 'integer',
        'last_balance'     => 'integer',
        'diff'             => 'integer',
        'acak'             => 'integer',
        'synced_at'        => 'datetime',
    ];

    public function card()     { return $this->belongsTo(Card::class); }
    public function terminal() { return $this->belongsTo(Terminal::class, 'terminal_id'); }
    public function gate()     { return $this->belongsTo(Terminal::class, 'gate_id'); }
    public function merchant() { return $this->belongsTo(Merchant::class); }
}
