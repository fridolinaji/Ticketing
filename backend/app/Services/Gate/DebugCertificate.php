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
 * (`activateDebug`).
 *
 * ─────────────────────────────────────────────────────────────────────────
 * ⭐ KONTRAK (hasil reverse engineering `libnative-lib.so`)
 * ─────────────────────────────────────────────────────────────────────────
 * ```
 *  setRandom(seed) -> menyimpan 24 byte seed APA ADANYA (bukan PRNG)
 *  getKeyJNI()    -> mengembalikan 24 byte itu = KUNCI 3DES
 *  getDataJNI()   -> plaintext yang dienkripsi
 * ```
 * ⇒ `debug_response` yang kita kirim berisi **runtime key + payload**,
 *   dienkripsi dengan **shared key milik device itu** (lihat
 *   `DeviceKeyService`). Device mendekripsi → dapat runtime key →
 *   memanggil `setRandom(runtime key)` → runtime key itu yang dipakai untuk
 *   enkripsi/dekripsi KARTU.
 *
 * ⚠️ Shared key TIDAK PERNAH travels di network.
 */
class DebugCertificate
{
    public const CIPHER = 'des-ede3-cbc';

    /** @var array<string,string> cache IV per pemanggilan (untuk keperluan test) */
    private array $lastIv = [];

    public function __construct(private readonly KeyMaterial $material) {}

    /**
     * Buat debug certificate untuk sebuah device.
     *
     * @param string $deviceKey shared key 24 byte milik device
     * @return array{debug_response: string, iv_hex: string}
     */
    public function generate(string $deviceKey): array
    {
        if (strlen($deviceKey) !== 24) {
            throw new RuntimeException('Shared key device harus 24 byte.');
        }

        // ⭐ PAYLOAD = runtime key + data tambahan.
        //   Runtime key inilah yang nanti device pakai sebagai kunci kartu
        //   (setRandom(runtime key)).
        $data = $this->material->key() . $this->material->data();

        if ($data === '') {
            throw new RuntimeException('Payload data debug certificate kosong.');
        }

        // ⭐ Native: panjang output == panjang input (tanpa padding).
        //   JANGAN NUL-PAD di sini — device akan mendekripsi payload yang
        //   lebih panjang dari aslinya dan isi payload akan rusak.
        //   Kontrak native `des3ede3cbcEncript` = DESede/CBC/NoPadding.
        if (strlen($data) % 8 !== 0) {
            throw new RuntimeException(
                'Payload data debug certificate harus kelipatan 8 byte (tanpa padding); '
                .'panjang saat ini '.strlen($data).'.'
            );
        }

        // ⭐ IV DETERMINISTIK — bukan acak!
        //
        // Device harus bisa mendekripsi `debug_response` yang kita kirim.
        // Kalau IV-nya acak, device tidak punya cara mengetahuinya.
        //
        // Bukti dari native (`libnative-lib.so`):
        //  - `setRandom(seed)`  -> menyimpan 24 byte seed APA ADANYA (tanpa PRNG)
        //  - `getKeyJNI()`     -> mengembalikan 24 byte itu = KUNCI 3DES
        //  - `getDataJNI()`    -> plaintext yang dienkripsi
        //  -> `setRandom("0123456789AB0123456789AB")` = 24 byte = panjang
        //     kunci 3DES, artinya kunci debug cert = "random" yang disimpan.
        //
        // Karena kedua sisi (server & device) memakai shared key yang SAMA,
        // IV diturunkan secara deterministik dari kunci itu:
        //     IV = SHA-256(key || "ticketing-debug-iv-v1")[0..8]
        //
        // ⭐ Rumus ini adalah KONTRAK KITA (APK baru, bukan warisan vendor),
        //   jadi bebas ditetapkan — asal kedua sisi sama.
        $iv = $this->deriveIv($deviceKey);

        // ⭐ Pure PHP — `openssl_encrypt()` untuk 3DES menambah satu blok ekstra
        //   (tidak cocok native Android yang output-nya sama panjang dengan input).
        $des  = new TripleDes($deviceKey);
        $encrypted = $des->cbcEncrypt($data, $iv);

        $this->lastIv = ['iv_hex' => bin2hex($iv)];

        return [
            'debug_response' => bin2hex($encrypted),
            'iv_hex'         => bin2hex($iv),
        ];
    }

    /**
     * Turunkan IV 3DES secara deterministik dari kunci.
     *
     * ⭐ WAJIB identik dengan sisi device (`KeyCeremonyClient.deriveIv` di
     *   modul `shared`) — yang salah satu bikin dekripsi gagal.
     */
    public static function deriveIv(string $key): string
    {
        return substr(hash('sha256', $key.'ticketing-debug-iv-v1', true), 0, 8);
    }
}
