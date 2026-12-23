#!/usr/bin/env php
<?php
/**
 * provision-device.php — Provisioning kredensial device (LOKET) di server klien Windows.
 *
 * Dipakai operator/teknisi saat menyiapkan tablet LOKET (kasir).
 * APK LOKET memakai layar setup LEGACY (manual): Base URL, Merchant ID,
 * Kode Terminal, Device Token, SN, Shared Key, Device ID.
 * Kredensialnya TIDAK bisa dibuat dari panel admin (panel Device read-only),
 * jadi skrip ini yang menghasilkannya.
 *
 * ⭐ Bedakan dengan GATE:
 *   - GATE  → pairing otomatis via "Kode pairing" (6 digit, 15 menit, sekali pakai).
 *   - LOKET → provisioning manual lewat skrip ini.
 *
 * Pemakaian (PowerShell di server):
 *   cd D:\Aplikasi\Ticketing\app
 *   ..\php\php.exe provision-device.php --code=LOKET-01 --name="Loket Kasir 01" \
 *       --type=POS --sn=TN03201E40007
 *
 * Output: Device Token + Shared Key (48 hex) → tempel di layar setup tablet LOKET.
 *
 * ⚠  Device Token & Shared Key = KREDENSIAL. Jangan difoto, jangan dikirim via chat/email.
 * ⚠  Kode terminal baru membuat terminal + credential baru.
 * ⚠  Bila credential untuk kode itu sudah ada, skrip berhenti tanpa perubahan.
 *     Tambahkan --rotate=1 hanya jika perangkat memang diganti; token lama akan mati.
 */

require __DIR__.'/vendor/autoload.php';
$app = require_once __DIR__.'/bootstrap/app.php';
$kernel = $app->make(Illuminate\Contracts\Console\Kernel::class);
$kernel->bootstrap();

use App\Models\{Merchant, Terminal, TerminalType, DeviceCredential};
use App\Services\Gate\DeviceKeyService;
use Illuminate\Support\Facades\{DB, Hash};
use Illuminate\Support\Str;

function out(string $s): void { echo $s.PHP_EOL; }
function die_err(string $s): void { out('ERROR: '.$s); exit(1); }

// ── Parse argumen ────────────────────────────────────────────────────────────
$opt = [];
foreach (array_slice($argv, 1) as $arg) {
    if (preg_match('/^--([a-z_]+)(?:=(.*))?$/i', $arg, $m)) {
        $opt[strtolower($m[1])] = isset($m[2]) ? trim($m[2], "\"'") : '1';
    }
}

$code = $opt['code'] ?? '';
$name = $opt['name'] ?? '';
$type = strtoupper($opt['type'] ?? 'POS');
$sn   = $opt['sn'] ?? '';
$rotate = in_array(strtolower($opt['rotate'] ?? ''), ['1', 'true', 'yes'], true);

if ($code === '') { die_err('--code wajib diisi (contoh: LOKET-01).'); }
if ($name === '') { die_err('--name wajib diisi (contoh: "Loket Kasir 01").'); }
if ($sn   === '') { die_err('--sn wajib diisi (serial number tablet).'); }

$typeCodes = ['POS' => '4', 'EDC' => '1', 'GATE' => '2', 'LOKET' => '3'];
if (! isset($typeCodes[$type])) {
    die_err('--type harus salah satu dari: POS, EDC, GATE, LOKET.');
}

$merchant = Merchant::first();
if (! $merchant) { die_err('Merchant tidak ditemukan — jalankan seeder dulu.'); }

$typeModel = TerminalType::where('code', $typeCodes[$type])->first();
if (! $typeModel) { die_err("Tipe terminal '{$type}' tidak ditemukan."); }

// Fail closed: jangan diam-diam mengubah jenis terminal atau mematikan
// kredensial yang mungkin sedang dipakai perangkat lama.
$existingTerminal = Terminal::query()
    ->where('merchant_id', $merchant->id)
    ->where('terminal_code', $code)
    ->first();
if ($existingTerminal && (int) $existingTerminal->terminal_type_id !== (int) $typeModel->id) {
    die_err("Kode terminal '{$code}' sudah dipakai tipe lain. Gunakan --code baru; jangan menimpa terminal yang sedang dipakai.");
}
$existingCredential = DeviceCredential::query()
    ->where('merchant_id', $merchant->id)
    ->where('terminal_code', $code)
    ->first();
