<?php

namespace App\Services\Gate;

use App\Models\DeviceCredential;
use Illuminate\Support\Str;

/**
 * ⭐ Shared key per-device untuk key ceremony.
 *
 * Setiap device punya shared key 24 byte (panjang kunci 3DES).
 * Shared key:
 *  - disimpan di DEVICE (dipasang saat provisioning)
 *  - disimpan di SERVER dalam bentuk TERENKRIPSI (3DES dengan master key server)
 *  - TIDAK PERNAH travels di network
 *
 * ⚠️ Kenapa per-device, bukan satu factory key global?
 *  - Factory key global ada di dalam APK ⇒ bisa diekstrak siapa saja ⇒
 *    siapa pun yang punya APK bisa membuat debug certificate palsu.
 *  - Per-device ⇒ bisa dicabut per device (revocation), dan kebocoran satu
 *    device tidak menjatuhkan seluruh sistem.
 */
class DeviceKeyService
{
    public function __construct(private readonly KeyMaterial $material) {}

    /**
     * Ambil shared key device, provision bila belum ada.
     *
     * @return string 24 byte binary
     */
    public function keyFor(DeviceCredential $credential): string
    {
        $stored = $credential->device_key_ciphertext;

        if ($stored !== null && $stored !== '') {
            return $this->decrypt($stored);
        }

        $plain = $this->generateKey();
        $credential->forceFill([
            'device_key_ciphertext'    => $this->encrypt($plain),
            'device_key_provisioned_at' => now(),
        ])->save();

        return $plain;
    }

    /**
     * Shared key device kalau sudah ada (tanpa mem-provision).
     */
    public function existingKeyFor(DeviceCredential $credential): ?string
    {
        $stored = $credential->device_key_ciphertext;

        if ($stored === null || $stored === '') {
            return null;
        }

        return $this->decrypt($stored);
    }

    /**
     * Shared key device dalam bentuk hex — untuk provisioning manual.
     */
    public function exportHex(DeviceCredential $credential): string
    {
        return strtoupper(bin2hex($this->keyFor($credential)));
    }

    /**
     * Pasang shared key yang sudah ditentukan (mis. dari QR code fisik).
     */
    public function importHex(DeviceCredential $credential, string $hex): void
    {
        $plain = $this->normaliseHex($hex);

        if (strlen($plain) !== 24) {
            throw new \InvalidArgumentException('Shared key device harus 24 byte (48 hex).');
        }

        $credential->forceFill([
            'device_key_ciphertext'    => $this->encrypt($plain),
            'device_key_provisioned_at' => now(),
        ])->save();
    }

    // ── internal ─────────────────────────────────────────────────────────

    /** 24 byte acak (CSPRNG). */
    private function generateKey(): string
    {
        return random_bytes(24);
    }

    /** Enkripsi at-rest dengan master key server. */
    private function encrypt(string $plain): string
    {
        $master = $this->material->key();

        if (strlen($master) !== 24) {
            throw new \RuntimeException('Master key server harus 24 byte.');
        }

        $des = new TripleDes($master);
        $iv  = DebugCertificate::deriveIv($master);

        return strtoupper(bin2hex($des->cbcEncrypt($plain, $iv)));
    }

    /** Dekripsi at-rest dengan master key server. */
    private function decrypt(string $cipherHex): string
    {
        $master = $this->material->key();

        if (strlen($master) !== 24) {
            throw new \RuntimeException('Master key server harus 24 byte.');
        }

        $cipher = $this->normaliseHex($cipherHex);
        $des = new TripleDes($master);
        $iv  = DebugCertificate::deriveIv($master);

        return $des->cbcDecrypt($cipher, $iv);
    }

    private function normaliseHex(string $hex): string
    {
        $clean = Str::of($hex)->replace(' ', '')->replace(':', '')->upper()->trim()->toString();

        if ($clean === '' || ! ctype_xdigit($clean) || strlen($clean) % 2 !== 0) {
            throw new \InvalidArgumentException('Nilai hex tidak valid.');
        }

        return hex2bin($clean);
    }
}
