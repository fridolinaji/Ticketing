<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Factories\HasFactory;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\SoftDeletes;

/** Merchant = tenant/site. Satu tenant = satu site (Ec opark). */
class Merchant extends Model
{
    use HasFactory, SoftDeletes;

    protected $table = 'merchants';
    protected $fillable = ['code','name','legal_name','tax_number','address','phone','email','logo_url','invoice_logo_url','active'];
    protected function casts(): array { return ['active' => 'boolean']; }

    public function outlets() { return $this->hasMany(Outlet::class); }
    public function licenses() { return $this->hasMany(License::class); }
    public function users() { return $this->hasMany(User::class); }
}
