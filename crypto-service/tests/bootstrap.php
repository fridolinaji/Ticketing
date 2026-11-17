<?php

declare(strict_types=1);

/**
 * ⭐ Bootstrap test crypto-service.
 *
 * ⭐ Memakai PHPUnit dari backend (vendor sudah ada) + autoloader PSR-4
 * untuk kelas crypto-service sendiri. Crypto service TIDAK punya vendor
 * sendiri supaya tidak ada dependency tambahan yang perlu di-install.
 *
 * ⭐ CATATAN escaping: di PHP single-quoted string, `\\` = SATU backslash.
 * Jadi prefix di bawah ditulis dengan dua backslash per pemisah.
 */

$backendAutoload = __DIR__ . '/../../backend/vendor/autoload.php';

if (is_file($backendAutoload)) {
    require_once $backendAutoload;
}

$testPrefix = 'Ticketing\\CryptoService\\Tests\\';
$srcPrefix = 'Ticketing\\CryptoService\\';

spl_autoload_register(static function (string $class) use ($testPrefix, $srcPrefix): void {
    if (str_starts_with($class, $testPrefix)) {
        $relative = substr($class, strlen($testPrefix));
        $file = __DIR__ . '/' . str_replace('\\', '/', $relative) . '.php';

        if (is_file($file)) {
            require_once $file;
        }

        return;
    }

    if (str_starts_with($class, $srcPrefix)) {
        $relative = substr($class, strlen($srcPrefix));
        $file = __DIR__ . '/../src/' . str_replace('\\', '/', $relative) . '.php';

        if (is_file($file)) {
            require_once $file;
        }
    }
});
