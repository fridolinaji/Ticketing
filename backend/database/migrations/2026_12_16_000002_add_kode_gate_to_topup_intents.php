<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Schema;

/**
 * ⭐ FASE 4 — `topup_intents.kode_gate` (binding gate saat inquiry).
 *
 * Plan induk: `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md`
 * §Fase 4 butir 4 + §10.1 O1 (top-up 2 fase mengikat gate).
 *
 * ⚠️ **Kenapa kolom ini perlu** (bukan "simpan di tempat lain"):
 *   Alur top-up 2 fase — inquiry (fase 1) → confirm (fase 2). Gate yang
 *   dipilih di inquiry **WAJIB** diikat di baris intent, karena:
 *   1. confirm bisa datang dari request/device BERBEDA;
 *   2. tanpa binding, confirm tidak tahu gate mana yang di-top-up ⇒
 *      saldo masuk bucket yang salah ⇒ uang hilang (D4).
 *
 * ⚠️ **Additive & nullable** — tidak mengubah PK/DDL lain, `down()` drop kolom.
 *   Kolom nullable ⇒ baris lama (intent sebelum migrasi) tetap valid.
 */
return new class extends Migration
{
    public function up(): void
    {
        if (! Schema::hasColumn('topup_intents', 'kode_gate')) {
            Schema::table('topup_intents', function ($table) {
                $table->integer('kode_gate')->nullable()->after('card_number');
            });
        }
    }

    public function down(): void
    {
        if (Schema::hasColumn('topup_intents', 'kode_gate')) {
            Schema::table('topup_intents', function ($table) {
                $table->dropColumn('kode_gate');
            });
        }
    }
};
