<?php

namespace App\Http\Middleware;

use Closure;
use Illuminate\Http\Request;
use Symfony\Component\HttpFoundation\Response;

/**
 * ⭐ F6.6 — Paksa HTTPS + header keamanan.
 *
 * Kenapa: server onsite diakses tablet lewat LAN. Tanpa HTTPS:
 *   - `getUserMedia` (kamera scan QR) **tidak boleh jalan** di luar secure context
 *     → PWA + scan QR mati total;
 *   - token device & cookie sesi bisa di-sniff di jaringan lokal.
 *
 * Perilaku:
 *   - Request HTTP → **redirect 301** ke HTTPS (kecuali path/host yang dikecualikan).
 *   - Request HTTPS → ditambahkan header HSTS + header keamanan.
 *   - `X-Forwarded-Proto` dipercaya **hanya** bila request datang dari proxy
 *     lokal (remote addr loopback) → mencegah attacker memalsukan header.
 */
class ForceHttps
{
    public function handle(Request $request, Closure $next): Response
    {
        $config = config('tls');

        // ⭐ CSP nonce — WAJIB dibuat SEBELUM view dirender, lalu di-share ke
        //   seluruh blade sebagai $cspNonce. Nilai yang sama diitu ke header
        //   Content-Security-Policy (lihat bawah). Efeknya: hanya <script>
        //   inline yang membawa nonce milik halaman ini yang boleh jalan.
        //   Tanpa ini CSP `script-src 'self'` memblokir semua script inline
        //   → helper Alpine (licensePanel/formatDate) tidak terdefinisi →
        //   panel admin mati total.
        $nonce = base64_encode(random_bytes(16));
        \Illuminate\Support\Facades\View::share('cspNonce', $nonce);

        if (! ($config['enabled'] ?? false)) {
            // TLS dimatikan (dev lokal) → jangan sentuh apa pun.
            return $next($request);
        }

        if ($this->shouldSkip($request)) {
            return $next($request);
        }

        if (! $request->isSecure()) {
            $url = $this->httpsUrl($request);

            return redirect($url, 301);
        }

        $response = $next($request);

        // HSTS hanya bermakna di koneksi HTTPS.
        $maxAge = (int) ($config['hsts_max_age'] ?? 0);
        if ($maxAge > 0) {
            $hsts = 'max-age='.$maxAge;
            if ($config['hsts_subdomains'] ?? false) {
                $hsts .= '; includeSubDomains';
            }
            $response->headers->set('Strict-Transport-Security', $hsts);
        }

        foreach (($config['headers'] ?? []) as $header => $value) {
            if (! $response->headers->has($header)) {
                // Nonce CSP harus sama dengan yang di-share ke view.
                $value = $header === 'Content-Security-Policy'
                    ? str_replace('{nonce}', $nonce, $value)
                    : $value;
                $response->headers->set($header, $value);
            }
        }

        return $response;
    }

    /**
     * Path/host yang tidak boleh di-redirect (health check, dev lokal).
     */
    private function shouldSkip(Request $request): bool
    {
        $config = config('tls');

        foreach ((array) ($config['exempt_paths'] ?? []) as $path) {
            if ($path !== '' && $request->is($path)) {
                return true;
            }
        }

        $host = (string) $request->getHost();
        foreach ((array) ($config['exempt_hosts'] ?? []) as $exempt) {
            if ($exempt !== '' && strcasecmp($host, $exempt) === 0) {
                return true;
            }
        }

        return false;
    }

    /**
     * Bangun URL HTTPS absolut dari request saat ini.
     *
     * Port eksplisit (bukan 80/443) dipertahankan supaya reverse proxy
     * non-standar (mis. 8443) tidak hilang.
     */
    private function httpsUrl(Request $request): string
    {
        $host = $request->getHost();
        $port = (int) $request->getPort();

        if ($port > 0 && ! in_array($port, [80, 443], true)) {
            return 'https://'.$host.':'.$port.$request->getRequestUri();
        }

        return 'https://'.$host.$request->getRequestUri();
    }
}
