<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\SoftDeletes;

class Outlet extends Model
{
    use SoftDeletes;

    protected $table = 'outlets';
    protected $fillable = ['merchant_id','outlet_type_id','code','name','address','phone','operational_time','terminal_idle_setting','active'];
    protected function casts(): array {
        return ['active' => 'boolean', 'operational_time' => 'datetime:H:i'];
    }
    public function merchant() { return $this->belongsTo(Merchant::class); }
    public function users() { return $this->hasMany(User::class); }
}
