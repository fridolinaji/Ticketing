<?php
require __DIR__.'/../src/Crypto/Aes.php';
require __DIR__.'/../src/Crypto/DeriveKey.php';
use Ticketing\CryptoService\Crypto\DeriveKey;
[$mk,$mc,$wk,$pt] = [$argv[1],$argv[2],$argv[3],$argv[4]];
$d = new DeriveKey($mk,$mc,$wk);
$dk = $d->derive();
$ct = \Ticketing\CryptoService\Crypto\Aes::encrypt($pt, $dk);
echo $dk."|".bin2hex($ct)."|".DeriveKey::encodeBase64Default($ct)."|".DeriveKey::encodeBase64($ct);
