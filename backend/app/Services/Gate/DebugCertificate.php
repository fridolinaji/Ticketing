<?php

namespace App\Services\Gate;

use RuntimeException;

/**
 * ⭐ Debug certificate / `debug_response` untuk key ceremony.
 *
 * Kontrak diambil dari `MifareTicketing.initEngine(debugResponse)`:
 *
 *   nativeLib.setRandom("0123456789AB0123456789AB");
 *   nativeLib.generateDebugCert();              -> hex(3DES-CBC(key, iv, data))
 *   readerLib.activateDebug(context, debugResponse);
 *
 * `generateDebugCert()` di APK:
 *   key  = getKeyJNI()        (24 byte, 3DES)
 *   data = getDataJNI()       (string C, panjang = strlen)
 *   iv   = random 8 byte
 *   out  = 3DES-CBC(no padding)
 *   hex  = ByteArrayToHexString(out)
 *
 * ⚠️ CATATAN PENTING: device mem-*konsumsi* debug_response yang dikirim server
 * (`activateDebug`).chi
 * Algoritma di sini adalah REPLIKA dari sisi device. Konfirmasi byte-per-byte
 * terhadap device asli masih MENUNGGU tablet gate terpasang (lihat README).
 */
class DebugCertificate
{
    public const CIPHER = 'des-ede3-cbc';

    /** @var array<string,string> cache IV per pemanggilan (untuk keperluan test) */
    private array $lastIv = [];

    public function __construct(private readonly KeyMaterial $material) {}

    /**
     * @return array{debug_response: string, iv_hex: string}
     */
    public function generate(): array
    {
        $key  = $this->material->key();
        $data = $this->material->data();

        if ($data === '') {
            throw new RuntimeException('Payload data debug certificate kosong.');
        }

        // Native: panjang output == panjang input (tanpa padding).
        $pad = strlen($data) % 8;
        if ($pad !== 0) {
            $data .= str_repeat("\0", 8 - $pad);
        }

        $iv = random_bytes(8);

        // ⭐ Pure PHP — `openssl_encrypt()` untuk 3DES menambah satu blok ekstra
        //   (tidak cocok native Android yang output-nya sama panjang dengan input).
        $des  = new TripleDes($key);
        $encrypted = $des->cbcEncrypt($data, $iv);

        $this->lastIv = ['iv_hex' => bin2hex($iv)];

        return [
            'debug_response' => bin2hex($encrypted),
            'iv_hex'         => bin2hex($iv),
        ];
    }
}