if ($existingCredential && ! $rotate) {
    die_err("Kredensial untuk '{$code}' sudah ada. Tidak ada perubahan. Jika memang mengganti perangkat dan ingin mematikan token lama, jalankan ulang dengan --rotate=1.");
}

// ── Terminal + credential (satu transaksi; rotasi harus eksplisit) ───────────
try {
    DB::transaction(function () use ($merchant, $typeModel, $code, $name, $sn, $rotate, &$terminal, &$token) {
        $terminal = Terminal::query()
            ->where('merchant_id', $merchant->id)
            ->where('terminal_code', $code)
            ->lockForUpdate()
            ->first();

        if ($terminal && (int) $terminal->terminal_type_id !== (int) $typeModel->id) {
            throw new \RuntimeException("Kode terminal '{$code}' sudah dipakai tipe lain. Gunakan --code baru; jangan menimpa terminal yang sedang dipakai.");
        }

        $credential = DeviceCredential::query()
            ->where('merchant_id', $merchant->id)
            ->where('terminal_code', $code)
            ->lockForUpdate()
            ->first();
        if ($credential && ! $rotate) {
            throw new \RuntimeException("Kredensial untuk '{$code}' sudah ada. Tidak ada perubahan. Jika memang mengganti perangkat dan ingin mematikan token lama, jalankan ulang dengan --rotate=1.");
        }

        if (! $terminal) {
            $terminal = new Terminal();
            $terminal->merchant_id      = $merchant->id;
            $terminal->terminal_type_id = $typeModel->id;
            $terminal->terminal_code    = $code;
            $terminal->name             = $name;
            $terminal->bank_mid         = $merchant->code;
            $terminal->bank_tid         = $code;
            $terminal->active           = true;
            $terminal->save();
            out('Terminal dibuat : id='.$terminal->id.' ('.$code.')');
        } else {
            $terminal->name   = $name;
            $terminal->active = true;
            $terminal->save();
            out('Terminal dipakai: id='.$terminal->id.' ('.$code.') — diperbarui');
        }

        // ── Device credential + token ────────────────────────────────────────
        if (! $credential) {
            $credential = new DeviceCredential();
            $credential->merchant_id      = $merchant->id;
            $credential->terminal_id      = $terminal->id;
            $credential->terminal_code    = $code;
            $credential->enable_mdd_card  = true;
        }
        $credential->terminal_id = $terminal->id;
        $credential->sn          = $sn;

        // ⭐ Token WAJIB alfanumerik saja (tanpa simbol/spasi).
        //
        // Token ini di-SALIN operator dari output skrip ke layar setup tablet
        // (atau diketik via adb `input text`). Karakter simbol seperti
        // `; - * / ,` rusak saat diketik shell ⇒ token di tablet ≠ token
        // server ⇒ `device.auth` membalas 401 `invalid_device_token`.
        // Str::password(32, letters, numbers, symbols, spaces).
        $token = Str::password(32, true, true, false, false);
        $credential->token_hash       = Hash::make($token);
        $credential->debug_token_hash = Hash::make($token);
        $credential->debug_token      = null;
        $credential->save();

        out('Credential      : id='.$credential->id);
        out('SN              : '.$sn);
        out('');

        // ── Shared key (48 hex) — sama persis dengan alur pairing GATE ────────
        $keys = app(DeviceKeyService::class);
        $hex  = $keys->exportHex($credential->fresh());

        out('=== ISI LAYAR SETUP TABLET LOKET ====================================');
        out('Base URL server : https://192.168.2.8/');
        out('Merchant ID     : '.$merchant->code);
        out('Kode Terminal   : '.$code);
        out('Device Token    : '.$token);
        out('Nomor Seri (SN) : '.$sn);
        out('Shared Key      : '.$hex);
        out('Device ID       : '.$code);
        out('=====================================================================');
        out('');
        out('Shared key length : '.strlen($hex).' (harus 48)');
        out('Token length      : '.strlen($token));
        out('');
        out('⚠  Device Token & Shared Key = KREDENSIAL.');
        out('⚠  Jangan difoto / dikirim via chat / email. Tempel langsung ke tablet.');
    });
} catch (\RuntimeException $e) {
    die_err($e->getMessage());
}

// Sanity: pastikan credential & key benar-benar tertulis.
$check = DeviceCredential::where('terminal_code', $code)->first();
if (! $check) { die_err('Gagal: credential tidak tertulis.'); }
$hex = app(DeviceKeyService::class)->exportHex($check->fresh());
out('VERIFIKASI: credential ada, shared key '.strlen($hex).' hex.');
out('SELESAI.');
