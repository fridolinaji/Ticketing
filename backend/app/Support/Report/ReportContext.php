<?php

namespace App\Support\Report;

use App\Models\Merchant;
use App\Models\Outlet;
use App\Models\Terminal;
use App\Models\User;
use Carbon\CarbonImmutable;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Validator;
use Illuminate\Validation\ValidationException;

/**
 * ⭐ F4.2 — Konteks query laporan.
 *
 * Menentukan: rentang tanggal (WIB), tenant (merchant), filter outlet/terminal,
 * dan paginasi. Dibuat SATU-KALI per request lalu dipakai bersama oleh seluruh
 * query laporan — supaya semua angka berasal dari scope yang sama.
 *
 * Aturan yang dijaga:
 *  1. ⭐ Rentang tanggal selalu **WIB** (Asia/Jakarta), default = HARI INI WIB.
 *  2. ⭐ Batas bawah inklusif, batas atas EKSLUSIF (setengah terbuka) —
 *    supaya baris tepat di pergantian hari tidak bocor ke tanggal berikutnya.
 *  3. ⭐ Tenant isolation: user biasa TIDAK bisa berganti merchant.
 *  4. ⭐ Outlet/terminal milik tenant lain DITOLAK (bukan diam-diam diabaikan).
 *  5. Paginasi dibatasi (per_page maks, page >= 1).
 */
class ReportContext
{
    /** ⭐ Semua tanggal laporan memakai zona waktu ini. */
    public const TIMEZONE = 'Asia/Jakarta';

    /** Rentang maksimum satu request laporan (1 tahun). */
    public const MAX_RANGE_DAYS = 366;

    /** Batas `per_page`. */
    public const MAX_PER_PAGE = 100;

    /** Default `per_page`. */
    public const DEFAULT_PER_PAGE = 25;

    public function __construct(
        public readonly CarbonImmutable $from,
        public readonly CarbonImmutable $to,
        public readonly ?int $merchantId,
        public readonly ?int $outletId,
        public readonly ?int $terminalId,
        public readonly int $page,
        public readonly int $perPage,
    ) {}

    /**
     * Bangun konteks dari request + user yang sudah terautentikasi.
     *
     * @throws ValidationException bila parameter tidak valid / melanggar tenant isolation.
     */
    public static function fromRequest(Request $request, User $user): self
    {
        $input = $request->query();

        Validator::make($input, [
            'from'        => ['nullable', 'date_format:Y-m-d'],
            'to'          => ['nullable', 'date_format:Y-m-d'],
            'page'        => ['nullable', 'integer', 'min:1'],
            'per_page'    => ['nullable', 'integer', 'min:1', 'max:'.self::MAX_PER_PAGE],
            'merchant_id' => ['nullable', 'integer', 'min:1'],
            'outlet_id'   => ['nullable', 'integer', 'min:1'],
            'terminal_id' => ['nullable', 'integer', 'min:1'],
        ])->validate();

        [$from, $to] = self::resolveRange($input);

        if ($from->greaterThan($to)) {
            throw ValidationException::withMessages([
                'from' => 'Tanggal `from` tidak boleh melewati `to`.',
            ]);
        }

        // ── Tenant scope ────────────────────────────────────────────
        $isSuper = $user->isSuperAdmin();

        if ($isSuper) {
            // SuperAdmin boleh memilih tenant; tanpa filter = semua tenant.
            $requested = $input['merchant_id'] ?? null;
            $merchantId = null;

            if ($requested !== null) {
                $merchantId = (int) $requested;

                if (! Merchant::whereKey($merchantId)->exists()) {
                    throw ValidationException::withMessages([
                        'merchant_id' => 'Merchant tidak ditemukan.',
                    ]);
                }
            }
        } else {
            // ⭐ User biasa: merchant milik sendiri, parameter luar diabaikan.
            $merchantId = $user->merchant_id !== null ? (int) $user->merchant_id : 0;
        }

        // ⭐ Outlet/terminal harus milik tenant yang boleh diakses user.
        //    SuperAdmin tanpa filter merchant tetap memakai tenant sendiri sebagai
        //    pagar — supaya filter tidak bisa menembus ke tenant lain diam-diam.
        $allowedMerchantId = $merchantId ?? (int) ($user->merchant_id ?? 0);

        $outletId = null;
        if (($input['outlet_id'] ?? null) !== null) {
            $outlet = Outlet::find((int) $input['outlet_id']);

            if (! $outlet) {
                throw ValidationException::withMessages(['outlet_id' => 'Outlet tidak ditemukan.']);
            }

            if ((int) $outlet->merchant_id !== $allowedMerchantId) {
                throw ValidationException::withMessages([
                    'outlet_id' => 'Outlet tidak dimiliki tenant Anda.',
                ]);
            }

            $outletId = (int) $outlet->id;
        }

        $terminalId = null;
        if (($input['terminal_id'] ?? null) !== null) {
            $terminal = Terminal::find((int) $input['terminal_id']);

            if (! $terminal) {
                throw ValidationException::withMessages(['terminal_id' => 'Terminal tidak ditemukan.']);
            }

            if ((int) $terminal->merchant_id !== $allowedMerchantId) {
                throw ValidationException::withMessages([
                    'terminal_id' => 'Terminal tidak dimiliki tenant Anda.',
                ]);
            }

            if ($outletId !== null
                && $terminal->outlet_id !== null
                && (int) $terminal->outlet_id !== $outletId) {
                throw ValidationException::withMessages([
                    'terminal_id' => 'Terminal bukan bagian dari outlet yang dipilih.',
                ]);
            }

            $terminalId = (int) $terminal->id;
        }

        $ctx = new self(
            from: $from,
            to: $to,
            merchantId: $merchantId,
            outletId: $outletId,
            terminalId: $terminalId,
            page: (int) ($input['page'] ?? 1),
            perPage: (int) ($input['per_page'] ?? self::DEFAULT_PER_PAGE),
        );

        if ($ctx->rangeDays() > self::MAX_RANGE_DAYS) {
            throw ValidationException::withMessages([
                'to' => 'Rentang tanggal maksimal '.self::MAX_RANGE_DAYS.' hari.',
            ]);
        }

        return $ctx;
    }

