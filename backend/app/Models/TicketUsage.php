<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

/** Jejak audit setiap aksi gate terhadap sebuah tiket. */
class TicketUsage extends Model
{
    protected $table = 'ticket_usages';

    public $timestamps = false;

    protected $fillable = [
        'merchant_id', 'ticket_id', 'terminal_id',
        'action', 'occurred_at', 'raw_data', 'device_id',
    ];

    protected $casts = [
        'occurred_at' => 'datetime',
    ];

    public function ticket()   { return $this->belongsTo(Ticket::class); }
    public function terminal() { return $this->belongsTo(Terminal::class); }
}
