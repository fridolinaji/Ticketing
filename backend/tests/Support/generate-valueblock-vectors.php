<?php

/**
 * ⭐ Generator vektor uji silang PHP ↔ Kotlin untuk value block MIFARE MDD.
 *
 * ⭐ Sumber kebenaran = `App\Services\Card\ValueBlockCrc` (implementasi PHP
 * yang sama dipakai server produksi). Vektor yang dihasilkan di sini
 * **dikonsumsikan** oleh:
 *
 *   - `device-apps/shared/src/test/resources/valueblock-vectors.json`
 *     (dibaca `ValueBlockCrossCheckTest.kt`)
 *
 * ⭐ Jalankan dari root repo:
 * ```bash
 * php backend/tests/Support/generate-valueblock-vectors.php
 * ```
 *
 * ⚠️ **Jangan** mengedit JSON hasil generator secara manual — regenerate.
 */

require __DIR__ . '/../../vendor/autoload.php';

use App\Services\Card\ValueBlockCrc;

/**
 * Susun value block 16 byte:
 *
 *   [0..3]   saldo     int32  LE
 *   [4..7]   ATC       uint32 LE
 *   [8]      counter   1 byte (anti-replay; 0xFF = belum di-set)
 *   [9..11]  MAC prev  3 byte
 *   [12..15] MAC       4 byte (diisi oleh ValueBlockCrc::mac)
 */
function buildValueBlock(int $balance, int $atc, int $counter): string
{
    return pack('V', $balance)
        . pack('V', $atc)
        . chr($counter & 0xFF)
        . str_repeat("\x00", 3)   // previous_mac
        . str_repeat("\x00", 4);  // mac (diisi oleh ValueBlockCrc::mac)
}

/** Kasus uji: [nama, balance, atc, counter, blockIndex]. */
$cases = [
    ['balance_0_counter_0',      0,      0, 0,   ValueBlockCrc::MAIN_VALUE_BLOCK],
    ['balance_10000_counter_0',   10000,  0, 0,   ValueBlockCrc::MAIN_VALUE_BLOCK],
    ['balance_50000_counter_2',   50000,  0, 2,   ValueBlockCrc::MAIN_VALUE_BLOCK],
    ['balance_100000_counter_3',  100000, 0, 3,   ValueBlockCrc::MAIN_VALUE_BLOCK],
    ['balance_5_counter_5',       5,      0, 5,   ValueBlockCrc::MAIN_VALUE_BLOCK],
    ['balance_1_counter_1',       1,      0, 1,   ValueBlockCrc::MAIN_VALUE_BLOCK],
    ['balance_250000_counter_7',  250000, 0, 7,   ValueBlockCrc::MAIN_VALUE_BLOCK],
    ['balance_99999_counter_255', 99999,  0, 255, ValueBlockCrc::MAIN_VALUE_BLOCK],
    ['balance_max_int',           2147483647, 0, 0, ValueBlockCrc::MAIN_VALUE_BLOCK],
    ['balance_12345_atc_7',       12345,  7, 1,   ValueBlockCrc::MAIN_VALUE_BLOCK],
    ['gate_block_13',             20000,  0, 4,   13],
    ['gate_block_14',             30000,  0, 5,   14],
];

$vectors = [];

foreach ($cases as [$name, $balance, $atc, $counter, $block]) {
    $body = buildValueBlock($balance, $atc, $counter);

    $mac = ValueBlockCrc::mac($body, $block);

    $vectors[] = [
        'name'      => $name,
        'body_hex'  => strtoupper(bin2hex($body)),
        'seed'      => ValueBlockCrc::seedFor($body, $block),
        'block'     => $block,
        // ⭐ `mac()` mengembalikan 4 byte mentah (bukan hex) ⇒ hex-encode.
        'mac_hex'   => strtoupper(bin2hex($mac)),
    ];
}

$out = [
    '_meta' => [
        'version'    => 1,
        'created_at' => date('Y-m-d'),
        'purpose'    => 'Vektor uji silang PHP <-> Kotlin untuk value block MIFARE MDD. '
            . 'Sumber kebenaran nilai = App\\Services\\Card\\ValueBlockCrc.',
        'regenerate' => 'php backend/tests/Support/generate-valueblock-vectors.php',
        'body_hex'   => '16 byte value block: balance(4 LE) | atc(2 LE) | counter(2 LE) | previous_mac(3) | mac(4)',
        'seed_note'  => 'seed = seed yang dipakai penandatanganan (counter).',
        'mac_note'   => 'MAC = CRC32 seeded, 4 byte LITTLE ENDIAN, hex uppercase.',
        'block_note' => 'block = indeks blok value block (12 = utama, 13/14 = gate block).',
    ],
    'vectors' => $vectors,
];

$json = json_encode($out, JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES) . "\n";

// __DIR__ = <repo>/backend/tests/Support  →  naik 3 tingkat ke <repo>
$repoRoot = dirname(__DIR__, 3);
$target = $repoRoot . '/device-apps/shared/src/test/resources/valueblock-vectors.json';

if (!is_dir(dirname($target))) {
    fwrite(STDERR, "Direktori tujuan tidak ada: " . dirname($target) . "\n");
    exit(1);
}

file_put_contents($target, $json);

printf("✓ %d vektor ditulis ke %s\n", count($vectors), $target);

foreach ($vectors as $v) {
    printf("  %-28s block=%-3d seed=%-4d mac=%s\n", $v['name'], $v['block'], $v['seed'], $v['mac_hex']);
}
