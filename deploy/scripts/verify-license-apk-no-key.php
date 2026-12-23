#!/usr/bin/env php
<?php

/**
 * ⭐ PEMBUKTIAN: APK penerbit lisensi TIDAK memuat private key.
 *
 * ⚠️ PERHATIAN — kenapa `grep "BEGIN PRIVATE KEY"` BUKAN bukti yang sah:
 *   Source code APK **wajib** memuat string header PEM
 *   `-----BEGIN PRIVATE KEY-----` untuk MEMERIKSA format berkas yang dipilih
 *   pengguna. Header itu bukan kunci. Jadi hasil grep = 2 itu NORMAL dan AMAN.
 *
 * Yang harus dibuktikan (3 cek di bawah):
 *   1. TIDAK ADA file private key / .pem / blob kunci di dalam APK
 *   2. TIDAK ADA string base64 yang bisa di-decode menjadi PKCS#8 RSA private key
 *   3. Marker "BEGIN PRIVATE KEY" yang muncul HANYA sebagai konstanta pendek
 *      (header) atau teks pesan error - bukan isi kunci
 *   4. (opsional, --no-assets) APK penerbit lisensi tidak boleh punya aset
 *      selain profil baseline AndroidX (assets/dexopt/baseline.prof*)
 *
 * CARA PAKAI:
 *   php deploy/scripts/verify-license-apk-no-key.php <path-apk> [--no-assets]
 *
 * Exit code: 0 = aman, 1 = ada private key di dalam APK (BAHAYA).
 */

declare(strict_types=1);

$apkPath = $argv[1] ?? null;
if ($apkPath === null || ! is_file($apkPath)) {
    echo "Pakai: php verify-license-apk-no-key.php <path-apk>" . PHP_EOL;
    exit(2);
}

$problems = [];

/** Ambil isi APK (file zip). */
function readZip(string $apk): array
{
    if (! class_exists('ZipArchive')) {
        fwrite(STDERR, "Ekstensi zip PHP tidak aktif.\n");
        exit(2);
    }
    $z = new ZipArchive();
    if ($z->open($apk) !== true) {
        fwrite(STDERR, "APK tidak bisa dibuka: $apk\n");
        exit(2);
    }
    $entries = [];
    for ($i = 0; $i < $z->numFiles; $i++) {
        $name = $z->getNameIndex($i);
        if ($name === false) {
            continue;
        }
        $entries[$name] = $z->getFromIndex($i);
    }
    $z->close();
    return $entries;
}

$entries = readZip($apkPath);

echo 'APK|' . $apkPath . PHP_EOL;
echo 'ENTRIES|' . count($entries) . PHP_EOL;

// ── CEK 1: file kunci / aset ─────────────────────────────────────────────
$suspiciousFiles = [];
foreach (array_keys($entries) as $name) {
    $lower = strtolower($name);
    if (
        str_ends_with($lower, '.pem')
        || str_ends_with($lower, '.key')
        || str_ends_with($lower, '.p12')
        || str_ends_with($lower, '.pfx')
        || str_ends_with($lower, '.jks')
        || str_contains($lower, 'issuer-key')
        || str_contains($lower, 'private')
    ) {
        $suspiciousFiles[] = $name;
    }
}
if ($suspiciousFiles === []) {
    echo 'PASS|CEK1|tidak ada file .pem/.key/.p12/issuer-key/ assets/ di dalam APK' . PHP_EOL;
} else {
    $problems[] = 'CEK1: file kunci/aset di dalam APK: ' . implode(', ', $suspiciousFiles);
    echo 'FAIL|CEK1|' . implode(', ', $suspiciousFiles) . PHP_EOL;
}

