<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\SoftDeletes;

class Terminal extends Model
{
    use SoftDeletes;

    protected $table = 'terminals';
    protected $fillable = ['merchant_id','outlet_id','terminal_type_id','code','name','status','location','last_seen_at','meta'];
    protected function casts(): array {
        return ['last_seen_at' => 'datetime', 'meta' => 'array'];
    }
    public function merchant() { return $this->belongsTo(Merchant::class); }
    public function outlet() { return $this->belongsTo(Outlet::class); }
    public function terminalType() { return $this->belongsTo(TerminalType::class); }
}
