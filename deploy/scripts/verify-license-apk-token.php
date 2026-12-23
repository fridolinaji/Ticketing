#!/usr/bin/env php
<?php

/**
 * ⭐ CROSS-CHECK OFFLINE — membuktikan tanda tangan yang dibuat APK (Kotlin)
 *    sama persis dengan `openssl_sign()` PHP.
 *
 *APA YANG DIBUKTIKAN (4 cek):
 *   1. SIGNATURE_MATCH  — signature dari APK valid terhadap PUBLIC key
 *                          (algoritma yang PERSIS sama dengan yang dipakai
 *                          server klien saat redeem: `openssl_verify` sha256)
 *   2. IDENTICAL        — PHP menandatangani ulang payload yang sama dengan
 *                          private key yang sama ⇒ byte identik
 *                          (bukti determinisme PKCS#1 v1.5 + urutan argumen benar)
 *   3. NEGATIVE         — 1 byte signature diubah ⇒ verifikasi GAGAL
 *                          (bukti tanda tangan benar-benar dipakai)
 *   4. PAYLOAD_OK       — payload punya semua field wajib + key_id + kode
 *                          yang bisa di-decode balik ke payload yang sama
 *
 * CARA PAKAI:
 *   # 1) jalankan test Kotlin supaya fixture dibuat
 *   gradle :license-issuer:test
 *   # 2) verifikasi
 *   php deploy/scripts/verify-license-apk-token.php
 *
 *   # uji end-to-end dengan private key penerbit ASLI (opsional, di mesin penerbit):
 *   LICENSE_ISSUER_KEY_PATH=/path/issuer-private-k202601.pem gradle :license-issuer:test
 *   php deploy/scripts/verify-license-apk-token.php --private=/path/issuer-private-k202601.pem
 *
 * CATATAN KEAMANAN:
 *   - Fixture BISA memuat private key HANYA kalau key-nya sekali pakai (dummy).
 *     Kalau memakai private key penerbit asli, private key TIDAK ditulis ke disk.
 *   - Skrip ini tidak pernah menyentuh server klien.
 */

declare(strict_types=1);

$repoRoot = dirname(__DIR__, 2);
$defaultFixture = $repoRoot . '/device-apps/license-issuer/build/fixtures/license-token-fixture.json';

$options = getopt('', ['fixture::', 'private::']);
$fixturePath = $options['fixture'] ?? $defaultFixture;
$privatePath = $options['private'] ?? null;

$failures = [];

function say(string $line): void
{
    echo $line . PHP_EOL;
}

function fail(string $key, string $reason): void
{
    global $failures;
    $failures[] = $key . ' (' . $reason . ')';
    say('FAIL|' . $key . '|' . $reason);
}

function pass(string $key, string $detail = ''): void
{
    say('PASS|' . $key . ($detail !== '' ? '|' . $detail : ''));
}

// ── 0. Fixture ────────────────────────────────────────────────────────────
if (! is_file($fixturePath)) {
    say('ERROR|fixture tidak ada: ' . $fixturePath);
    say('HINT|jalankan dulu: cd device-apps && gradle :license-issuer:test');
    exit(2);
}

$fixture = json_decode((string) file_get_contents($fixturePath), true);
if (! is_array($fixture)) {
    say('ERROR|fixture bukan JSON valid');
    exit(2);
}

foreach (['payload_json', 'signature_b64url', 'public_key_pem', 'code'] as $need) {
    if (! isset($fixture[$need])) {
        say('ERROR|fixture tidak punya field: ' . $need);
        exit(2);
    }
}

$payloadJson = (string) $fixture['payload_json'];
$signatureB64u = (string) $fixture['signature_b64url'];
$publicPem = (string) $fixture['public_key_pem'];
$code = (string) $fixture['code'];

say('FIXTURE|' . $fixturePath);
say('USED_REAL_ISSUER_KEY|' . (! empty($fixture['used_real_issuer_key']) ? 'YA' : 'TIDAK (key dummy)'));
say('PHP_VERSION|' . PHP_VERSION);

// ── 1. SIGNATURE_MATCH ────────────────────────────────────────────────────
$signatureRaw = b64uDecode($signatureB64u);
if ($signatureRaw === null) {
    fail('SIGNATURE_MATCH', 'signature bukan base64url yang valid');
} else {
    $pubKey = openssl_pkey_get_public($publicPem);
    if ($pubKey === false) {
        fail('SIGNATURE_MATCH', 'public key tidak bisa dibaca');
    } else {
        $verified = openssl_verify($payloadJson, $signatureRaw, $pubKey, 'sha256');
        if ($verified === 1) {
            pass('SIGNATURE_MATCH', 'len=' . strlen($signatureRaw));
        } else {
            fail('SIGNATURE_MATCH', 'openssl_verify menghasilkan ' . var_export($verified, true));
        }
    }
}

// ── 2. IDENTICAL — PHP re-sign payload yang sama ─────────────────────────
$privatePem = null;
if ($privatePath !== null && is_file($privatePath)) {
    $privatePem = (string) file_get_contents($privatePath);
    say('PRIVATE_KEY_SOURCE|--private');
} elseif (isset($fixture['private_key_pem'])) {
    $privatePem = (string) $fixture['private_key_pem'];
    say('PRIVATE_KEY_SOURCE|fixture (key dummy)');
} else {
    say('PRIVATE_KEY_SOURCE|TIDAK ADA - cek IDENTICAL dilewati');
}