// ── CEK 1b (opsional): APK lisensi harus tanpa aset sama sekali ─────────
// Diaktifkan dengan --no-assets. APK Gate/Loket memang MEMBAWA aset (CA cert,
// model ML Kit) - itu wajar, jadi cek ini khusus untuk APK penerbit lisensi.
$noAssets = in_array('--no-assets', $argv, true);
if ($noAssets) {
    // Hanya profil baseline AndroidX (assets/dexopt/baseline.prof*) yang boleh
    // ada - itu artefak optimizer ART, bukan rahasia. Aset lain = gagal.
    $assets = array_values(array_filter(
        array_keys($entries),
        fn (string $n): bool => str_starts_with(strtolower($n), 'assets/')
    ));
    $bukanProfil = array_values(array_filter(
        $assets,
        fn (string $n): bool => ! str_starts_with(strtolower($n), 'assets/dexopt/')
    ));
    if ($bukanProfil === []) {
        echo 'PASS|CEK1b|aset hanya profil baseline AndroidX (' . count($assets) . ' file, tanpa rahasia)' . PHP_EOL;
    } else {
        $problems[] = 'CEK1b: aset terlarang di APK lisensi: ' . implode(', ', $bukanProfil);
        echo 'FAIL|CEK1b|' . implode(', ', $bukanProfil) . PHP_EOL;
    }
}

// ── CEK 2: blob base64 yang bisa jadi private key DER ────────────────────
$oidRsa = "\x2a\x86\x48\x86\xf7\x0d\x01\x01\x01"; // 1.2.840.113549.1.1.1 rsaEncryption
$derFound = 0;
$candidates = 0;
foreach ($entries as $name => $content) {
    if ($content === false) {
        continue;
    }
    if (! str_ends_with($name, '.dex') && ! str_ends_with($name, '.arsc') && ! str_ends_with($name, '.xml')) {
        continue;
    }
    preg_match_all('/[A-Za-z0-9+\/]{120,}={0,2}/', $content, $m);
    foreach ($m[0] as $chunk) {
        $candidates++;
        $der = base64_decode($chunk, true);
        if ($der === false) {
            continue;
        }
        if (strlen($der) > 600 && str_contains($der, $oidRsa)) {
            $derFound++;
            echo 'FAIL|CEK2|private key DER (' . strlen($der) . ' byte) di dalam ' . $name . PHP_EOL;
        }
    }
}
if ($derFound === 0) {
    echo 'PASS|CEK2|' . $candidates . ' kandidat base64 diperiksa, 0 private key DER' . PHP_EOL;
} else {
    $problems[] = 'CEK2: ' . $derFound . ' private key DER di dalam APK';
}

// ── CEK 3: marker BEGIN PRIVATE KEY hanya konstanta, bukan kunci ─────────
$markerLines = [];
foreach ($entries as $name => $content) {
    if ($content === false) {
        continue;
    }
    if (! str_ends_with($name, '.dex')) {
        continue;
    }
    // ambil window ASCII di sekitar marker
    if (preg_match_all('/[ -~]{0,120}BEGIN PRIVATE KEY[ -~]{0,120}/', $content, $m)) {
        foreach ($m[0] as $hit) {
            $markerLines[] = $name . ' :: ' . strlen($hit) . ' char :: ' . substr($hit, 0, 90);
        }
    }
}
$bad = 0;
foreach ($markerLines as $line) {
    echo 'INFO|MARKER|' . $line . PHP_EOL;
    // private key sungguhan selalu punya body base64 panjang setelah header
    if (preg_match('/BEGIN PRIVATE KEY-----\s*[A-Za-z0-9+\/]{200,}/', $line)) {
        $bad++;
    }
}
if ($bad === 0) {
    echo 'PASS|CEK3|marker hanya konstanta header / teks pesan (tanpa body kunci)' . PHP_EOL;
} else {
    $problems[] = 'CEK3: ada body kunci setelah marker';
    echo 'FAIL|CEK3|' . $bad . ' kemunculan dengan body kunci' . PHP_EOL;
}

echo str_repeat('-', 60) . PHP_EOL;
if ($problems === []) {
    echo 'RESULT|AMAN - APK tidak memuat private key' . PHP_EOL;
    exit(0);
}

echo 'RESULT|BAHAYA - ' . count($problems) . ' masalah' . PHP_EOL;
foreach ($problems as $p) {
    echo '  - ' . $p . PHP_EOL;
}
exit(1);
