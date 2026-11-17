<?php

declare(strict_types=1);

/**
 * ⭐ Cek kepatuhan PSR-4 untuk crypto-service.
 *
 * Tanpa ini, autoloader diam-diam gagal saat nama file != nama kelas
 * (terjadi di `Upstream` interface yang sempat住在 `UpstreamClient.php`).
 *
 * Jalankan: php tools/lint_psr4.php
 */

$root = dirname(__DIR__);
$src = $root.'/src';
// ⭐ Pakai chr(92), bukan literal backslash: di PHP single-quoted string
//   `\\` = SATU backslash — mudah salah hitung & jadi jebakan.
$BS = chr(92);
$prefix = 'Ticketing'.$BS.'CryptoService';   // ⭐ tanpa trailing backslash

$bad = [];
$rii = new RecursiveIteratorIterator(new RecursiveDirectoryIterator($src));

foreach ($rii as $file) {
    if (! $file->isFile() || $file->getExtension() !== 'php') {
        continue;
    }

    $text = file_get_contents($file->getPathname());

    if (preg_match('/^namespace\s+([\\w\\\\]+)\s*;/m', $text, $m) !== 1) {
        $bad[] = $file->getPathname().': tidak punya deklarasi namespace';
        continue;
    }

    $ns = $m[1];

    if (! str_starts_with($ns, $prefix)) {
        $bad[] = $file->getPathname().': namespace di luar prefix '.$prefix;
        continue;
    }

    // ⭐ namespace boleh persis sama dengan prefix (mis. Config.php)
    $relative = ltrim(substr($ns, strlen($prefix)), $BS);
    $dir = $src.($relative === '' ? '' : '/'.str_replace($BS, '/', $relative));

    if (preg_match_all('/^(?:final\s+|abstract\s+|readonly\s+)*(?:class|interface|trait|enum)\s+(\w+)/m', $text, $cm) > 0) {
        foreach ($cm[1] as $class) {
            $expected = $dir.'/'.$class.'.php';

            if (realpath($expected) !== realpath($file->getPathname())) {
                $bad[] = sprintf(
                    '%s: kelas %s seharusnya ada di %s',
                    $file->getPathname(),
                    $class,
                    str_replace($root.'/', '', $expected),
                );
            }
        }
    }
}

if ($bad === []) {
    echo "OK — PSR-4 konsisten (semua kelas ada di path yang benar).\n";
    exit(0);
}

foreach ($bad as $b) {
    echo "FAIL — $b\n";
}

echo "\n".count($bad)." masalah PSR-4.\n";
exit(1);
