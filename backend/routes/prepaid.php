<?php

use App\Http\Controllers\Api\Prepaid\PrepaidController;
use Illuminate\Support\Facades\Route;

/*
|--------------------------------------------------------------------------
| Route API prepaid / loket
|--------------------------------------------------------------------------
| ⭐ Path PERSIS seperti yang dipanggil APK loket existing — agar flow
|    perangkat lama tetap bisa dipakai saat transisi.
*/

Route::prefix('api/v1')->group(function () {
    // ⭐ Endpoint BACA — tetap terbuka (backward compatible).
    // Top-up 2 fase
    Route::post('/topup-amount-list', [PrepaidController::class, 'amountList']);

    // Referensi
    Route::post('/get-block-list',      [PrepaidController::class, 'blockList']);

    // ⭐⭐⭐ Top-up 2 fase & transaksi — WAJIB device-auth.
    //
    // TEMUAN KEAMANAN P0 (17 Des 2026, curl nyata):
    //   `POST /api/v1/deduct` TANPA token diproses sampai "Card not found"
    //   (HTTP 200, code=65488) ⇒ auth TIDAK dicek sama sekali.
    //
    // ⚠️ BACKWARD COMPATIBILITY — BUKAN device.auth, TAPI vendor-session:
    //
    //   ⛔ APK loket existing di lapangan (`com.mdd.dolan_tablet` v2.0.54)
    //      **TIDAK** mengirim device token. Bukti dari DEX vendor
    //      (17 Des 2026, `TopupInquiryRequest`/`DeductPrepaidRequest`):
    //      field yang dikirim hanya `amount, bid, cardNumber,
    //      deviceTimestamp, outletId, persoReff, prevBalance, reffNo,
    //      requestTimestamp, tid, username` — TIDAK ADA `debug_token`.
    //      `X-Device-Token` juga tidak ada di kedua DEX vendor.
    //      ⇒ memasang `device.auth` di sini **PASTI break** perangkat
    //      yang sedang dipakai pelanggan.
    //
    //   ⇒ Solusi: proteksi lewat **middleware `vendor.device`** yang
    //     mewajibkan identitas perangkat **dan** memverifikasi merchant
    //     dari mapping server (bukan dari payload `mid`/`bid`).
    //     Lihat `AuthenticateVendorDevice`.
    // ⭐⭐⭐ F8.3 — PROTEKSI LISENSI DI JALUR UANG.
    //
    //   ⭐ Semua endpoint yang mengubah SALDO / transaksi WAJIB lolos kontrol
    //   lisensi. Tanpa ini, lisensi kedaluwarsa masih bisa:top-up dari APK
    //   Loket (POST /api/v1/topup-confirm) — proteksi pembayaran hanya
    //   berlaku di panel admin, tapi uangnya masuk lewat device.
    //
    //   ⚠️ Hanya endpoint TULIS yang diberi `license`:
    //   - `topup-amount-list`, `get-block-list`, `card-validation` = BACA
    //     → tetap terbuka supaya UI APK tidak error total (read & export
    //       tetap boleh, sesuai aturan lisensi).
    //
    //   ⭐ Middleware lisensi resolve merchant dari atribut `prepaid_merchant`
    //   (diisi `vendor.device` dari mapping terminal server), jadi tidak ada
    //   celah cross-tenant.
    //
    //   ⭐⭐ PENTING: `vendor.device` DAN `license` digabung pada route yang
    //   SAMA. Mendaftarkan route yang sama dua kali = route pertama menang,
    //   sehingga `license` tidak pernah tereksekusi.
    Route::middleware(['vendor.device', 'license'])->group(function () {
        Route::post('/topup-inquiry',  [PrepaidController::class, 'inquiry']);
        Route::post('/topup-confirm',  [PrepaidController::class, 'confirm']);
        Route::post('/deduct',         [PrepaidController::class, 'deduct']);
        Route::post('/pos/refund',     [PrepaidController::class, 'refund']);
    });

    // ⭐ BACA saja (card-validation) — tidak diberi middleware `license`:
    //   read tetap boleh apa pun status lisensi.
    Route::middleware('vendor.device')->group(function () {
        Route::post('/card-validation',[PrepaidController::class, 'cardValidation']);
    });

    // ⭐ Registrasi kartu dari device LOKET. WAJIB device-auth: merchant
    //   diambil dari terminal device, bukan dari payload ⇒ tidak ada
    //   permukaan cross-tenant (device A tidak bisa daftar kartu ke
    //   merchant B).
    // ⭐ F8.3 — juga dilindungi lisensi: registrasi kartu = operasi tulis.
    Route::post('/card/register',        [PrepaidController::class, 'registerCard'])
        ->middleware(['device.auth', 'license']);
    // ⭐ Key ceremony WAJIB device-auth: sertifikat kunci memakai shared key
    //   milik device itu sendiri (24 byte). Tanpa kredensial → state PENDING,
    //   bukan berpura-pura sukses.
    Route::post('/key-ceremony',        [PrepaidController::class, 'keyCeremony'])
        ->middleware('device.auth');

    // Pembacaan tambahan
    Route::post('/dolan/v1/edc/card-history',        [PrepaidController::class, 'cardHistory']);
    Route::post('/dolan/v1/terminal/product-code',   [PrepaidController::class, 'terminalProductCode']);
    Route::post('/dolan/v1/diagnostic',               [PrepaidController::class, 'diagnostic']);
});
