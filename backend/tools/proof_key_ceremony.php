<?php

/**
 * ⭐⭐⭐ PROOF KEY CEREMONY — sisi server, dengan kredensial device ASLI.
 *
 * ⭐ gunanya: membuktikan bahwa **ritual key ceremony sisi server benar-benar
 * jalan** SEBELUM device disentuh. Kalau langkah ini sudah hijau, maka saat
 * Sesi C (hardware) yang gagal berarti masalahnya **di sisi device**
 * (native `getKeyJNI()`), bukan di server.
 *
 * Cara pakai:
 *   php artisan tinker --execute="require 'tools/proof_key_ceremony.php';"
 *
 * Variabel lingkungan (opsional):
 *   PROOF_SN          nomor seri device (default: TN03201E40006)
 *   PROOF_BASE_URL    base URL server  (default: http://127.0.0.1:8137/)
 *   PROOF_TOKEN_FILE  file berisi debug token device
 *                     (default: ~/.hermes/profiles/ticketing/cache/scratch/dev_device_token.txt)
 *
 * ⚠️ TIDAK ada nilai kunci yang dicetak — hanya fingerprint & status.
 */

use App\Models\DeviceCredential;
use App\Services\Gate\DebugCertificate;
use App\Services\Gate\DeviceKeyService;
use App\Services\Gate\KeyMaterial;
use App\Services\Gate\TripleDes;

$sn = (string) (getenv('PROOF_SN') ?: 'TN03201E40006');
$baseUrl = rtrim((string) (getenv('PROOF_BASE_URL') ?: 'http://127.0.0.1:8137/'), '/');
$defaultTokenFile = getenv('HOME').'/.hermes/profiles/ticketing/cache/scratch/dev_device_token.txt';
$tokenFile = (string) (getenv('PROOF_TOKEN_FILE') ?: $defaultTokenFile);

$fail = function (string $msg): never {
    echo "  ⛔ {$msg}\n";
    exit(1);
};

echo "== LANGKAH 1: credential device ==\n";
$credential = DeviceCredential::where('sn', $sn)->first();
if (! $credential) {
    $fail("device dengan SN '{$sn}' tidak terdaftar");
}
$debugToken = trim((string) @file_get_contents($tokenFile));
if ($debugToken === '') {
    $fail("debug token tidak terbaca dari {$tokenFile} (set PROOF_TOKEN_FILE)");
}
echo "  SN              : {$credential->sn}\n";
echo "  terminal_code   : {$credential->terminal_code}\n";
echo "  token tersedia  : YA\n";

echo "\n== LANGKAH 2: shared key device (sama seperti DeviceConfig di tablet) ==\n";
$deviceKey = app(DeviceKeyService::class)->keyFor($credential);
if (strlen($deviceKey) !== 24) {
    $fail('shared key bukan 24 byte');
}
echo "  panjang         : 24 byte\n";
echo "  fingerprint     : ".strtoupper(substr(hash('sha256', $deviceKey), 0, 6))."\n";

echo "\n== LANGKAH 3: POST dolan/v1/key-ceremony (HTTP nyata) ==\n";
$ch = curl_init($baseUrl.'/dolan/v1/key-ceremony');
curl_setopt_array($ch, [
    CURLOPT_RETURNTRANSFER => true,
    CURLOPT_POST => true,
    CURLOPT_POSTFIELDS => json_encode([
        'debug_token'    => $debugToken,
        'sn'             => $sn,
        'enable_mdd_card' => true,
    ]),
    CURLOPT_HTTPHEADER => ['Content-Type: application/json'],
    CURLOPT_TIMEOUT => 20,
]);
$body = curl_exec($ch);
$httpCode = (int) curl_getinfo($ch, CURLINFO_HTTP_CODE);
$curlErr = curl_error($ch);

if ($body === false) {
    $fail("HTTP gagal: {$curlErr}");
}
$json = json_decode($body, true);
$state = $json['data']['state'] ?? '(tidak ada)';
$debugResponse = (string) ($json['data']['debug_response'] ?? '');
echo "  HTTP            : {$httpCode}\n";
echo "  state           : {$state}\n";
echo "  debug_response  : ".strlen($debugResponse)." hex char\n";

if ($state !== 'SUCCESS' || $debugResponse === '') {
    $fail('server tidak menerbitkan sertifikat — '.substr($body, 0, 300));
}

echo "\n== LANGKAH 4: dekripsi + bandingkan dengan material server ==\n";
// ⭐ IV WAJIB dari method server (deterministik, raw byte).
$iv = DebugCertificate::deriveIv($deviceKey);
$des = new TripleDes($deviceKey);
$plain = $des->cbcDecrypt(hex2bin($debugResponse), $iv);

$runtimeKey = substr($plain, 0, 24);
$extra = substr($plain, 24, 16);
$material = app(KeyMaterial::class)->key();

echo "  panjang runtime : ".strlen($runtimeKey)." byte (harus 24)\n";
echo "  panjang extra   : ".strlen($extra)." byte (harus 16)\n";
echo "  extra semua nol : ".(rtrim($extra, "\0") === '' ? 'YA (perlu konfirmasi Aji)' : 'TIDAK')."\n";

$match = hash_equals($material, $runtimeKey);
$fpRuntime = strtoupper(substr(hash('sha256', $runtimeKey), 0, 6));
$fpMaterial = strtoupper(substr(hash('sha256', $material), 0, 6));

echo '  runtime == material->key() : '.($match ? 'SAMA' : 'BEDA')."\n";
echo "  fingerprint runtime        : {$fpRuntime}\n";
echo "  fingerprint material       : {$fpMaterial}\n";

echo "\n== LANGKAH 5: bandingkan dengan Certificate yang DITERBITKAN server ==\n";
$issued = app(DebugCertificate::class)->generate($deviceKey);
$samePayload = hash_equals((string) $issued['debug_response'], $debugResponse);
echo '  debug_response sama dengan generate() : '.($samePayload ? 'YA' : 'TIDAK')."\n";

echo "\n== KESIMPULAN ==\n";
if ($match && $samePayload) {
    echo "  ✅ SISI SERVER RITUAL KEY CEREMONY TERBUKTI JALAN.\n";
    echo "  ⇒ Yang BELUM terbukti tinggal sisi device: native getKeyJNI()\n";
    echo "    harus mengembalikan 24 byte dengan fingerprint {$fpMaterial}.\n";
    echo "  ⇒ Sesi C: jalankan tools/verify-key-parity.sh di tablet; targetnya\n";
    echo "    'PARITY-3DES: fingerprint = {$fpMaterial}'.\n";
    exit(0);
}

echo "  ⛔ TIDAK COCOK — jangan lanjut ke Sesi C.\n";
exit(1);
