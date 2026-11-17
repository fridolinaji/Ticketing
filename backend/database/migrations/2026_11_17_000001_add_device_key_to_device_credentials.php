<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

/**
 * ⭐ Tambah kanal key ceremony per-device.
 *
 * Setiap device (gate/loket) punya **shared key 24 byte sendiri** yang
 * dipakai sebagai kunci 3DES untuk mengenkripsi `debug_response`.
 *
 * ⚠️ ALASAN (hasil reverse engineering `libnative-lib.so`):
 *   - `setRandom(seed)` menyimpan 24 byte seed apa adanya = KUNCI 3DES
 *   - `getKeyJNI()` mengembalikan kunci itu
 *   - `getDataJNI()` mengembalikan plaintext yang dienkripsi
 *
 * ⇒ Kontrak key ceremony yang benar:
 *   1. Device punya shared key 24 byte (dipasang saat provisioning)
 *   2. Server mengenkripsi runtime key + payload dengan shared key device
 *   3. Device mendekripsi → dapat runtime key → `setRandom(runtime key)`
 *      → runtime key itulah yang dipakai untuk enkripsi/dekripsi KARTU
 *
 * ⭐ Shared key TIDAK pernah travels di network, dan TIDAK disimpan plaintext
 *   di database — disimpan terenkripsi dengan master key server
 *   (`KeyMaterial::key()`).
 */
return new class extends Migration
{
    public function up(): void
    {
        Schema::table('device_credentials', function (Blueprint $table) {
            if (! Schema::hasColumn('device_credentials', 'device_key_ciphertext')) {
                // ⭐ 3DES(masterKey, iv, deviceKey) → 24 byte (deviceKey = 24 byte)
                $table->string('device_key_ciphertext', 128)->nullable()
                    ->comment('Shared key device terenkripsi (3DES) untuk key ceremony');
            }

            if (! Schema::hasColumn('device_credentials', 'device_key_provisioned_at')) {
                $table->timestampTz('device_key_provisioned_at')->nullable()
                    ->comment('Waktu shared key device dibuat');
            }
        });
    }

    public function down(): void
    {
        Schema::table('device_credentials', function (Blueprint $table) {
            $table->dropColumn(['device_key_ciphertext', 'device_key_provisioned_at']);
        });
    }
};