if ($privatePem !== null) {
    $privKey = openssl_pkey_get_private($privatePem);
    if ($privKey === false) {
        fail('IDENTICAL', 'private key tidak bisa dibaca');
    } else {
        $phpSignature = '';
        $ok = signRaw($payloadJson, $privKey, $phpSignature);
        if (! $ok || $phpSignature === '') {
            fail('IDENTICAL', 'openssl_sign PHP gagal');
        } elseif ($phpSignature === $signatureRaw) {
            pass('IDENTICAL', 'signature APK == signature PHP (byte per byte)');
        } else {
            fail('IDENTICAL', 'signature beda: PHP ' . strlen($phpSignature) . ' byte, APK ' . strlen($signatureRaw) . ' byte');
        }
    }
}

// ── 3. NEGATIVE — 1 byte diubah harus GAGAL ──────────────────────────────
if ($signatureRaw !== null) {
    $pubKey = openssl_pkey_get_public($publicPem);
    if ($pubKey !== false) {
        $tampered = $signatureRaw;
        $tampered[0] = chr((ord($tampered[0]) + 1) % 256);
        $verified = openssl_verify($payloadJson, $tampered, $pubKey, 'sha256');
        if ($verified === 0) {
            pass('NEGATIVE', '1 byte diubah => verifikasi ditolak (benar)');
        } else {
            fail('NEGATIVE', 'verifikasi tetap lolos - tanda tangan tidak dipakai');
        }

        // payload diubah (signature tetap) juga harus ditolak
        $payloadTampered = str_replace('"merchant_id":1', '"merchant_id":2', $payloadJson);
        if ($payloadTampered !== $payloadJson) {
            $verified2 = openssl_verify($payloadTampered, $signatureRaw, $pubKey, 'sha256');
            if ($verified2 === 0) {
                pass('NEGATIVE_PAYLOAD', 'payload diubah => verifikasi ditolak (benar)');
            } else {
                fail('NEGATIVE_PAYLOAD', 'payload diubah tetap lolos');
            }
        }
    }
}

// ── 4. PAYLOAD_OK — field wajib + kode bisa di-decode ────────────────────
$decoded = json_decode($payloadJson, true);
if (! is_array($decoded)) {
    fail('PAYLOAD_OK', 'payload bukan JSON valid');
} else {
    foreach (['v', 'merchant_id', 'period', 'starts_at', 'not_after', 'key_id'] as $wajib) {
        if (! array_key_exists($wajib, $decoded)) {
            fail('PAYLOAD_OK', 'field wajib hilang: ' . $wajib);
        }
    }
    $bagian = explode('.', $code);
    if (count($bagian) !== 3 || $bagian[0] !== 'LIC1') {
        fail('PAYLOAD_OK', 'bentuk kode bukan LIC1.<a>.<b>');
    } else {
        $payloadFromCode = b64uDecode($bagian[1]);
        if ($payloadFromCode !== $payloadJson) {
            fail('PAYLOAD_OK', 'payload hasil decode kode tidak sama dengan payload yang ditandatangani');
        } else {
            pass('PAYLOAD_OK', 'field wajib lengkap, kode decode ke payload yang sama');
        }
        foreach ([1, 2] as $i) {
            if (! preg_match('/^[A-Za-z0-9_-]+$/', $bagian[$i])) {
                fail('PAYLOAD_OK', 'bagian ' . $i . ' bukan base64url tanpa padding');
            }
        }
    }
    say('PAYLOAD|' . $payloadJson);
}

// ── Ringkasan ─────────────────────────────────────────────────────────────
if ($failures === []) {
    say('RESULT|ALL_OK');
    exit(0);
}

say('RESULT|FAILED|' . count($failures) . ' masalah');
exit(1);

// ── Helper ────────────────────────────────────────────────────────────────

/**
 * `openssl_sign()` punya DUA urutan parameter:
 *   PHP ≤ 8.4 : openssl_sign($data, &$signature, $algorithm, $privateKey)
 *   PHP ≥ 8.5 : openssl_sign($data, &$signature, $privateKey, $algorithm)
 *
 * Server klien (shared hosting) bisa PHP 8.2 ⇒ jangan asal pakai urutan 8.5.
 */
function signRaw(string $data, mixed $privateKey, string &$signature): bool
{
    static $newOrder = null;
    if ($newOrder === null) {
        $parameters = (new ReflectionFunction('openssl_sign'))->getParameters();
        $newOrder = isset($parameters[2]) && $parameters[2]->getName() === 'private_key';
    }

    if ($newOrder) {
        return openssl_sign($data, $signature, $privateKey, 'sha256');
    }

    return openssl_sign($data, $signature, 'sha256', $privateKey);
}

function b64uDecode(string $encoded): ?string
{
    $padded = strtr($encoded, '-_', '+/');
    $remainder = strlen($padded) % 4;
    if ($remainder > 0) {
        $padded .= str_repeat('=', 4 - $remainder);
    }

    $decoded = base64_decode($padded, true);
    return $decoded === false ? null : $decoded;
}
