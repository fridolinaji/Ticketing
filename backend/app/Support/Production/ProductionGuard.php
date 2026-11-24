<?php

namespace App\Support\Production;

/**
 * ⭐ P0-2 — Penjaga konfigurasi produksi.
 *
 * ⭐ Prinsip: **sistem produksi harus GAGAL CEPAT**, bukan berjalan dengan
 *   konfigurasi setengah jadi yang tidak aman (debug nyala, cookie tanpa Secure,
 *   APP_KEY kosong, token internal kosong).
 *
 * Aturan yang dipakai:
 *  - `fatal`  → app TIDAK BOOT (paling aman: lebih baik down daripada bocor)
 *  - `warning`→ app boot, tapi dicatat di log supaya terlihat
 *
 * Fungsinya **murni** (tidak menyentuh container/IO) ⇒ bisa diuji tanpa app.
 */
final class ProductionGuard
{
    /** @var array<int, array{level: string, code: string, message: string}> */
    private array $violations = [];

    /**
     * Periksa konfigurasi.
     *
     * @param array<string, mixed> $config
     * @return array<int, array{level: string, code: string, message: string}>
     */
    public function check(array $config): array
    {
        $this->violations = [];

        // ── Wajib: debug harus mati ──────────────────────────────────
        if ($this->bool($config, 'app.debug')) {
            $this->fatal('debug_on', 'APP_DEBUG=true di produksi — stack trace bisa bocor ke user.');
        }

        // ── Wajib: APP_KEY ada ───────────────────────────────────────
        if (trim((string) $this->get($config, 'app.key', '')) === '') {
            $this->fatal('missing_app_key', 'APP_KEY kosong — session & enkripsi tidak jalan.');
        }

        // ── Wajib: cookie sesi Secure + HttpOnly ─────────────────────
        if (! $this->bool($config, 'session.secure')) {
            $this->fatal('session_not_secure', 'SESSION_SECURE_COOKIE harus true di produksi — cookie sesi bisa bocor lewat http://.');
        }

        if (! $this->bool($config, 'session.http_only')) {
            $this->fatal('session_not_http_only', 'SESSION_HTTP_ONLY harus true — cookie sesi bisa dibaca JavaScript.');
        }

        // ── Wajib: token service internal ────────────────────────────
        if (trim((string) $this->get($config, 'services.internal.token', '')) === '') {
            $this->fatal('missing_internal_token', 'INTERNAL_SERVICE_TOKEN kosong — route internal akan menolak semua request (fail-closed) dan crypto-service tidak bisa bicara.');
        }

        // ── Wajib: device token aktif ───────────────────────────────
        //   Tanpa ini API device hanya dijaga kode terminal yang
        //   ditebak (mis. GATE01) ⇒ siapa pun di LAN bisa redeem tiket.
        if (! $this->bool($config, 'gate.require_device_token')) {
            $this->fatal('device_token_not_required', 'GATE_REQUIRE_DEVICE_TOKEN harus true di produksi — API device hanya dijaga kode terminal yang bisa ditebak.');
        }

        // ── Peringatan: APP_URL harus https ──────────────────────────
        $url = (string) $this->get($config, 'app.url', '');
        if ($url !== '' && ! str_starts_with($url, 'https://')) {
            $this->warning('app_url_not_https', "APP_URL belum https ({$url}) — cookie Secure akan ditolak browser.");
        }

        // ── Peringatan: log level ────────────────────────────────────
        $level = (string) $this->get($config, 'logging.default', 'stack');
        if ($level === 'debug') {
            $this->warning('log_level_debug', 'LOG_LEVEL=debug di produksi — log bisa berisi data sensitif & membesar.');
        }

        return $this->violations;
    }

    /** Violasi yang membuat app tidak boleh boot. */
    public function fatals(): array
    {
        return array_values(array_filter(
            $this->violations,
            fn (array $v) => $v['level'] === 'fatal',
        ));
    }

    /** Violasi yang hanya perlu dicatat. */
    public function warnings(): array
    {
        return array_values(array_filter(
            $this->violations,
            fn (array $v) => $v['level'] === 'warning',
        ));
    }

    private function fatal(string $code, string $message): void
    {
        $this->violations[] = ['level' => 'fatal', 'code' => $code, 'message' => $message];
    }

    private function warning(string $code, string $message): void
    {
        $this->violations[] = ['level' => 'warning', 'code' => $code, 'message' => $message];
    }

    /** Ambil nilai config dengan dukungan notasi titik ("app.debug"). */
    private function get(array $config, string $key, mixed $default = null): mixed
    {
        $value = $config;

        foreach (explode('.', $key) as $segment) {
            if (! is_array($value) || ! array_key_exists($segment, $value)) {
                return $default;
            }
            $value = $value[$segment];
        }

        return $value;
    }

    /** Nilai dianggap true kalau truthy (string "true"/"1" juga). */
    private function bool(array $config, string $key): bool
    {
        $value = $this->get($config, $key, false);

        if (is_string($value)) {
            return in_array(strtolower($value), ['1', 'true', 'on', 'yes'], true);
        }

        return (bool) $value;
    }
}
