<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Factories\HasFactory;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\SoftDeletes;

/**
 * Kartu MIFARE pelanggan.
 *
 * ⭐ KARTU = SUMBER KEBENARAN SALDO. Kolom `balance_cached` hanya cache;
 *    ledger kebenaran ada di `card_transactions`.
 */
class Card extends Model
{
    use HasFactory, SoftDeletes;

    protected $table = 'cards';

    protected $fillable = [
        'merchant_id', 'card_uid', 'card_number', 'reg_db', 'bank_type', 'card_type',
        'member_id', 'deposit_amount', 'card_expirity', 'ticket_expirity',
        'is_block', 'status', 'balance_cached', 'last_sync_at', 'registered_at',
    ];

    protected $casts = [
        'merchant_id'     => 'integer',
        'bank_type'       => 'integer',
        'card_type'       => 'integer',
        'member_id'       => 'integer',
        'deposit_amount'  => 'integer',
        'is_block'        => 'boolean',
        'balance_cached'  => 'integer',
        'last_sync_at'    => 'datetime',
        'registered_at'   => 'datetime',
    ];

    public function merchant()     { return $this->belongsTo(Merchant::class); }
    public function transactions() { return $this->hasMany(CardTransaction::class); }
    public function histories()    { return $this->hasMany(CardHistory::class); }
    public function balances()     { return $this->hasOne(CardBalance::class); }
    public function gateBalances() { return $this->hasMany(CardGateBalance::class); }

    /**
     * Saldo terotorisasi untuk gate tertentu, atau agregat display jika null.
     * Sebelum ada bucket per-gate, tetap kompatibel dengan ledger legacy.
     */
    public function currentBalance(?int $kodeGate = null): int
    {
        if ($kodeGate !== null) {
            return CardGateBalance::balanceOf((int) $this->id, $kodeGate);
        }

        $gateBalances = CardGateBalance::query()->where('card_id', (int) $this->id);
        if ($gateBalances->exists()) {
            return (int) $gateBalances->sum('last_balance');
        }

        $last = $this->transactions()->orderByDesc('id')->value('last_balance');

        return $last !== null ? (int) $last : (int) $this->balance_cached;
    }

    /**
     * ⭐ Saldo per-gate untuk ditampilkan (D1).
     *
     * @return list<array{kode_gate:int,balance:int}>
     */
    public function gateBalancesPayload(): array
    {
        return $this->gateBalances()
            ->orderBy('kode_gate')
            ->get(['kode_gate', 'last_balance'])
            ->map(fn ($b) => [
                'kode_gate' => (int) $b->kode_gate,
                'balance'   => (int) $b->last_balance,
            ])
            ->all();
    }

    /** Ubah tanggal (Y-m-d / Y-m-d H:i:s) menjadi epoch detik sebagai String. */
    private function epochSeconds(?string $date): string
    {
        if ($date === null || $date === '') {
            return '';
        }
        try {
            return (string) \Illuminate\Support\Carbon::parse($date)->timestamp;
        } catch (\Throwable) {
            return '';
        }
    }

    /** Bentuk `ValidationCardData` untuk device (tipe wire String, bool apa adanya). */
    public function toValidationPayload(): array
    {
        // ⭐ Nama field wire PERSIS @SerializedName di model Kotlin APK.
        return [
            'bin'                  => (string) ($this->bank_type ?? ''),
            // ⭐ "epoch" -> nilai epoch (detik), bukan tanggal.
            'card_expirity_epoch'  => $this->epochSeconds($this->card_expirity),
            'card_extend_expirity' => (string) ($this->ticket_expirity ?? ''),
            'card_number'          => (string) ($this->card_number ?? ''),
            'card_uid'             => (string) $this->card_uid,
            // ⭐⭐⭐ SALDO PREPAID (bukan deposit sewa).
            //
            // `deposit_amount` = uang jaminan/rekening sewa (dipakai modul
            // Library) dan selalu 0 untuk kartu prepaid ⇒ LOKET menampilkan
            // "Saldo: Rp0" padahal kartu berisi 75.000 (bukti tablet T2mini,
            // 10 Des 2026).
            //
            // Kontrak wire vendor memakai nama `card_deposit_amount` untuk
            // SALDO kartu ⇒ isi dengan `balance_cached` (saldo prepaid).
            // `deposit_amount` di DB **tidak diubah** — tetap 0 & tetap
            // dipakai modul Library/rekening.
            'card_deposit_amount'  => (string) $this->balance_cached,
            // ⭐ Alias eksplisit — dibaca LOKET untuk panel "Saldo:".
            'card_balance'         => (string) $this->balance_cached,
            // ⭐⭐ SALDO PER-GATE (Fase 4 butir 7) — device/loket perlu
            //   tahu saldo tiap wahana, bukan cuma total.
            //   ⚠️ `kode_gate = 0` = bucket "belum dialokasikan" (backfill
            //   Fase 6) — TETAP dikirim supaya nilainya tidak "hilang".
            'gate_balances'        => $this->gateBalancesPayload(),
            'is_block'             => (bool) $this->is_block,
            'is_exists'            => true,
            'is_suspect'           => false,
        ];
    }
}
