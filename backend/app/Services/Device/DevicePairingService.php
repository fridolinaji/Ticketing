<?php

namespace App\Services\Device;

use App\Exceptions\DevicePairingException;
use App\Models\DeviceCredential;
use App\Models\DevicePairingCode;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Services\Gate\DeviceKeyService;
use Illuminate\Support\Carbon;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Str;

/**
 * ⭐⭐⭐ Pairing device — provisioning gerbang sederhana (Opsi A).
 *
 * Plan: `Plan-Provisioning-Gerbang-Sederhana-2026-12-17.md` Fase 2.
 *
 * Alur (3 field di layar tablet):
 * ```
 * Admin (panel Terminal)                Device (tablet)
 * ───────────────────────               ─────────────────
 * issue() → kode 6 digit  ──────►      redeem() → device_token
 *         (15 menit, 1x)                       shared_key_hex
 *                                               terminal_code
 *                                               sn
 * ```
 *
 * ⭐ **Kenapa device token TIDAK dihapus**: tanpa token, `device.auth` middleware
 * tidak bisa memastikan request berasal dari gerbang yang terdaftar ⇒ siapa pun
 * yang tahu `baseUrl` + `kode_gate` bisa meniru gerbang & memotong saldo palsu.
 * Kode pairing mengganti **"token diketik manual"**, BUKAN **"token ada"**.
 *
 * ⭐ **Kode 6 digit disimpan bcrypt** (bukan plaintext): 1.000.000 kombinasi
 * ⇒ hash polos (SHA-256) bisa di-brute-force dalam hitungan menit.
 *
 * ⭐ **Sekali pakai**: `consumed_at` diisi saat ditukar ⇒ kode yang sama tidak
 * bisa dipakai device lain.
 *
 * ⭐ **Terminal-bound**: kode issuance terikat 1 terminal. Device MENYIAPKAN
 * kode gate yang sama persis dengan kode gate milik terminal tersebut. Kalau
 * `kode_gate` device berbeda ⇒ DITOLAK (mencegah gerbang A memakai kode gerbang B).
 *
 * ⭐ **Pairing replaces manual setup**: `DeviceCredential` DIBUAT otomatis saat
 * redeem bila belum ada ⇒ admin tidak perlu jalankan `gate:device-key` manual
 * lagi. Kontrak lama tetap jalan (device lama sudah punya credential).
 */
class DevicePairingService
{
    /**
     * ⭐ Masa berlaku pairing code (menit).
     *
     * ⭐ 22 Des 2026: 15 → **1440 menit (24 JAM)**.
     * Alasan: operator tidak harus menunggu admin pada jendela 15 menit —
     * itu penyebab utama "setup provisioning makan waktu". Kode tetap SEKALI
     * PAKAI, jadi masa berlaku panjang tidak menambah risiko.
     */
    public const TTL_MINUTES = 1440;

    /** ⭐ Panjang device token (karakter). */
    public const TOKEN_LENGTH = 40;

    /**
     * ⭐ Panjang pairing code (karakter).
     *
     * ⭐ 22 Des 2026: 6 digit → **8 karakter alfanumerik**.
     * 6 digit = 1 juta kombinasi ⇒ mudah ditebak. 8 karakter alfanumerik
     * (62^8) jauh lebih mahal untuk ditebak, dan aman disalin/diketik
     * (tanpa simbol & tanpa spasi — pelajaran dari token device).
     */
    public const CODE_LENGTH = 8;

    public function __construct(private readonly DeviceKeyService $keys) {}

