#!/usr/bin/env php
<?php

/**
 * ⭐ SETUP DATA UJI LOKAL — untuk server `php artisan serve` di localhost.
 *
 * Menyiapkan apa yang dibutuhkan APK Gate & Loket (build debug) supaya bisa
 * konek ke server lokal:
 *   1. tipe terminal "Loket" (code 3) — sama seperti produksi (Opsi B 23 Des 2026)
 *   2. terminal GATE01 (tipe Gate) & LOKET1 (tipe Loket)
 *   3. pemetaan terminal → wahana (product_sectors + gate_sectors) karena
 *      kode pairing WAJIB konsisten dengan kode gate yang dipetakan
 *   4. kode pairing 8 karakter untuk kedua terminal
 *
 * ⭐ IDEMPOTEN — aman dijalankan berulang (kode pairing di-refresh tiap run).
 * ⭐ HANYA untuk DB lokal (`DB_DATABASE` lokal). Tidak menyentuh server klien.
 *
 * CARA PAKAI:
 *   cd backend && php artisan serve --host=0.0.0.0 --port=8000   # terminal lain
 *   php deploy/scripts/local-test-setup.php
 */

declare(strict_types=1);

$backend = dirname(__DIR__, 2) . '/backend';
require $backend . '/vendor/autoload.php';
$app = require_once $backend . '/bootstrap/app.php';
$app->make(Illuminate\Contracts\Console\Kernel::class)->bootstrap();

use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Services\Device\DevicePairingService;
use Illuminate\Support\Facades\DB;

$merchantId = 1;
$merchant = DB::table('merchants')->where('id', $merchantId)->first();
if ($merchant === null) {
    fwrite(STDERR, "ERROR|merchant {$merchantId} tidak ada di DB lokal.\n");
    exit(1);
}

// ── 1. tipe terminal Loket (code 3) ───────────────────────────────────────
$loketType = TerminalType::query()->where('code', '3')->first();
if ($loketType === null) {
    $loketType = TerminalType::query()->create(['code' => '3', 'name' => 'Loket']);
    echo "BUAT|terminal_type|code=3|name=Loket|id={$loketType->id}\n";
} else {
    echo "ADA|terminal_type|Loket|id={$loketType->id}\n";
}
$gateType = TerminalType::query()->where('code', '2')->first();
if ($gateType === null) {
    $gateType = TerminalType::query()->create(['code' => '2', 'name' => 'Gate']);
    echo "BUAT|terminal_type|code=2|name=Gate|id={$gateType->id}\n";
}

// ── 2. terminal GATE01 & LOKET1 ───────────────────────────────────────────
function ensureTerminal(string $code, int $merchantId, TerminalType $type): Terminal
{
    $t = Terminal::query()->where('terminal_code', $code)->first();
    if ($t === null) {
        $t = Terminal::query()->create([
            'merchant_id' => $merchantId,
            'terminal_type_id' => $type->id,
            'terminal_code' => $code,
            'name' => $code === 'LOKET1' ? 'Loket Uji' : 'Gate Uji',
            'online' => false,
            'active' => true,
        ]);
        echo "BUAT|terminal|{$code}|id={$t->id}|type={$type->name}\n";
    } else {
        if ($t->terminal_type_id !== $type->id) {
            $t->terminal_type_id = $type->id;
            $t->save();
            echo "UBAH|terminal|{$code}|tipe -> {$type->name}\n";
        }
        echo "ADA|terminal|{$code}|id={$t->id}|type={$type->name}\n";
    }
    return $t;
}

$gate = ensureTerminal('GATE01', $merchantId, $gateType);
$loket = ensureTerminal('LOKET1', $merchantId, $loketType);

// ── 3. pemetaan terminal → wahana (product_sectors + gate_sectors) ────────
// Kode pairing DITOLAK kalau terminal belum dipetakan ke wahana, dan kode
// pairing harus sama dengan kode gate yang dipetakan.
function ensureMapping(Terminal $terminal, int $merchantId, int $kodeGate, string $namaSector): int
{
    $ada = DB::table('gate_sectors')->where('terminal_id', $terminal->id)->exists();
    if ($ada) {
        $psId = (int) DB::table('gate_sectors')->where('terminal_id', $terminal->id)
            ->value('product_sector_id');
        $kode = (int) DB::table('product_sectors')->where('id', $psId)->value('kode_gate');
        echo "ADA|mapping|{$terminal->terminal_code}|kode_gate={$kode}\n";
        return $kode;
    }

    $productId = (int) DB::table('products')->where('merchant_id', $merchantId)->orderBy('id')->value('id');
    if ($productId === 0) {
        fwrite(STDERR, "ERROR|tidak ada product untuk merchant {$merchantId}\n");
        exit(1);
    }

    // ⭐ Idempoten: (merchant_id, kode_gate) punya unique index. Sektor yang
    //   sudah ada dipakai ulang, bukan dibuat lagi.
    $sector = ProductSector::query()
        ->where('merchant_id', $merchantId)
        ->where('kode_gate', $kodeGate)
        ->first();

    if ($sector === null) {
        $sector = ProductSector::query()->create([
            'merchant_id' => $merchantId,
            'product_id' => $productId,
            'kode_gate' => $kodeGate,
            'quota_number' => 100,
            'sector_name' => $namaSector,
            'active' => true,
        ]);
        echo "BUAT|sector|{$namaSector}|kode_gate={$kodeGate}|id={$sector->id}\n";
    } else {
        echo "ADA|sector|{$namaSector}|kode_gate={$kodeGate}|id={$sector->id}\n";
    }

    $sudahMap = DB::table('gate_sectors')->where('terminal_id', $terminal->id)->exists();
    if (!$sudahMap) {
        DB::table('gate_sectors')->insert([
            'merchant_id' => $merchantId,
            'terminal_id' => $terminal->id,
            'product_sector_id' => $sector->id,
            'quota_number' => 100,
            'created_at' => now(),
        ]);
    }
    echo "BUAT|mapping|{$terminal->terminal_code}|kode_gate={$kodeGate}|sector_id={$sector->id}\n";
    return $kodeGate;
}

