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
            return $this->decrypt($stored, $this->versionOf($credential));
        }

        $plain = $this->generateKey();
        $version = $this->material->activeVersion();

        $credential->forceFill([
            'device_key_ciphertext'    => $this->encrypt($plain, $version),
            'device_key_provisioned_at' => now(),
            'device_key_version'        => $version,
        ])->save();

        return $plain;
    }

    // ── Rotasi master key (F6.7) ─────────────────────────────────────────

    /**
     * Rotasi enkripsi at-rest satu device ke versi master key lain.
     *
     * ⭐ INVARIAN: plaintext shared key **TIDAK BERUBAH**. Device tidak perlu
     *   disentuh — yang berubah hanya kunci at-rest di server. Inilah yang
     *   membuat rotasi tidak memutus device yang sedang melayani.
     *
     * @throws \InvalidArgumentException bila versi target tidak ada di keyring
     */
    public function rotateTo(DeviceCredential $credential, int $targetVersion): bool
    {
        if (! $this->material->hasVersion($targetVersion)) {
            throw new \InvalidArgumentException("Versi master key {$targetVersion} tidak ada di keyring.");
        }

        // Dekripsi dengan versi saat ini, lalu enkripsi ulang dengan versi target.
        $plain = $this->keyFor($credential);

        $credential->forceFill([
            'device_key_ciphertext' => $this->encrypt($plain, $targetVersion),
            'device_key_version'     => $targetVersion,
        ])->save();

        return true;
    }

    /**
     * Rotasi semua device yang punya shared key.
     *
     * @return array{rotated:int,skipped:int,failed:int,errors:array<int,string>,merchants:array<int,int>}
     */
    public function rotateAll(int $targetVersion): array
    {
        $report = ['rotated' => 0, 'skipped' => 0, 'failed' => 0, 'errors' => [], 'merchants' => []];

        if (! $this->material->hasVersion($targetVersion)) {
            $report['failed'] = 1;
            $report['errors'][] = "Versi master key {$targetVersion} tidak ada di keyring.";

            return $report;
        }

        $credentials = DeviceCredential::whereNotNull('device_key_ciphertext')
            ->where('device_key_ciphertext', '!=', '')
            ->orderBy('id')
            ->get();

        $merchants = [];

        foreach ($credentials as $credential) {
            try {
                $this->rotateTo($credential, $targetVersion);
                $report['rotated']++;

                if ($credential->merchant_id !== null) {
                    $merchants[(int) $credential->merchant_id] = true;
                }
            } catch (\Throwable $e) {
                $report['failed']++;
                $report['errors'][] = 'device #'.$credential->id.': '.$e->getMessage();
            }
        }

        $report['skipped'] = DeviceCredential::whereNull('device_key_ciphertext')
            ->orWhere('device_key_ciphertext', '=', '')
            ->count();

        $report['merchants'] = array_map('intval', array_keys($merchants));

        return $report;
    }

    /** Versi master key yang dipakai device ini (default 1 untuk device lama). */
    public function versionOf(DeviceCredential $credential): int
    {
        $version = (int) ($credential->device_key_version ?? 1);

        return $version >= 1 ? $version : 1;
    }


    /**
     * ⭐ GANTI shared key device dengan key baru (rotasi).
     *
     * Dipakai saat **device replacement** (SN device berbeda): device baru
     * harus punya key sendiri. Kalau tidak, device baru **mewarisi** shared
     * key device lama ⇒ dua device memegang key yang sama dan device lama
     * masih bisa mendekripsi payload server.
     *
     * @return string shared key baru (24 byte plaintext)
     */
    public function regenerate(DeviceCredential $credential): string
    {
        $plain = $this->generateKey();
        $version = $this->material->activeVersion();

        $credential->forceFill([
            'device_key_ciphertext'    => $this->encrypt($plain, $version),
            'device_key_provisioned_at' => now(),
            'device_key_version'        => $version,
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

        return $this->decrypt($stored, $this->versionOf($credential));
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
            'device_key_ciphertext'    => $this->encrypt($plain, $this->material->activeVersion()),
            'device_key_provisioned_at' => now(),
            'device_key_version'        => $this->material->activeVersion(),
        ])->save();
    }

    // ── internal ─────────────────────────────────────────────────────────

    /** 24 byte acak (CSPRNG). */
    private function generateKey(): string
    {
        return random_bytes(24);
    }

    /**
     * Enkripsi at-rest dengan master key versi tertentu.
     *
     * ⭐ IV diturunkan dari kunci versi tsb → ciphertext berbeda antar versi,
     *   tapi plaintext-nya (shared key device) TIDAK berubah saat rotasi.
     */
    private function encrypt(string $plain, ?int $version = null): string
    {
        $master = $version === null ? $this->material->key() : $this->material->keyForVersion($version);

        if (strlen($master) !== 24) {
            throw new \RuntimeException('Master key server harus 24 byte.');
        }

        $des = new TripleDes($master);
        $iv  = DebugCertificate::deriveIv($master);

        return strtoupper(bin2hex($des->cbcEncrypt($plain, $iv)));
    }

    /** Dekripsi at-rest dengan master key versi tertentu. */
    private function decrypt(string $cipherHex, ?int $version = null): string
    {
        $master = $version === null ? $this->material->key() : $this->material->keyForVersion($version);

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
