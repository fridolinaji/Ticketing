<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

/**
 * ⭐ M10 — TABEL TIKET & KREDENSIAL DEVICE (ADDITIF, tidak mengubah tabel existing).
 *
 * ⚠️ Gap skema yang ditemukan saat membangun API Gate:
 *   Skema hasil ACC (47 tabel) TIDAK memiliki tabel tiket, padahal alur utama
 *   sistem = beli tiket -> dapat QR -> scan di gerbang -> main -> keluar.
 *   `card_transactions.transaction_type='redeem'` hanya memodelkan alur KARTU,
 *   bukan tiket QR. Modifikasi tabel existing Forbidden; jadi tabel baru.
 *
 * Tabel:
 *  - tickets           : tiket admisi per sesi/wahana, dipindai lewat QR
 *  - ticket_usages     : jejak audit tiap aksi gate (inquiry/redeem/exit/reject)
 *  - device_credentials: kredensial device per terminal (token hash, sn, imei)
 */
return new class extends Migration
{
    public function up(): void
    {
        Schema::create('tickets', function (Blueprint $table) {
            $table->bigIncrements('id');
            $table->unsignedBigInteger('merchant_id');
            $table->unsignedBigInteger('product_id')->nullable();
            $table->unsignedBigInteger('outlet_id')->nullable();
            $table->unsignedBigInteger('terminal_id')->nullable();
            // ⭐ Sesi wahana di sistem existing direpresentasikan oleh
            // product_sectors (produk x kode_gate x quota_number) + gate_sectors.
            // Tabel `sessions` adalah session Laravel, BUKAN sesi wahana.
            $table->unsignedBigInteger('product_sector_id')->nullable();

            // Isi QR yang discan device. Opaque string, bukan integer.
            $table->string('ticket_no', 128);
            $table->text('qr_payload')->nullable();

            // Uang = integer minor unit (tidak boleh float).
            $table->bigInteger('amount')->default(0);

            $table->timestampTz('purchased_at')->nullable();
            $table->timestampTz('expired_at')->nullable();
            $table->timestampTz('redeemed_at')->nullable();
            $table->timestampTz('exited_at')->nullable();

            $table->string('status', 20)->default('active');
            $table->timestampTz('created_at')->default(now());
            $table->timestampTz('updated_at')->default(now());
            $table->timestampTz('deleted_at')->nullable();

            $table->unique(['merchant_id', 'ticket_no']);
            $table->index(['merchant_id', 'status']);
            $table->index(['terminal_id', 'redeemed_at']);

            $table->foreign('merchant_id')->references('id')->on('merchants')->cascadeOnDelete();
            $table->foreign('product_id')->references('id')->on('products')->nullOnDelete();
            $table->foreign('outlet_id')->references('id')->on('outlets')->nullOnDelete();
            $table->foreign('product_sector_id')->references('id')->on('product_sectors')->nullOnDelete();
            $table->foreign('terminal_id')->references('id')->on('terminals')->nullOnDelete();
        });

        Schema::create('ticket_usages', function (Blueprint $table) {
            $table->bigIncrements('id');
            $table->unsignedBigInteger('merchant_id');
            $table->unsignedBigInteger('ticket_id');
            $table->unsignedBigInteger('terminal_id')->nullable();
            $table->string('action', 20);
            $table->timestampTz('occurred_at')->default(now());
            $table->text('raw_data')->nullable();
            $table->string('device_id', 128)->nullable();
            $table->timestampTz('created_at')->default(now());

            $table->index(['merchant_id', 'occurred_at']);
            $table->index(['ticket_id', 'action']);

            $table->foreign('merchant_id')->references('id')->on('merchants')->cascadeOnDelete();
            $table->foreign('ticket_id')->references('id')->on('tickets')->cascadeOnDelete();
            $table->foreign('terminal_id')->references('id')->on('terminals')->nullOnDelete();
        });

        Schema::create('device_credentials', function (Blueprint $table) {
            $table->bigIncrements('id');
            $table->unsignedBigInteger('merchant_id');
            $table->unsignedBigInteger('terminal_id')->nullable();
            $table->string('terminal_code', 64);

            // Token disimpan HASH, tidak pernah plaintext.
            $table->string('token_hash', 255)->nullable();
            // debug_token dikembalikan ke device saat provisioning.
            $table->string('debug_token', 255)->nullable();

            $table->string('sn', 128)->nullable();
            $table->string('imei', 32)->nullable();
            $table->boolean('enable_mdd_card')->default(false);
            $table->timestampTz('last_seen_at')->nullable();
            $table->timestampTz('created_at')->default(now());
            $table->timestampTz('updated_at')->default(now());

            $table->unique(['merchant_id', 'terminal_code']);
            $table->foreign('merchant_id')->references('id')->on('merchants')->cascadeOnDelete();
            $table->foreign('terminal_id')->references('id')->on('terminals')->cascadeOnDelete();
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('device_credentials');
        Schema::dropIfExists('ticket_usages');
        Schema::dropIfExists('tickets');
    }
};
