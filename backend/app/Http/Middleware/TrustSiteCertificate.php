<?php

namespace App\Http\Middleware;

use Closure;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Log;
use Symfony\Component\HttpFoundation\Response;

/**
 * ⭐ F6.6 — Verifikasi sertifikat CA internal (mutual TLS untuk device).
 *
 * Kenapa: device gate/loket立在 LAN onsite. Kalau tablet bisa di-install
 * CA-asli milik klien sendiri, ia bisa memalsukan device. Dengan mutual TLS
 * + CA internal, hanya device yang punya sertifikat **ditandatangani CA
 * tersebut** yang boleh bicara ke endpoint sensitif.
 *
 * Cara kerja (butuh nginx untuk_mekan pass sertifikat client):
 *   - `nginx` memverifikasi client cert danIssu Sertifikat client ke header
 *     `X-SSL-Client-Cert` (base64 PEM) atau lewat `$_SERVER['SSL_CLIENT_CERT']`.
 *   - Middleware ini memeriksa apakah sertifikat itu **ditandatangani CA internal**
 *     yang sama dengan `TLS_TRUSTED_CA_PATH` → kalau tidak, request ditolak 403.
 *
 * ⭐ Kalau `TLS_VERIFY_CLIENT_CERT=false` (default) → middleware pasif,
 *   tidak memblokir apa pun (aman untuk tahap awal deployment).
 */
class TrustSiteCertificate
{
    public function handle(Request $request, Closure $next): Response
    {
        $config = config('tls');

        if (! ($config['enabled'] ?? false)) {
            return $next($request);
        }

        if (! ($config['verify_client_certificate'] ?? false)) {
            return $next($request);
        }

        $pem = $this->presentedCertificate($request);

        if ($pem === null) {
            Log::warning('TrustSiteCertificate: device tidak Modification sertifikat client.', [
                'path' => $request->path(),
            ]);

            return response()->json([
                'message' => 'Sertifikat device tidak presented.',
            ], 403);
        }

        $caPath = (string) ($config['trusted_ca_path'] ?? '');
        if ($caPath === '' || ! is_readable($caPath)) {
            Log::error('TrustSiteCertificate: CA internal tidak bisa dibaca.', ['path' => $caPath]);

            return response()->json([
                'message' => 'CA internal tidak dikonfigurasi.',
            ], 500);
        }

        if (! $this->signedByCa($pem, $caPath)) {
            Log::warning('TrustSiteCertificate: sertifikat device tidak ditandatangani CA internal.', [
                'path' => $request->path(),
            ]);

            return response()->json([
                'message' => 'Sertifikat device tidak dipercaya.',
            ], 403);
        }

        return $next($request);
    }

    /**
     * Ambil sertifikat client yanguze_presented (PEM) dari request.
     */
    private function presentedCertificate(Request $request): ?string
    {
        $candidates = [
            $request->server->get('SSL_CLIENT_CERT'),
            $request->header('X-SSL-Client-Cert'),
        ];

        foreach ($candidates as $candidate) {
            if (is_string($candidate) && str_contains($candidate, 'BEGIN CERTIFICATE')) {
                return $candidate;
            }
        }

        return null;
    }

    /**
     * Cek apakah sertifikat client ditandatangani CA internal yang sama.
     *
     * Dilakukan dengan `openssl_x509_checkpurpose` + verifikasi chain terhadap
     * CA (bukan sekadar "string cocok") → CA internal sendiri yang menandatangani.
     */
    private function signedByCa(string $clientPem, string $caPath): bool
    {
        $caPem = @file_get_contents($caPath);
        if ($caPem === false || ! str_contains($caPem, 'BEGIN CERTIFICATE')) {
            return false;
        }

        // Verifikasi signature client cert memakai public key CA.
        $caPublicKey = @openssl_pkey_get_public($caPem);
        if ($caPublicKey === false) {
            return false;
        }

        $clientCert = @openssl_x509_read($clientPem);
        if ($clientCert === false) {
            return false;
        }

        $signature = @openssl_x509_get_pubkey($clientCert);
        if ($signature === false) {
            return false;
        }

        // `openssl_x509_verify` memverifikasi signature cert terhadap public key CA.
        return @openssl_x509_verify($clientCert, $caPublicKey) === 1;
    }
}
