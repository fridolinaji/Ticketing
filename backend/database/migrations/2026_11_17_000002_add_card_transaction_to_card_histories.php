<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

/**
 * ⭐ Relasi `card_histories` -> `card_transactions`.
 *
 * ⭐ Tanpa ini, `trx_desc` pada riwayat kartu (field `DataCard.trx_desc`
 * di kontrak APK existing) tidak bisa ditelusuri ke baris ledger yang
 * tepat — riwayat kartu hanya punya salinan saldo, tanpa penanda transaksi.
 *
 * ⭐ Nullable (kolom lama tetap valid) + FK SET NULL supaya void/hapus
 * transaksi tidak merusak riwayat.
 */
return new class extends Migration
{
    public function up(): void
    {
        Schema::table('card_histories', function (Blueprint $table) {
            $table->unsignedBigInteger('card_transaction_id')->nullable()->after('card_id');

            $table->foreign('card_transaction_id')
                ->references('id')
                ->on('card_transactions')
                ->nullOnDelete();
        });
    }

    public function down(): void
    {
        Schema::table('card_histories', function (Blueprint $table) {
            $table->dropForeign(['card_transaction_id']);
            $table->dropColumn('card_transaction_id');
        });
    }
};