    // ═══════════════════════════════════════════════════════════════════
    // Terbitkan kode (sisi admin)
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Terbitkan pairing code untuk 1 terminal.
     *
     * @return array{code:string,expires_at:Carbon,terminal_code:string,kode_gate:int}
     */
    public function issue(int $terminalId, int $merchantId, int $kodeGate, ?int $createdBy = null): array
    {
        $terminal = Terminal::query()
            ->where('merchant_id', $merchantId)
            ->find($terminalId);

        if ($terminal === null) {
            throw DevicePairingException::invalidTerminal('Terminal tidak ditemukan.');
        }

        if (! $terminal->active) {
            throw DevicePairingException::invalidTerminal('Terminal tidak aktif.');
        }

        // ⭐ Hanya terminal bertipe GATE (code '2') atau LOKET (code '3').
        //   ⭐ 23 Des 2026 (Opsi B): Loket = alat kasir ⇒ juga butuh pairing P-A.
        //   POS/Kiosk/dll BUKAN device Ticketing ⇒ tetap ditolak.
        $type = TerminalType::query()->find($terminal->terminal_type_id);

        if (! TerminalType::isGateOrLoket($type?->name, $type?->code)) {
            throw DevicePairingException::invalidTerminal(
                'Pairing hanya untuk terminal bertipe Gate atau Loket.'
            );
        }

        // ⭐ Kode pairing WAJIB konsisten dengan mapping gerbang terminal ini.
        //   Kalau `kode_gate` admin ≠ mapping terminal ⇒ pairing ditolak
        //   (device akan scan dengan kode gate yang salah).
        $mappedGate = $this->mappedGateOf($terminal, $merchantId);

        if ($mappedGate === null) {
            throw DevicePairingException::invalidMapping(
                'Terminal ini belum dipetakan ke wahana (gate_sectors). '
                .'Petakan dulu di halaman Terminal.'
            );
        }

        if ($mappedGate !== $kodeGate) {
            throw DevicePairingException::invalidMapping(
                "Terminal ini terpakai untuk kode gate {$mappedGate}, bukan {$kodeGate}."
            );
        }

        // ⭐⭐⭐ 24 Des 2026 — FIX BUG LAPANGAN: kode **HURUF BESAR SAJA**,
        // tanpa karakter ambigu (O/0, I/1).
        //
        // BUG: kode sebelumnya campur huruf (`Str::password`) sementara APK
        // memaksa `value.uppercase()` sebelum mengirim ⇒ bcrypt *case-sensitive*
        // ⇒ ~98% kode pairing ditolak 401 ⇒ operator melihat "kode sudah
        // pernah dipakai" padahal kodenya baru.
        //
        // FIX: kode diterbitkan HURUF BESAR + angka tanpa karakter ambigu ⇒
        // aman di-ketik operator, aman di-scan, dan sama persis dengan yang
        // dikirim perangkat.
        $code = $this->generateCode(self::CODE_LENGTH);

        $expiresAt = now()->addMinutes(self::TTL_MINUTES);

        DevicePairingCode::create([
            'merchant_id' => $merchantId,
            'terminal_id' => $terminal->id,
            'kode_gate' => $kodeGate,
            // ⭐ Hash, bukan plaintext.
            'code_hash' => Hash::make($code),
            'expires_at' => $expiresAt,
            'created_by' => $createdBy,
        ]);

        return [
            'code' => $code,
            'expires_at' => $expiresAt,
            'terminal_code' => (string) $terminal->terminal_code,
            'kode_gate' => $kodeGate,
        ];
    }

