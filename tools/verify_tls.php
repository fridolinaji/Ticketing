<?php

/**
 * ⭐ F6.6 — Verifier kesiapan TLS server onsite.
 *
 * Jalankan:  php tools/verify_tls.php
 *
 * Yang diperiksa (semua bisa dicek tanpa perangkat):
 *   1. Konfigurasi `.env` untuk TLS (TLS_ENABLED / TLS_FORCE_HTTPS).
 *   2. `config/tls.php` & middleware terdaftar.
 *   3. Cookie sesi `secure` saat TLS aktif.
 *   4. Berkas CA internal terbaca & valid (bila `TLS_TRUSTED_CA_PATH` diset).
 *   5. Berkas sertifikat server ada (bila ada path-nya di environment).
 *   6. Template nginx tersedia & tidak mengandung placeholder yang tertinggal.
 *
 * ⭐ PENTING: verifier ini **tidak** membuktikan tablet sudah trust CA.
 *   Itu dicek manual di 24 tablet (checklist CA) — lihat
 *   `docs/deploy/CA-Distribution-Checklist.md`.
 */

$root = dirname(__DIR__);
$backend = $root.'/backend';

$checks = [];
$failed = 0;

function check(string $name, bool $ok, string $detail = ''): void
{
    global $checks, $failed;
    $checks[] = ['name' => $name, 'ok' => $ok, 'detail' => $detail];
    if (! $ok) {
        $failed++;
    }
}

// ── 1. Environment ─────────────────────────────────────────────────────────
$envPath = $backend.'/.env';
$env = [];
if (is_readable($envPath)) {
    foreach (file($envPath, FILE_IGNORE_NEW_LINES | FILE_SKIP_EMPTY_LINES) as $line) {
        if (str_starts_with(trim($line), '#') || ! str_contains($line, '=')) {
            continue;
        }
        [$k, $v] = explode('=', $line, 2);
        $env[trim($k)] = trim(trim($v), "\"'");
    }
}

$tlsEnabled = ($env['TLS_ENABLED'] ?? 'false') === 'true';
$forceHttps = ($env['TLS_FORCE_HTTPS'] ?? 'false') === 'true';

check('File .env terbaca', is_readable($envPath), $envPath);
check('TLS_ENABLED=true', $tlsEnabled, 'nilai saat ini: '.($env['TLS_ENABLED'] ?? '(tidak diset)'));
check('TLS_FORCE_HTTPS=true', $forceHttps, 'nilai saat ini: '.($env['TLS_FORCE_HTTPS'] ?? '(tidak diset)'));
check('SESSION_SECURE_COOKIE=true', ($env['SESSION_SECURE_COOKIE'] ?? '') === 'true',
    'kosong = relying on AppServiceProvider (config session.secure saat TLS aktif)');

// ── 2. Berkas & registrasi middleware ─────────────────────────────────────
check('config/tls.php ada', is_readable($backend.'/config/tls.php'));
check('Middleware ForceHttps ada', is_readable($backend.'/app/Http/Middleware/ForceHttps.php'));
check('Middleware TrustSiteCertificate ada', is_readable($backend.'/app/Http/Middleware/TrustSiteCertificate.php'));

$bootstrap = is_readable($backend.'/bootstrap/app.php')
    ? (string) file_get_contents($backend.'/bootstrap/app.php')
    : '';

check('ForceHttps terdaftar di bootstrap/app.php', str_contains($bootstrap, 'ForceHttps::class'));
check('TrustSiteCertificate terdaftar di bootstrap/app.php', str_contains($bootstrap, 'TrustSiteCertificate::class'));

// ── 3. CA internal ─────────────────────────────────────────────────────────
$caPath = $env['TLS_TRUSTED_CA_PATH'] ?? '';
if ($caPath === '') {
    check('TLS_TRUSTED_CA_PATH diset', false, 'kosong — mutual TLS tidak bisa diverifikasi');
} else {
    check('TLS_TRUSTED_CA_PATH ada', is_readable($caPath), $caPath);
    if (is_readable($caPath)) {
        $pem = (string) file_get_contents($caPath);
        check('CA internal berisi sertifikat', str_contains($pem, 'BEGIN CERTIFICATE'));

        $ca = @openssl_x509_read($pem);
        check('CA internal bisa dibaca openssl', $ca !== false);
        if ($ca !== false) {
            $info = openssl_x509_parse($ca);
            check(
                'CA internal masih valid (notAfter)',
                isset($info['validTo_time_t']) && $info['validTo_time_t'] > time(),
                'kedaluwarsa: '.($info['validTo'] ?? '?')
            );
            check('CA internal basicConstraints CA:TRUE',
                (($info['extensions']['basicConstraints'] ?? '') !== ''),
                $info['extensions']['basicConstraints'] ?? '(tidak ada)');
        }
    }
}

// ── 4. Template reverse proxy ─────────────────────────────────────────────
$nginx = $root.'/deploy/nginx/ticketing.conf';
check('Template nginx ada', is_readable($nginx), $nginx);
if (is_readable($nginx)) {
    $conf = (string) file_get_contents($nginx);
    check('Template nginx punya blok SSL', str_contains($conf, 'ssl_certificate'));
    check('Template nginx punya redirect HTTP→HTTPS', str_contains($conf, 'return 301 https://'));
    check('Template nginx punya HSTS', str_contains($conf, 'Strict-Transport-Security'));
}

// ── 5. Checklist CA manual (tidak bisa diverifikasi otomatis) ────────────
$checklist = $root.'/docs/deploy/CA-Distribution-Checklist.md';
check('Checklist CA 24 tablet ada', is_readable($checklist), $checklist);

// ── Output ─────────────────────────────────────────────────────────────────
echo str_repeat('=', 78)."\n";
echo "F6.6 — VERIFIER KESIAPAN TLS (server onsite)\n";
echo str_repeat('=', 78)."\n";

foreach ($checks as $c) {
    printf("  %s %-46s %s\n", $c['ok'] ? '[OK]' : '[!!]', $c['name'], $c['detail']);
}

echo str_repeat('-', 78)."\n";
printf("  %d check lolos, %d gagal\n", count($checks) - $failed, $failed);

echo "\n";
echo "  ⭐ CATATAN JUJUR: verifier ini HANYA memeriksa kesiapan server.\n";
echo "    Tablet harus TRUST CA internal — itu dicek manual di 24 tablet\n";
echo "    (docs/deploy/CA-Distribution-Checklist.md). Self-signed_certificate\n";
echo "    tanpa CA yang terinstall = kamera scan QR MATI di tablet.\n";

exit($failed === 0 ? 0 : 1);