$kodeGateGate = ensureMapping($gate, $merchantId, 2, 'Sektor Gate Uji');
$kodeGateLoket = ensureMapping($loket, $merchantId, 77, 'Sektor Loket Uji');

// ── 4. terbitkan kode pairing ─────────────────────────────────────────────
$service = app(DevicePairingService::class);
$admin = DB::table('users')->where('id', 1)->value('id');

$hasil = [];
foreach ([['GATE01', $gate], ['LOKET1', $loket]] as [$nama, $terminal]) {
    try {
        $res = $service->issue($terminal->id, $merchantId, $nama === 'GATE01' ? $kodeGateGate : $kodeGateLoket, $admin ? (int) $admin : null);
        $hasil[$nama] = $res;
        echo "PAIRING|{$nama}|kode={$res['code']}|kode_gate={$res['kode_gate']}|expired={$res['expires_at']}\n";
    } catch (Throwable $e) {
        fwrite(STDERR, "ERROR|pairing {$nama}: " . $e->getMessage() . "\n");
        exit(1);
    }
}

// ── 5. ringkasan ──────────────────────────────────────────────────────────
$hostIp = trim((string) shell_exec("ip -4 addr show 2>/dev/null | grep -oP 'inet \\K[0-9.]+' | grep -v '^127' | grep '^192\\.168\\.' | head -1"));

echo str_repeat('=', 66) . PHP_EOL;
echo "DATA UJI LOKAL SIAP" . PHP_EOL;
echo str_repeat('=', 66) . PHP_EOL;
echo "SERVER (emulator)   : http://10.0.2.2:8000/" . PHP_EOL;
echo "SERVER (LAN/tablet): http://{$hostIp}:8000/" . PHP_EOL;
echo "SERVER (adb reverse): http://127.0.0.1:8000/" . PHP_EOL;
echo str_repeat('-', 66) . PHP_EOL;
foreach ($hasil as $nama => $res) {
    echo "{$nama}: Terminal={$nama}  Kode Pairing={$res['code']}" . PHP_EOL;
}
echo str_repeat('-', 66) . PHP_EOL;
echo "Isi form di APK (layar 'Hubungkan ke Server'):" . PHP_EOL;
echo "  Base URL      : http://10.0.2.2:8000/   (emulator)" . PHP_EOL;
echo "  Kode Terminal : GATE01  (Gate)  /  LOKET1 (Loket)" . PHP_EOL;
echo "  Kode Pairing  : lihat di atas (berlaku 24 jam)" . PHP_EOL;
echo str_repeat('=', 66) . PHP_EOL;

// ── 6. diagnosis lisensi lokal (APK butuh lisensi aktif) ─────────────────
$lisensi = DB::table('licenses')->where('merchant_id', $merchantId)->orderBy('id', 'desc')->first();
if ($lisensi === null) {
    echo "LISENSI|tidak ada baris licenses untuk merchant {$merchantId} -> heartbeat akan GAGAL" . PHP_EOL;
} else {
    $grantKey = $lisensi->grant_key_id ?? '-';
    echo "LISENSI|period={$lisensi->period}|status={$lisensi->status}|not_after={$lisensi->not_after}|grant_key={$grantKey}" . PHP_EOL;
}
$trusted = DB::table('license_trusted_keys')->get();
foreach ($trusted as $k) {
    $validTo = $k->valid_to ?? '-';
    echo "TRUSTED_KEY|key_id={$k->key_id}|valid_from={$k->valid_from}|valid_to={$validTo}" . PHP_EOL;
}
if ($trusted->isEmpty()) {
    echo "TRUSTED_KEY|(tabel kosong - kalau lisensi lokal butuh grant bertanda tangan, isi dulu)" . PHP_EOL;
}
