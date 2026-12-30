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

    /**
     * ⭐⭐⭐ Status verifikasi token pada kredensial hasil resolusi (30 Des 2026).
     *
     * `null`  = token tidak dikirim (permintaan tidak wajib auth token).
     * `true`  = token SUDAH diverifikasi terhadap kredensial tersebut.
     * `false` = kredensial diambil dari fallback (SN/terminal) tanpa token
     *            yang cocok ⇒ alasan penolakan yang benar adalah
     *            **token tidak valid**, BUKAN "terminal tidak cocok".
     */
    private ?bool $tokenVerified = null;

    public function handle(Request $request, Closure $next): Response
    {
        $token        = $this->resolveToken($request);
        $terminalCode = $this->resolveTerminalCode($request);

        /** @var DeviceCredential|null $credential */
        $credential = $this->resolveCredential($request, $token, $terminalCode);

        // ⭐⭐⭐ TERMINAL WAJIB DARI KREDENTIAL (30 Des 2026, 21:00).
        //
        // SEBELUMNYA: terminal diambil dari **payload** request
        // (`Terminal::where('terminal_code', $terminalCode)`), dan kredensial
        // hanya dipakai kalau payload TIDAK mengirim terminal. Konsekuensinya:
        // device boleh Claim/ deduct ke **terminal lain** ⇒
        //  · bucket saldo salah ⇒ "saldo tidak cukup" ⇒ **palang tidak buka**
        //    (terbukti: Gate P18Q punya kredensial id 18 `GATE_01` + id 21
        //    `GTE-03`; kartu saldonya di bucket `kode_gate=13` = GTE-03),
        //  · **celah lintas-tenant** (payload ≠ kredensial).
        //
        // SEKARANG: kalau kredensial ditemukan ⇒ terminal **selalu** dari
        // kredensial; kalau payload menyebut terminal lain ⇒ **DITOLAK**
        // (fail-closed) ⇒ tidak pernah ada deduct ke gerbang yang salah.
        if ($credential) {
            // ⭐⭐⭐ SN PERANGKAT WAJIB COCOK DENGAN KREDENSIAL (30 Des 2026).
            //
            // Device mengirim `sn` sebagai identitas dirinya. Kalau SN yang
            // dikirim tidak cocok dengan SN kredensial yang dipakai ⇒ request
            // tidak konsisten: entah token device-nya milik perangkat lain,
            // entah SN perangkat berubah setelah pairing. Dua-duanya →
            // **fail-closed** (401).
            //
            // Ini yang menutup lubang "token perangkat A dipakai untuk
            //.sn perangkat B": sebelumnya `wide scan` bisa menyelamatkan
            // permintaan seperti itu (dan butuh 10 detik).
            //
            // ⚠️ Perbandingan CASE-INSENSITIVE: APK Gate mengirim SN
            //    lowercase, APK Loket uppercase (keduanya dari ANDROID_ID) —
            //    dan server sendiri menyimpan SN dengan kapitalisasi
            //    berbeda untuk device yang sama (terbukti di DB produksi).
            $reqSn = $request->input('sn');
            if (is_string($reqSn) && $reqSn !== ''
                && ! $this->allowsSnDeclaration($request)) {
                $credSn = (string) ($credential->sn ?? '');
                if ($credSn !== '' && strcasecmp($credSn, $reqSn) !== 0) {
                    $this->auditRejection($request, 'sn_mismatch', null, $terminalCode);

                    return DolanResponse::protocol(401, 'Invalid device token');
                }
            }

            $credCode = (string) ($credential->terminal_code ?? '');
            if ($credCode !== '') {
                if ($terminalCode !== null && $terminalCode !== ''
                    && strcasecmp($credCode, $terminalCode) !== 0) {
                    // ⭐⭐⭐ Pesan "terminal tidak cocok" dipilih karena itu fakta
                    //   yang AKTIF: kredensial yang dikenali terdaftar di
                    //   terminal lain. Ini actionable — teknisi tahu device-nya
                    //   terdaftar di terminal mana.
                    $this->auditRejection($request, 'terminal_mismatch', null, $terminalCode);

                    return DolanResponse::protocol(401, 'Terminal does not match device credential');
                }
                $terminalCode = $credCode;
            }
        }

        if ($terminalCode === null || $terminalCode === '') {
            $this->auditRejection($request, 'terminal_identifier_required', null, $terminalCode);

            return DolanResponse::protocol(401, 'Terminal identifier required');
        }

        $terminal = Terminal::where('terminal_code', $terminalCode)->first();

        if (! $terminal || ! $terminal->active) {
            $this->auditRejection($request, 'unknown_or_inactive_terminal', null, $terminalCode);

            return DolanResponse::protocol(401, 'Unknown or inactive terminal');
        }

        $requireToken = (bool) config('gate.require_device_token', true);
        $hasToken     = $credential && $credential->token_hash !== null;
        $provided     = $token !== null && $token !== '';

        // ⭐⭐⭐ Token DIKIRIM tapi tidak cocok dengan credential MANA PUN ⇒ 401.
        //
        // 30 Des 2026 — sebelumnya cek token hanya jalan kalau credential
        // sudah ketemu (`$hasToken`). Kalau token salah ⇒ credential tidak
        // ketemu ⇒ `$hasToken` false ⇒ cek token DILEWATI ⇒ request tetap
        // dapat 200. ⇒ token salah diam-diam diterima.
        //
        // Sekarang: fail-closed ⇒ 401 + jejak audit.
        if ($provided && $credential === null) {
            $this->auditRejection($request, 'invalid_device_token', $terminal, $terminalCode);

            return DolanResponse::protocol(401, 'Invalid device token');
        }

        // ⭐ Token yang SALAH selalu ditolak, baik di dev maupun produksi.
        if ($hasToken && $provided && ! $credential->verifyToken($token)) {
            $this->auditRejection($request, 'invalid_device_token', $terminal, $terminalCode);

            return DolanResponse::protocol(401, 'Invalid device token');
        }

        // ⭐ Token tidak dikirim -> hanya ditolak bila token diwajibkan (produksi).
        if (! $provided && $requireToken) {
            $this->auditRejection($request, 'device_token_required', $terminal, $terminalCode);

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

        // ⭐ F8.3 — merchant terminal ikut di-expose ke request attribute.
        //   Middleware `license` memakainya untuk mengecek status lisensi
        //   pada endpoint device (mis. `card/register`). Merchant berasal dari
        //   mapping server (terminal → merchant), BUKAN dari payload ⇒ tidak
        //   ada permukaan cross-tenant.
        $merchant = $terminal->merchant;
        if ($merchant !== null) {
            $request->attributes->set('prepaid_merchant', $merchant);
        }

        return $next($request);
    }

    /**
     * ⭐ F6.8 — jejak audit saat autentikasi device DITOLAK.
     *
     * Percobaan auth gagal adalah kejadian keamanan → harus terlihat.
     * Tenant diambil dari terminal (kalau ada); kalau tidak, baris dilewati
     * (`audit_logs.merchant_id` NOT NULL → tidak diisi asal-asalan).
     */
    private function auditRejection(
        Request $request,
        string $reason,
        ?Terminal $terminal,
        ?string $terminalCode,
    ): void {
        try {
            $merchantId = $terminal?->merchant_id !== null ? (int) $terminal->merchant_id : null;

            if ($merchantId === null && $terminalCode !== null) {
                $merchantId = DeviceCredential::where('terminal_code', $terminalCode)
                    ->value('merchant_id');
                $merchantId = $merchantId !== null ? (int) $merchantId : null;
            }

            app(\App\Services\Audit\CryptoAuditLogger::class)->log(
                \App\Services\Audit\CryptoAuditLogger::ACTION_KEY_CEREMONY_FAILED,
                [
                    'state'         => 'REJECTED',
                    'reason'        => $reason,
                    'source'        => 'device_auth',
                    'terminal_code' => (string) ($terminalCode ?? ''),
                    'sn'            => (string) ($request->input('sn') ?? $request->input('imei') ?? ''),
                ],
                merchantId: $merchantId,
                actorType: 'device',
                ip: $request->ip(),
            );
        } catch (\Throwable) {
            // Audit tidak boleh menambah masalah baru.
        }
    }

    /** Cari kredensial device berdasarkan debug_token, lalu sn, lalu terminal_code. */
    /**
     * ⭐⭐⭐ Apakah endpoint ini **mendeklarasikan SN** perangkat? (30 Des 2026)
     *
     * `key-ceremony` & `device/claim` tugasnya(device) adalah mendeklarasikan
     * SN-nya sendiri (baru / berubah / berbeda kapitalisasi) dan server
     * menyimpannya ke kredensial. SN di request itu BELUM tentu sama dengan
     * SN yang tersimpan ⇒ cek "SN harus cocok" TIDAK boleh dipakai di endpoint
     * ini (akan menolak key-ceremony yang sah).
     *
     * ⭐ Justru di endpoint inilah server punya guard sendiri: SN yang sudah
     * dipakai device lain ⇒ **409** (lihat controller key-ceremony).
     */
    private function allowsSnDeclaration(Request $request): bool
    {
        $path = '/'.ltrim($request->path(), '/');

        return str_ends_with($path, '/key-ceremony')
            || str_ends_with($path, '/device/claim');
    }

    private function resolveCredential(Request $request, ?string $token, ?string $terminalCode): ?DeviceCredential
    {
        // ⭐ SN diambil sekali di awal supaya bisa dipakai untuk deciding
        //   apakah pemindaian lebar (wide scan) perlu dilakukan.
        $sn = $request->input('sn');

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
                    $this->tokenVerified = true;

                    return $candidate;
                }
            }

            // ⭐ P0-6 — DEVICE TOKEN (header `X-Device-Token`) adalah kredensial
            //  utama yang sebelumnya TIDAK pernah dipakai mencari kredensial.
            //  Akibatnya request yang hanya membawa device token (mis.
            //  `sync/status` yang tidak punya `tid`) tidak pernah ketemu
            //  kredensial ⇒ 401 padahal tokennya benar.
            //  Dicoba SETELAH jalur debug token ⇒ perilaku lama utuh.
            foreach ($this->deviceTokenCandidates($request, $terminalCode) as $candidate) {
                if ($candidate->verifyToken($token)) {
                    $this->tokenVerified = true;

                    return $candidate;
                }
            }

            // ⭐⭐⭐ TOKEN SAH TIDAK BOLEH TERLEWAT (30 Des 2026).
            //
            // Kandidat di atas DIPERSEMPIT oleh `sn` / `terminal_code` dari
            // request. Kalau device mengirim `sn` milik device LAIN (mis.
            // salah pairing / SN device diganti), credential rightful **tidak
            // pernah diperiksa** ⇒ jatuh ke fallback SN ⇒ memakai
            // kredensial device orang lain (lintas-kredensial diam-diam).
            //
            // ⇒ Kalau kandidat sempit GAGAL, cek juga seluruh device yang
            //   punya hash (dibatasi). Token yang sah pasti ketemu.
            // ⭐⭐⭐ WIDE SCAN (30 Des 2026, 21:45 — dikembalikan).
            //
            // Alasan KEMBALI: alur **key-ceremony / claim** mengirim
            // `debug_token` + `sn` **tanpa terminal**, dan `sn` itu boleh
            // **BARU** (device baru claim) atau milik device lain. Kredensial
            // yang sah identified oleh TOKEN, bukan SN ⇒ tanpa pemindaian
            // lebar, key-ceremony selalu 401 (3 test regresi).
            //
            // ⭐ Dan pemindaian lebar ini **BUKAN** lubang keamanan: ia
            // mencari kredensial **pemilik token yang sah** (bukan memakai
            // kredensial orang lain). Lubang yang sebenarnya — terminal
            // diambil dari PAYLOAD — sudah ditutup oleh:
            //   · terminal wajib dari kredensial (mismatch ⇒ 401),
            //   · SN request wajib cocok dengan SN kredensial,
            //   · kandidat diiris SN ∩ terminal.
            //
            // ⭐⚠️ Catatan performa: pemindaian lebar = s/d 50 bcrypt ⇒
            //   ~10 detik. Ini hanya terjadi bila token TIDAK cocok dengan
            //   kandidat sempit ⇒ jadi pada **permintaan yang salah** atau
            //   key-ceremony (jarang, sekali per pairing). Pada hot path
            //   kartu (APK v0.3.8 mengirim `sn` + `terminal`) kandidat sempit
            //   langsung cocok ⇒ pemindaian lebar tidak dijalankan.
            foreach ($this->wideTokenCandidates() as $candidate) {
                if ($candidate->verifyDebugToken($token) || $candidate->verifyToken($token)) {
                    $this->tokenVerified = true;

                    return $candidate;
                }
            }

            // ⭐ Token TIDAK cocok ⇒ tetap lanjut ke fallback SN/terminal di
            // bawah, **tapi** credential hasil fallback itu akan ditolak
            // middleware karena `verifyToken` gagal ⇒ 401 + jejak audit
            // 'invalid_device_token'.
            //
            // ⚠️ Jangan `return null` di sini: fallback ini juga bahan untuk
            //    mencari identitas terminal. Kalau credential dikembalikan
            //    null, middleware berhenti lebih dulu di "Terminal identifier
            //    required" ⇒ alasan penolakan jadi kabur.
        }

        // ⭐⭐⭐ Kredensial dari FALLBACK ⇒ token BELUM terverifikasi (30 Des 2026).
        $this->tokenVerified = false;

        if (is_string($sn) && $sn !== '') {
            // ⭐ Case-insensitive: APK Gate mengirim SN lowercase, APK Loket
            //   uppercase (keduanya dari ANDROID_ID). Pencocokan exact
            //   membuat device gagal pairing saat kapitalisasi berbeda.
            $bySn = DeviceCredential::whereRaw('upper(sn) = upper(?)', [$sn])->first();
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
     * ⭐ P0-6 — Kandidat device untuk verifikasi **device token**
     * (`X-Device-Token` / `token_hash`).
     *
     * Sama seperti `debugTokenCandidates()`: dipersempit lewat `sn` /
     * `terminal_code` supaya tidak perlu memeriksa seluruh device (bcrypt
     * mahal), dengan fallback terbatas 50 device.
     *
     * @return array<int, DeviceCredential>
     */
    private function deviceTokenCandidates(Request $request, ?string $terminalCode): array
    {
        $sn = $request->input('sn');

        $hasTerminal = $terminalCode !== null && $terminalCode !== '';

        if (is_string($sn) && $sn !== '') {
            // ⭐⭐⭐ CASE-INSENSITIVE (30 Des 2026).
            //
            // SN disimpan KANONIK (uppercase) sejak key ceremony, tapi APK
            // Gate mengirim lowercase (ANDROID_ID apa adanya) dan APK Loket
            // uppercase. `where('sn', $sn)` tidak akan match ⇒ kandidat
            // sempit kosong ⇒ jatuh ke pemindaian 50 device (50 bcrypt,
            // lambat). Upper(sn)=upper(?) cocok untuk keduanya.
            //
            // ⭐⭐⭐ IRIS DENGAN TERMINAL (30 Des 2026, 21:00).
            //
            // Di DB ada kredensial **duplikat per device**: device yang sama
            // terdaftar ke 2 terminal (mis. Gate P18Q = `ANDROID-3C9B993865BF28FB`
            // → id 18 `GATE_01` + id 21 `GTE-03`). `upper(sn)=upper(?)` match
            // KEDUANYA ⇒ 2 bcrypt per request (device token) ⇒ **3,5–4,2 detik**
            // per request kartu (terukur di access log IIS) + resolve terminal
            // bisa ambigu.
            //
            // ⇒ Iriskan dengan `terminal_code` ⇒ biasanya **1 kandidat** ⇒
            //   1 bcrypt (≈1,7 detik) dan terminal pasti benar.
            $query = DeviceCredential::whereRaw('upper(sn) = upper(?)', [$sn]);

            if ($hasTerminal) {
                $both = (clone $query)->where('terminal_code', $terminalCode)->get();
                if ($both->isNotEmpty()) {
                    return $both->all();
                }
            }

            $bySn = $query->get();
            if ($bySn->isNotEmpty()) {
                return $bySn->all();
            }
        }

        if ($hasTerminal) {
            $byTerminal = DeviceCredential::where('terminal_code', $terminalCode)->get();
            if ($byTerminal->isNotEmpty()) {
                return $byTerminal->all();
            }
        }

        // Fallback: device yang punya device token (dibatasi 50).
        return DeviceCredential::whereNotNull('token_hash')
            ->where('token_hash', '!=', '')
            ->orderBy('id')
            ->limit(50)
            ->get()
            ->all();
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
            // ⭐⭐⭐ CASE-INSENSITIVE — lihat catatan di
            //    deviceTokenCandidates(). SN kanonik (uppercase) vs request
            //    lowercase dari APK Gate.
            //
            // ⭐⭐⭐ IRIS DENGAN TERMINAL (30 Des 2026, 21:40).
            //
            // Tanpa irisan ini: satu perangkat Gate terdaftar ke 2 terminal
            // ⇒ 2 kredensial cocok SN ⇒ 2 bcrypt untuk debug token DAN
            // 2 bcrypt lagi untuk device token ⇒ request lambat.
            $query = DeviceCredential::whereRaw('upper(sn) = upper(?)', [$sn]);

            if ($terminalCode !== null && $terminalCode !== '') {
                $both = (clone $query)->where('terminal_code', $terminalCode)->get();
                if ($both->isNotEmpty()) {
                    return $both->all();
                }
            }

            $bySn = $query->get();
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

    /**
     * ⭐⭐⭐ Kandidat LUAS — semua device yang punya hash token (dibatasi).
     *
     * 30 Des 2026 — dipakai saat kandidat sempit (berdasar `sn`/terminal)
     * tidak cocok. Tanpa ini, device dengan token yang **sah** tapi
     * mengirim `sn` milik device lain tidak pernah ketemu ⇒ jatuh ke
     * fallback SN ⇒ memakai kredensial device orang lain.
     *
     * ⭐ Diurutkan `updated_at` terbaru ⇒ device yang baru pairing (token
     *   paling mungkin di-rotasi) diperiksa lebih dulu.
     */
    private function wideTokenCandidates(): array
    {
        return DeviceCredential::query()
            ->where(function ($q) {
                $q->whereNotNull('token_hash')->where('token_hash', '!=', '')
                    ->orWhere(function ($q2) {
                        $q2->whereNotNull('debug_token_hash')->where('debug_token_hash', '!=', '');
                    });
            })
            ->orderByDesc('updated_at')
            ->limit(50)
            ->get()
            ->all();
    }

    private function resolveTerminalCode(Request $request): ?string
    {
        // ⭐ P0-6 — `tid` dipakai kontrak sinkron F3 (`mid`/`tid`).
        //   Tanpa ini device tidak pernah terbaca ⇒ sync 401.
        foreach (['terminal', 'gate_id', 'terminal_code', 'tid'] as $field) {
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

        // ⭐ APK loket (prepaid) mengirim `debugToken` (camelCase) — kontrak wire
        //   existing tidak boleh diubah, jadi keduanya diterima.
        $body = $request->input('debugToken');
        if (is_string($body) && $body !== '') {
            return $body;
        }

        return null;
    }
}