    /**
     * Rentang tanggal default = HARI INI di WIB.
     * `from` saja → `to` = hari yang sama; `to` saja → `from` = hari yang sama.
     *
     * @return array{0: CarbonImmutable, 1: CarbonImmutable}
     */
    private static function resolveRange(array $input): array
    {
        $today = CarbonImmutable::now(self::TIMEZONE)->startOfDay();

        $fromRaw = $input['from'] ?? null;
        $toRaw   = $input['to'] ?? null;

        if ($fromRaw === null && $toRaw === null) {
            return [$today, $today];
        }

        if ($fromRaw === null) {
            // Hanya `to` → rentang 1 hari pada hari tersebut.
            $to = self::parseDate((string) $toRaw, 'to');

            return [$to, $to];
        }

        $from = self::parseDate((string) $fromRaw, 'from');

        if ($toRaw === null) {
            // Hanya `from` → rentang 1 hari pada hari tersebut.
            return [$from, $from];
        }

        return [$from, self::parseDate((string) $toRaw, 'to')];
    }

    /** Parse tanggal 'Y-m-d' sebagai AWAL HARI di zona WIB. */
    private static function parseDate(string $value, string $key): CarbonImmutable
    {
        $parsed = CarbonImmutable::createFromFormat('!Y-m-d', $value, self::TIMEZONE);

        if (! $parsed instanceof CarbonImmutable) {
            throw ValidationException::withMessages([
                $key => 'Tanggal tidak valid. Format wajib YYYY-MM-DD.',
            ]);
        }

        return $parsed->startOfDay();
    }

    /** Jumlah hari dalam rentang (inklusif kedua ujung). */
    public function rangeDays(): int
    {
        // ⭐ Carbon 3 mengembalikan float; bulatkan supaya 17 hari = 17, bukan 16.
        return (int) round($this->from->diffInDays($this->to)) + 1;
    }

    /**
     * Batas bawah rentang sebagai INSTAN absolut (UTC).
     * 2026-11-17 00:00 WIB = 2026-11-16 17:00 UTC.
     */
    public function fromBound(): string
    {
        return $this->from->startOfDay()->utc()->toIso8601String();
    }

    /**
     * Batas ATAS rentang sebagai instAN absolut (UTC) — EKSLUSIF.
     * 2026-11-18 00:00 WIB = 2026-11-17 17:00 UTC.
     */
    public function toBound(): string
    {
        return $this->to->addDay()->startOfDay()->utc()->toIso8601String();
    }

    /** Metadata envelope laporan. */
    public function meta(): array
    {
        return [
            'from'     => $this->from->toDateString(),
            'to'       => $this->to->toDateString(),
            'timezone' => self::TIMEZONE,
            'page'     => $this->page,
            'per_page' => $this->perPage,
        ];
    }
}