    // ═══════════════════════════════════════════════════════════════════
    // Tukar kode → kredensial (sisi device)
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Tukar pairing code jadi kredensial device.
     *
     * @return array{terminal_code:string,device_token:string,shared_key_hex:string,sn:string,kode_gate:int}
     */
    public function redeem(int $kodeGate, string $code, string $sn): array
    {
        $code = trim($code);

        // ⭐ Backward-compatible: 6 digit (LAMA) ATAU 8 karakter (BARU).
        // Device lama di lapangan masih memakai kode 6 digit ⇒ jangan diputus.
        if (! preg_match('/^(\d{6}|[A-Za-z0-9]{8})$/', $code)) {
            throw DevicePairingException::invalidCode(
                'Kode pairing harus 6 digit atau 8 karakter.'
            );
        }

        // ⭐ Atomic one-time redemption: lock the matching active pairing row,
        //   replace the token, create/provision the credential and mark consumed
        //   in one transaction. Any failure rolls the entire operation back.
        return DB::transaction(function () use ($kodeGate, $code, $sn): array {
            // ⭐ Cari pairing AKTIF untuk gate ini. Kode disimpan bcrypt ⇒ tidak bisa
            //   difilter `WHERE code_hash = ...` ⇒ ambil kandidat aktif & cek satu
            //   per satu dengan Hash::check.
            $candidates = DevicePairingCode::query()
                ->where('kode_gate', $kodeGate)
                ->active()
                ->orderByDesc('id')
                ->lockForUpdate()
                ->get();

            $matches = [];

            foreach ($candidates as $candidate) {
                if ($this->codeMatches($code, $candidate->code_hash)) {
                    $matches[] = $candidate;
                }
            }

            if ($matches === []) {
                throw DevicePairingException::invalidCode(
                    'Kode pairing salah atau kedaluwarsa. Minta kode baru ke admin.'
                );
            }

            // ⭐ Pairing code hanya 6 digit; collision acak pada gate bersama
            //   tidak boleh memilih terminal secara diam-diam. Tolak semua match.
            if (count($matches) > 1) {
                throw DevicePairingException::invalidCode(
                    'Kode pairing ambigu. Minta admin menerbitkan kode baru.'
                );
            }

            $matched = $matches[0];

            // ⭐ Kode sudah terikat 1 terminal ⇒ TIDAK ada lagi tebak-terminal.
            $terminal = Terminal::query()
                ->where('merchant_id', $matched->merchant_id)
                ->lockForUpdate()
                ->find($matched->terminal_id);

            if ($terminal === null) {
                throw DevicePairingException::invalidTerminal('Terminal tidak ditemukan.');
            }

            if (! $terminal->active) {
                throw DevicePairingException::invalidTerminal('Terminal tidak aktif.');
            }

            // ⭐ Fail-closed: mapping terminal → gate harus MASIH sama seperti saat
            //   kode diterbitkan. Kalau mapping berubah/diubah admin ⇒ tolak.
            $mappedGate = $this->mappedGateOf($terminal, (int) $matched->merchant_id);

            if ($mappedGate !== $kodeGate) {
                throw DevicePairingException::invalidMapping(
                    'Mapping gerbang sudah berubah. Minta kode pairing baru ke admin.'
                );
            }

            $credential = $this->issueCredentialFor(
                $terminal,
                (int) $matched->merchant_id,
                $kodeGate,
                $sn,
            );

            // ⭐ Tandai dipakai (sekali pakai) — sebelum return, supaya kode yang
            //   sama tidak bisa dipakai device lain.
            $matched->forceFill([
                'consumed_at' => now(),
                'consumed_by_sn' => $sn,
            ])->save();

            return $this->credentialResult($terminal, $credential, $matched, $kodeGate, $sn);
        });
    }

    /**
     * ⭐ Alfabet kode pairing device.
     *
     * HURUF BESAR + angka, TANPA karakter ambigu:
     * · `O` vs `0`, `I` vs `1` ⇒ sering tertukar saat diketik/dibaca.
     * · 32 karakter ⇒ 32^8 ≈ 1,1 triliun kombinasi (cukup).
     */
    private const CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

    /**
     * ⭐ Generate kode pairing (huruf besar, tanpa karakter ambigu).
     *
     * Memakai `random_int` (CSPRNG) ⇒ tidak bisa ditebak.
     */
    private function generateCode(int $length): string
    {
        $alphabet = self::CODE_ALPHABET;
        $max = strlen($alphabet) - 1;
        $code = '';

        for ($i = 0; $i < $length; $i++) {
            $code .= $alphabet[random_int(0, $max)];
        }

        return $code;
    }

    /**
     * ⭐⭐⭐ Cocokkan kode pairing dengan hash-nya — **toleran huruf besar/kecil**.
     *
     * Kenapa: APK Gate/Loket historically memaksa `uppercase()` ⇒ device
     * mengirim huruf besar; sedangkan kode yang terbit sebelum 24 Des 2026 bisa
     * campur huruf. bcrypt bersifat *case-sensitive* ⇒ tanpa toleransi ini
     * kode yang BENAR ditolak dengan pesan "sudah pernah dipakai".
     *
     * ⚠️ Batas toleransi: hanya huruf besar↔kecil. Kode yang sudah terbit
     * campur huruf **harus diterbitkan ulang** agar bisa dipakai (kasus
     * campuran tidak bisa ditebak dari hash).
     */
    private function codeMatches(string $input, string $hash): bool
    {
        if (Hash::check($input, $hash)) {
            return true;
        }

        foreach ([strtoupper($input), strtolower($input)] as $variant) {
            if ($variant !== $input && Hash::check($variant, $hash)) {
                return true;
            }
        }

        return false;
    }

