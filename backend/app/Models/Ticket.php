<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Factories\HasFactory;
use Illuminate\Database\Eloquent\Model;

/**
 * Tiket admisi (QR). Dibaca device gate saat scan.
 *
 * ⭐ Format datetime ke device WAJIB `Y-m-d H:i:s`
 * (SimpleDateFormat("yyyy-MM-dd HH:mm:ss") di APK gate).
 */
class Ticket extends Model
{
    use HasFactory;

    protected $table = 'tickets';

    protected $fillable = [
        'merchant_id', 'product_id', 'product_sector_id', 'outlet_id', 'terminal_id',
        'ticket_no', 'qr_payload', 'amount',
        'purchased_at', 'expired_at', 'redeemed_at', 'exited_at', 'status',
    ];

    protected $casts = [
        'amount'       => 'integer',
        'purchased_at' => 'datetime',
        'expired_at'   => 'datetime',
        'redeemed_at'  => 'datetime',
        'exited_at'    => 'datetime',
    ];

    public function merchant()  { return $this->belongsTo(Merchant::class); }
    public function product()   { return $this->belongsTo(Product::class); }
    public function sector()    { return $this->belongsTo(ProductSector::class, 'product_sector_id'); }
    public function terminal()  { return $this->belongsTo(Terminal::class); }
    public function usages()    { return $this->hasMany(TicketUsage::class); }

    /** Bentuk payload untuk device (nama field PERSIS seperti di APK). */
    public function toDolanPayload(): array
    {
        $fmt = config('gate.datetime_format', 'Y-m-d H:i:s');

        return [
            'ticket_no'   => (string) $this->ticket_no,
            'terminal'    => (string) ($this->terminal->terminal_code ?? ''),
            'expired_at'  => $this->expired_at?->format($fmt) ?? '',
            'redeemed_at' => $this->redeemed_at?->format($fmt) ?? '',
            'exited_at'   => $this->exited_at?->format($fmt) ?? '',
        ];
    }
}
