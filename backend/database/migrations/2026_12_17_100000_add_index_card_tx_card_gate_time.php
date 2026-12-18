<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

/**
 * ⭐ FASE 1 (kartu token UID) — index pendukung guard anti-double-scan.
 *
 * ⭐ Additive & reversible: tidak mengubah DDL tabel existing, tidak
 *   memutasikan data. `down()` cukup drop index ⇒ rollback tanpa restore
 *   backup (Hard Rule 12 tidak terpicu).
 *
 * ⭐ Query yang didukung: "tap terakhir kartu ini di gate ini kapan?"
 *   → `WHERE card_id = ? AND kode_gate = ? AND transaction_type = 'deduct'
 *      ORDER BY created_at DESC LIMIT 1`
 */
return new class extends Migration
{
    public function up(): void
    {
        Schema::table('card_transactions', function (Blueprint $table) {
            $table->index(
                ['card_id', 'kode_gate', 'created_at'],
                'ix_card_tx_card_gate_time'
            );
        });
    }

    public function down(): void
    {
        Schema::table('card_transactions', function (Blueprint $table) {
            $table->dropIndex('ix_card_tx_card_gate_time');
        });
    }
};