    /**
     * ⭐ CLAIM (P-A) — tukar (Kode Terminal + Kode Pairing) → kredensial device.
     *
     * BEDA dari `redeem()`: device TIDAK mengirim `kode_gate`. Server
     * menentukannya dari mapping `terminals` → `gate_sectors` →
     * `product_sectors.kode_gate`. Mapping ambigu (1 terminal → >1 gate)
     * ⇒ FAIL-CLOSED (tolak).
     *
     * ⚠️ `terminal_code` unik **per merchant** (bukan global) ⇒ kandidat
     *    terminal dicari lintas merchant lalu di-narrow oleh pairing code
     *    milik terminal tersebut (code di-bind ke `terminal_id`).
     *
     * @return array{terminal_code:string,device_token:string,shared_key_hex:string,sn:string,kode_gate:int}
     */
    public function claim(string $terminalCode, string $code, string $sn): array
    {
        $code = trim($code);

        if (! preg_match('/^(\d{6}|[A-Za-z0-9]{8})$/', $code)) {
            throw DevicePairingException::invalidCode(
                'Kode pairing harus 6 digit atau 8 karakter.'
            );
        }

        return DB::transaction(function () use ($terminalCode, $code, $sn): array {
            // ⭐ Kode terminal bisa ada di >1 merchant (uniq per merchant) ⇒
            //   kumpulkan semua kandidat, lalu(pairing code mengikat terminal).
            $terminalCandidates = Terminal::query()
                ->where('terminal_code', $terminalCode)
                ->lockForUpdate()
                ->get();

            if ($terminalCandidates->isEmpty()) {
                throw DevicePairingException::terminalNotFound('Terminal tidak ditemukan.');
            }

            $terminalIds = $terminalCandidates->pluck('id')->all();

            // ⭐ Cari pairing AKTIF untuk terminal-terminal kandidat.
            //   Kode disimpan bcrypt ⇒ tidak bisa difilter `WHERE code_hash`
            //   ⇒ ambil kandidat aktif & cek satu per satu dengan Hash::check.
            $candidates = DevicePairingCode::query()
                ->whereIn('terminal_id', $terminalIds)
                ->active()
                ->orderByDesc('id')
                ->lockForUpdate()
                ->get();

            $matches = [];

            foreach ($candidates as $candidate) {
                if ($this->codeMatches($code, $candidate->code_hash)) {
                    $matches[] = $candidate;
                }
            }

            if ($matches === []) {
                throw DevicePairingException::invalidCode(
                    'Kode pairing salah atau kedaluwarsa. Minta kode baru ke admin.'
                );
            }

            // ⭐ Kode yang cocok lebih dari satu terminal ⇒ ambigu, jangan
            //   pilih diam-diam.
            if (count($matches) > 1) {
                throw DevicePairingException::invalidCode(
                    'Kode pairing ambigu. Minta admin menerbitkan kode baru.'
                );
            }

            $matched = $matches[0];

            $terminal = $terminalCandidates->firstWhere('id', $matched->terminal_id);

            if ($terminal === null) {
                throw DevicePairingException::terminalNotFound('Terminal tidak ditemukan.');
            }

            if (! $terminal->active) {
                throw DevicePairingException::stateConflict('Terminal tidak aktif.');
            }

            // ⭐ Kode gate dari mapping server (bukan dari device).
            //
            // ⚠️ `mappedGateOf()` melempar `invalidMapping` (pairingCode 600
            //   → HTTP 401) saat mapping ambigu. Untuk endpoint `claim` itu
            //   harus **409 (konflik state)**, bukan 401 (kode pairing salah).
            //   ⇒ tangkap & terjemahkan ke `stateConflict`.
            try {
                $mappedGate = $this->mappedGateOf($terminal, (int) $matched->merchant_id);
            } catch (DevicePairingException $e) {
                throw DevicePairingException::stateConflict($e->getMessage());
            }

            if ($mappedGate === null) {
                throw DevicePairingException::stateConflict(
                    'Terminal ini belum dipetakan ke wahana. Petakan di halaman Terminal.'
                );
            }

            // ⭐ Mapping harus MASIH sama seperti saat kode diterbitkan.
            if ((int) $matched->kode_gate !== $mappedGate) {
                throw DevicePairingException::stateConflict(
                    'Mapping gerbang sudah berubah. Minta kode pairing baru ke admin.'
                );
            }

            $credential = $this->issueCredentialFor(
                $terminal,
                (int) $matched->merchant_id,
                $mappedGate,
                $sn,
            );

            // ⭐ Sekali pakai.
            $matched->forceFill([
                'consumed_at' => now(),
                'consumed_by_sn' => $sn,
            ])->save();

            return $this->credentialResult($terminal, $credential, $matched, $mappedGate, $sn);
        });
    }

