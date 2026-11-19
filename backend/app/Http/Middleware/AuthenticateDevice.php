<?php

namespace App\Http\Middleware;

use App\Models\DeviceCredential;
use App\Models\Terminal;
use App\Services\Gate\DebugTokenHasher;
use App\Support\Gate\DolanResponse;
use Closure;
use Illuminate\Http\Request;
use Symfony\Component\HttpFoundation\Response;

/**
 * Autentikasi device gate.
 *
 * ⭐ Device gate (APK) TIDAK mengirim header Authorization:
 *   - key-ceremony mengirim `debug_token` + `sn` (TANPA terminal code)
 *   - endpoint lain mengirim `terminal` / `gate_id`
 * Jadi identitas device dicari lewat: debug_token -> sn -> terminal_code.
 *
 * Token disimpan hash di `device_credentials.token_hash`.
 */
class AuthenticateDevice
{
    public function __construct(private readonly DebugTokenHasher $hasher) {}

    public function handle(Request $request, Closure $next): Response
    {
        $token        = $this->resolveToken($request);
        $terminalCode = $this->resolveTerminalCode($request);

        /** @var DeviceCredential|null $credential */
        $credential = $this->resolveCredential($request, $token, $terminalCode);

        if ($credential && ! $terminalCode) {
            $terminalCode = $credential->terminal_code;
        }

        if ($terminalCode === null || $terminalCode === '') {
            return DolanResponse::protocol(401, 'Terminal identifier required');
        }

        $terminal = Terminal::where('terminal_code', $terminalCode)->first();

        if (! $terminal || ! $terminal->active) {
            return DolanResponse::protocol(401, 'Unknown or inactive terminal');
        }

        $requireToken = (bool) config('gate.require_device_token', true);
        $hasToken     = $credential && $credential->token_hash !== null;
        $provided     = $token !== null && $token !== '';

        // ⭐ Token yang SALAH selalu ditolak, baik di dev maupun produksi.
        if ($hasToken && $provided && ! $credential->verifyToken($token)) {
            return DolanResponse::protocol(401, 'Invalid device token');
        }

        // ⭐ Token tidak dikirim -> hanya ditolak bila token diwajibkan (produksi).
        if (! $provided && $requireToken) {
            return DolanResponse::protocol(401, 'Device token required');
        }

        // Tandai terminal online + waktu terakhir terlihat.
        $terminal->forceFill([
            'online'     => true,
            'updated_at' => now(),
        ])->save();

        if ($credential) {
            $credential->forceFill(['last_seen_at' => now()])->save();
        }

        $request->attributes->set('gate_terminal', $terminal);
        $request->attributes->set('gate_credential', $credential);

        return $next($request);
    }

    /** Cari kredensial device berdasarkan debug_token, lalu sn, lalu terminal_code. */
    private function resolveCredential(Request $request, ?string $token, ?string $terminalCode): ?DeviceCredential
    {
        if ($token !== null && $token !== '') {
            // ⭐ F6.7 — device LEGACY: `debug_token` masih plaintext (belum di-backfill).
            //   Ditemukan lalu LANGSUNG di-upgrade ke hash (lazy re-hash) supaya
            //   plaintext tidak menetap di DB.
            $legacy = DeviceCredential::where('debug_token', $token)->first();
            if ($legacy) {
                $this->hasher->migrate($legacy);

                return $legacy;
            }

            // ⭐ Device dengan token ter-hash → kandidat dicocokkan lalu dicek bcrypt.
            foreach ($this->debugTokenCandidates($request, $terminalCode) as $candidate) {
                if ($candidate->verifyDebugToken($token)) {
                    return $candidate;
                }
            }
        }

        $sn = $request->input('sn');
        if (is_string($sn) && $sn !== '') {
            $bySn = DeviceCredential::where('sn', $sn)->first();
            if ($bySn) {
                return $bySn;
            }
        }

        if ($terminalCode !== null && $terminalCode !== '') {
            return DeviceCredential::where('terminal_code', $terminalCode)->first();
        }

        return null;
    }

    /**
     * Kandidat device untuk verifikasi `debug_token` ter-hash.
     *
     * ⭐ Diperkecil lewat `sn` / `terminal_code` supaya tidak perlu memeriksa
     *   seluruh device (bcrypt mahal). Fallback terakhir: device yang punya hash
     *   (dibatasi) — dipakai saat request hanya membawa token.
     *
     * @return array<int, DeviceCredential>
     */
    private function debugTokenCandidates(Request $request, ?string $terminalCode): array
    {
        $sn = $request->input('sn');

        if (is_string($sn) && $sn !== '') {
            $bySn = DeviceCredential::where('sn', $sn)->get();
            if ($bySn->isNotEmpty()) {
                return $bySn->all();
            }
        }

        if ($terminalCode !== null && $terminalCode !== '') {
            $byTerminal = DeviceCredential::where('terminal_code', $terminalCode)->get();
            if ($byTerminal->isNotEmpty()) {
                return $byTerminal->all();
            }
        }

        // Fallback: device yang punya hash (dibatasi 50 agar tidak melelahkan).
        return DeviceCredential::whereNotNull('debug_token_hash')
            ->where('debug_token_hash', '!=', '')
            ->orderBy('id')
            ->limit(50)
            ->get()
            ->all();
    }

    private function resolveTerminalCode(Request $request): ?string
    {
        foreach (['terminal', 'gate_id', 'terminal_code'] as $field) {
            $value = $request->input($field);
            if (is_string($value) && $value !== '') {
                return $value;
            }
        }

        $header = $request->header('X-Terminal');

        return is_string($header) && $header !== '' ? $header : null;
    }

    private function resolveToken(Request $request): ?string
    {
        $header = $request->header(config('gate.token_header', 'X-Device-Token'));
        if (is_string($header) && $header !== '') {
            return $header;
        }

        $body = $request->input('debug_token');
        if (is_string($body) && $body !== '') {
            return $body;
        }

        return null;
    }
}