    // ── internal ─────────────────────────────────────────────────────────

    /**
     * ⭐ Buat/rotasi credential device + token + shared key.
     *
     * ⚠️ EKSTRAK dari `redeem()` (22 Des 2026, Task 1.3) supaya `claim()`
     *   memakai logika yang PERSIS SAMA — bukan salinan yang bisa melenceng.
     *   Perilaku `redeem()` TIDAK berubah.
     *
     * @return DeviceCredential
     */
    private function issueCredentialFor(
        Terminal $terminal,
        int $merchantId,
        int $kodeGate,
        string $sn,
    ): array {
        // ⭐ Credential dibuat otomatis bila belum ada — pairing menggantikan
        //   setup manual (`gate:device-key`).
        $credential = DeviceCredential::query()
            ->where('merchant_id', $merchantId)
            ->where('terminal_code', $terminal->terminal_code)
            ->first();

        if ($credential === null) {
            $credential = new DeviceCredential([
                'merchant_id' => $merchantId,
                'terminal_id' => $terminal->id,
                'terminal_code' => (string) $terminal->terminal_code,
                'enable_mdd_card' => true,
            ]);
        }

        // ⭐ Token BARU — token lama tidak dibocorkan & tidak lagi berlaku.
        //
        // ⭐⭐⭐ WAJIB TANPA SIMBOL (fix 22 Des 2026).
        //
        // Bukti: `Str::password(40)` default bisa menghasilkan karakter
        // seperti `; - * / ,` dan SPASI. Token ini **disalin manual** oleh
        // operator ke layar setup ⇒ karakter khusus pecah saat disalin /
        // diketik ⇒ 401 di `key-ceremony`.
        //
        // Bukti lapangan (IIS log 21 Des 2026): 3× HTTP 401 pada
        // `POST /dolan/v1/key-ceremony` (19:48, 19:58, 19:59) lalu 200
        // pada 20:05 — pola khas "token tidak cocok", BUKAN masalah
        // jaringan/TLS (request-nya sampai server, dibalas 401).
        //
        // `Str::password($len, true, true, false, false)` ⇒ panjang TEPAT
        // $len, huruf + angka saja, tanpa simbol & tanpa spasi.
        $deviceToken = Str::password(self::TOKEN_LENGTH, true, true, false, false);

        // ⭐⭐⭐ JEJAK RE-PAIRING DENGAN SN BERBEDA (fix 22 Des 2026).
        //
        // Pairing dengan SN berbeda = perangkat BARU mengambil alih
        // terminal yang sudah ada (device replacement). Ini **sah** —
        // kode pairing diterbitkan admin dan sekali pakai.
        //
        // ⚠️ Tapi sebelumnya credential lama **ditimpa tanpa jejak**
        // ⇒ device yang sedang jalan tiba-tiba kehilangan akses, dan
        // tidak ada yang bisa menjelaskan kenapa.
        //
        // ⇒ DIBUKA (tidak diblokir) + dicatat lewat `audit_logs` dengan
        //   `reason=replaced_sn` ⇒ ada bukti siapa mengambil alih.
        //
        // ⚠️ Alternatif "blokir SN berbeda" SALAH: device replacement
        //    adalah kasus operasional nyata (ganti tablet rusak) dan
        //    kode pairing sudah diterbitkan admin — memblokirnya justru
        //    membuat operasional buntu.
        $previousSn = (string) $credential->sn;
        // ⭐ Perbandingan SN CASE-INSENSITIVE — APK Gate kirim lowercase,
        //   APK Loket uppercase (keduanya dari ANDROID_ID). Device yang SAMA
        //   tidak boleh dianggap "replacement" hanya karena beda huruf.
        $snReplaced = $previousSn !== '' && $sn !== ''
            && strcasecmp($previousSn, $sn) !== 0;

        $credential->forceFill([
            'token_hash' => Hash::make($deviceToken),
            'debug_token_hash' => Hash::make($deviceToken),
            'debug_token' => null,
            // ⭐ SN kanonik (uppercase) — hindari 2 baris untuk device yang
            //   sama hanya beda huruf besar/kecil.
            'sn' => $sn !== '' ? strtoupper($sn) : $credential->sn,
        ])->save();

        // ⭐⭐⭐ ROTASI shared key saat device replacement (SN berubah).
        //
        // Tanpa ini device BARU mewarisi shared key device LAMA ⇒ dua device
        // memegang kunci yang sama, dan device lama masih bisa mendekripsi
        // payload server. Selain itu, device baru yang salah-pairing (mis.
        // ke terminal orang lain) diam-diam memakai key device itu.
        //
        // Key baru diteruskan ke device lewat response pairing/claim.
        if ($snReplaced) {
            $this->keys->regenerate($credential);
        }

        // ⭐ Token plaintext + jejak replacement dikembalikan ke pemanggil —
        //   `credential->sn` sudah TERBARU di atas, jadi `previous_sn` & flag
        //   `sn_replaced` harus dihitung SEBELUM update (lihat di atas).
        return [
            'credential' => $credential,
            'device_token' => $deviceToken,
            'previous_sn' => $previousSn,
            'sn_replaced' => $snReplaced,
        ];
    }

    /**
     * ⭐ Rakit response kredensial (dipakai `redeem()` & `claim()`).
     *
     * @return array{terminal_code:string,device_token:string,shared_key_hex:string,sn:string,kode_gate:int}
     */
    private function credentialResult(
        Terminal $terminal,
        array $issued,
        DevicePairingCode $matched,
        int $kodeGate,
        string $sn,
    ): array {
        /** @var DeviceCredential $credential */
        $credential = $issued['credential'];

        // ⭐ Shared key per-device dari DeviceKeyService (tidak pernah hardcode).
        $sharedKeyHex = $this->keys->exportHex($credential->fresh());

        return [
            'terminal_code' => (string) $terminal->terminal_code,
            'device_token' => (string) $issued['device_token'],
            'shared_key_hex' => $sharedKeyHex,
            'sn' => (string) ($sn !== '' ? $sn : $credential->sn),
            'kode_gate' => $kodeGate,
            // ⭐⭐⭐ Jejak device replacement — controller mencatatnya di
            //   `audit_logs` (reason=replaced_sn). Credential lama ditimpa
            //   (device replacement itu sah), tapi TIDAK boleh diam-diam.
            'sn_replaced' => (bool) $issued['sn_replaced'],
            'previous_sn' => (string) $issued['previous_sn'],
            // ⭐ Merchant code dibutuhkan prepaid deduct (`mid`); bukan ID internal.
            'mid' => (string) ($matched->merchant?->code ?? ''),
            // ⭐ Untuk jejak audit saja — controller membuangnya sebelum
            //   mengirim ke device (info internal tenant).
            'merchant_id' => (int) $matched->merchant_id,
        ];
    }

    /**
     * ⭐ `kode_gate` milik terminal ini (dari `gate_sectors` → `product_sectors`).
     *
     * Rantai resmi (dari DDL):
     * `product_sectors.kode_gate` → `gate_sectors.product_sector_id`
     * → `gate_sectors.terminal_id` → `terminals`.
     *
     * @return int|null null = belum dipetakan; >1 mapping = ambigu (fail-closed)
     */
    private function mappedGateOf(Terminal $terminal, int $merchantId): ?int
    {
        $gates = ProductSector::query()
            ->join('gate_sectors', 'gate_sectors.product_sector_id', '=', 'product_sectors.id')
            ->where('product_sectors.merchant_id', $merchantId)
            ->where('gate_sectors.merchant_id', $merchantId)
            ->where('gate_sectors.terminal_id', $terminal->id)
            ->distinct()
            ->pluck('product_sectors.kode_gate')
            ->map(fn ($g) => (int) $g)
            ->all();

        if ($gates === []) {
            return null;
        }

        // ⭐ Ambigu (1 terminal → >1 gate) ⇒ fail-closed, jangan asal pilih.
        if (count($gates) > 1) {
            throw DevicePairingException::invalidMapping(
                'Terminal ini dipetakan ke lebih dari satu kode gate. '
                .'Perbaiki mapping di halaman Terminal.'
            );
        }

        return $gates[0];
    }
}
