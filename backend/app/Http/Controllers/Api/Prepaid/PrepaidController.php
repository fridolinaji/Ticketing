<?php

namespace App\Http\Controllers\Api\Prepaid;

use App\Exceptions\PrepaidBusinessException;
use App\Http\Controllers\Controller;
use App\Models\Card;
use App\Models\CardBlock;
use App\Models\CardHistory;
use App\Models\Merchant;
use App\Models\Outlet;
use App\Models\Product;
use App\Models\Terminal;
use App\Services\Card\CardRegistrationService;
use App\Services\Prepaid\CardLedger;
use App\Services\Prepaid\PrepaidContext;
use App\Services\Prepaid\TopupService;
use App\Support\Prepaid\PrepaidResponse;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ API prepaid/loket (server ticketing).
 *
 * Kontrak diambil dari decompile APK loket `com.mdd.dolan_tablet` v2.0.54 —
 * nama endpoint, nama field request/response, dan TIPE WIRE (numerik =
 * String kecuali `amounts` = List<Integer>) mengikuti model Kotlin aslinya.
 *
 * ⚠️ SEMUA respons sukses & error bisnis = HTTP 200 + `response.code`.
 *    HTTP 4xx/5xx hanya untuk kegagalan tak terduga (exception tak tertangani).
 */
class PrepaidController extends Controller
{
    public function __construct(
        private readonly TopupService $topup,
        private readonly CardLedger $ledger,
        private readonly CardRegistrationService $registration,
    ) {}

    // ── 1. daftar nominal top-up ────────────────────────────────────────
    public function amountList(Request $request): JsonResponse
    {
        $ctx = PrepaidContext::fromRequest($request);

        $amounts = $this->topupAmounts($ctx->merchant->id);

        return PrepaidResponse::make(TicketingCode::NO_ERROR, null, ['amounts' => $amounts]);
    }

    // ── 2. top-up fase 1 (inquiry) ──────────────────────────────────────
    public function inquiry(Request $request): JsonResponse
    {
        $ctx = PrepaidContext::fromRequest($request);
        $data = $this->topup->inquiry($request->all(), $ctx);

        return PrepaidResponse::make(TicketingCode::NO_ERROR, null, $data);
    }

    // ── 3. top-up fase 2 (confirm) ──────────────────────────────────────
    public function confirm(Request $request): JsonResponse
    {
        $ctx = PrepaidContext::fromRequest($request);
        $data = $this->topup->confirm($request->all(), $ctx);

        return PrepaidResponse::make(TicketingCode::NO_ERROR, null, $data);
    }

    // ── 4. deduct (pencairan ride balance) ──────────────────────────────
    public function deduct(Request $request): JsonResponse
    {
        $ctx = PrepaidContext::fromRequest($request);
        $data = $this->topup->deduct($request->all(), $ctx);

        return PrepaidResponse::make(TicketingCode::NO_ERROR, null, $data);
    }

    // ── 5. refund ───────────────────────────────────────────────────────
    public function refund(Request $request): JsonResponse
    {
        $ctx = PrepaidContext::fromRequest($request);
        $data = $this->topup->refund($request->all(), $ctx);

        return PrepaidResponse::make(TicketingCode::NO_ERROR, null, $data);
    }

    // ── 6. daftar kartu diblokir ────────────────────────────────────────
    public function blockList(Request $request): JsonResponse
    {
        $ctx = PrepaidContext::fromRequest($request);

        $rows = CardBlock::query()
            ->where('merchant_id', $ctx->merchant->id)
            ->whereNull('unblocked_at')
            ->orderByDesc('blocked_at')
            ->limit(1000)
            ->get(['card_uid', 'reason', 'blocked_at']);

        // ⭐ Wire: `block_list` = List<String> (uid kartu), bukan objek.
        $blockList = $rows->pluck('card_uid')->map(fn ($v) => (string) $v)->values()->all();

        return PrepaidResponse::make(TicketingCode::NO_ERROR, null, ['block_list' => $blockList]);
    }

    // ── 7. validasi kartu ───────────────────────────────────────────────
    public function cardValidation(Request $request): JsonResponse
    {
        $cardNumber = (string) ($request->input('card_number') ?? $request->input('cardNumber') ?? '');
        $cardUid    = (string) ($request->input('card_uid') ?? $request->input('cardUid') ?? '');
        $bin        = (string) ($request->input('bin') ?? '');

        if ($cardNumber === '' && $cardUid === '') {
            return PrepaidResponse::invalid('cardNumber', 'cardNumber atau cardUid wajib diisi');
        }

        $card = Card::query()
            ->where(function ($q) use ($cardNumber, $cardUid) {
                $q->where('card_number', $cardNumber);
                if ($cardUid !== '') {
                    $q->orWhere('card_uid', $cardUid);
                }
            })
            ->first();

        if (! $card) {
            return PrepaidResponse::make(TicketingCode::NO_ERROR, null, [
                'bin'                  => $bin,
                'card_expirity_epoch'  => '',
                'card_extend_expirity' => '',
                'card_number'          => $cardNumber,
                'card_uid'             => $cardUid,
                'card_deposit_amount'  => '0',
                // ⭐ Alias eksplisit saldo prepaid (kartu belum terdaftar ⇒ 0).
                'card_balance'         => '0',
                // ⭐⭐ Tidak ada bucket per-gate untuk kartu tak terdaftar.
                'gate_balances'        => [],
                'is_block'             => false,
                'is_exists'            => false,
                'is_suspect'           => false,
            ]);
        }

        $payload = $card->toValidationPayload();
        if ($bin !== '') {
            $payload['bin'] = $bin;
        }

        return PrepaidResponse::make(TicketingCode::NO_ERROR, null, $payload);
    }


    /**
     * ⭐⭐⭐ Registrasi kartu dari device LOKET — `POST /api/v1/card/register`.
     *
     * ⚠️ MERCHANT DIAMBIL DARI TERMINAL (hasil middleware `device.auth`),
     *    BUKAN dari payload. `PrepaidContext::fromRequest()` memang
     *    mengizinkan merchant dari payload (`mid`) — pola itu TIDAK dipakai
     *    di sini: kalau merchant ikut payload, device bisa mendaftarkan
     *    kartu ke merchant lain (cross-tenant).
     *
     * ⚠️ Registrasi di server TIDAK mengaktifkan kartu fisik. Aktivasi
     *    kartu (binding kartu↔produk) adalah langkah native terpisah di
     *    sisi device dan harus sukses lebih dulu (fail-closed, lihat
     *    `LoketCardCoordinator.registerCard()`).
     */
    public function registerCard(Request $request): JsonResponse
    {
        $terminal = $request->attributes->get('gate_terminal');

        if (! $terminal instanceof Terminal) {
            return PrepaidResponse::make(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Terminal tidak terautentikasi',
                null,
                $request,
                401,
            );
        }

        $merchant = Merchant::query()->find($terminal->merchant_id);

        if (! $merchant) {
            return PrepaidResponse::make(
                TicketingCode::ERROR_HOST_VALIDATION_FAILED,
                'Merchant terminal tidak ditemukan',
                null,
                $request,
                401,
            );
        }

        $outlet = $terminal->outlet_id ? Outlet::query()->find($terminal->outlet_id) : null;

        // ⭐ Konteks merchant DIKUNCI ke merchant terminal device.
        $ctx = new PrepaidContext($merchant, $outlet, $terminal);

        $card = $this->registration->register($request->all(), $ctx);

        return PrepaidResponse::make(TicketingCode::NO_ERROR, null, [
            'card_number'   => $card->card_number,
            'card_uid'      => $card->card_uid,
            'is_exists'     => true,
            'status'        => $card->status,
            'balance'       => (string) $card->balance_cached,
            'registered_at' => optional($card->registered_at)->toIso8601String(),
        ]);
    }

    // ── 8. key ceremony (dipakai loket & gate) ──────────────────────────
    public function keyCeremony(Request $request): JsonResponse
    {
        $debugToken = (string) ($request->input('debugToken') ?? '');

        /** @var \App\Models\DeviceCredential|null $credential */
        $credential = $request->attributes->get('gate_credential');

        // ⭐ Sertifikat kunci memakai shared key milik device INI (24 byte).
        //   Tanpa kredensial device tidak ada shared key ⇒ state PENDING,
        //   BUKAN berpura-pura sukses.
        $state    = 'PENDING';
        $debugResponse = '';

        try {
            if (! $credential) {
                throw new \RuntimeException('Kredensial device tidak ditemukan untuk key ceremony.');
            }

            $deviceKey = app(\App\Services\Gate\DeviceKeyService::class)->keyFor($credential);
            $issued = app(\App\Services\Gate\DebugCertificate::class)->generate($deviceKey);

            $debugResponse = (string) $issued['debug_response'];
            $state = 'SUCCESS';
        } catch (\Throwable $e) {
            report($e);
        }

        // ⭐ F6.8 — jejak audit kriptografi (TANPA materi kunci).
        app(\App\Services\Audit\CryptoAuditLogger::class)->log(
            $state === 'SUCCESS'
                ? \App\Services\Audit\CryptoAuditLogger::ACTION_KEY_CEREMONY_ISSUED
                : \App\Services\Audit\CryptoAuditLogger::ACTION_KEY_CEREMONY_FAILED,
            [
                'state'      => $state,
                'source'     => 'prepaid',
                'sn'         => (string) ($request->input('sn') ?? ''),
                'key_version' => (int) ($credential?->device_key_version ?? 0),
                'reason'     => $state === 'SUCCESS' ? null : 'key_ceremony_failed',
            ],
            merchantId: $this->merchantIdForAudit($request),
            actorType: 'device',
            ip: $request->ip(),
        );

        return PrepaidResponse::make(TicketingCode::NO_ERROR, null, [
            'keyCeremonyData' => [
                'createdAt'     => now()->format('Y-m-d H:i:s'),
                'debugResponse' => $debugResponse,
                'expiredAt'     => now()->addDays(1)->format('Y-m-d H:i:s'),
                'imei'          => (string) ($request->input('imei') ?? ''),
                'state'         => $state,
            ],
            'keyCeremonyResponse' => [
                'code'           => TicketingCode::NO_ERROR,
                'message'        => 'OK',
                'hostTimestamp'  => now()->format('Y-m-d H:i:s'),
                'ip'             => (string) $request->ip(),
                'latency'        => 0,
            ],
        ]);
    }

    // ── 9. riwayat kartu ────────────────────────────────────────────────
    public function cardHistory(Request $request): JsonResponse
    {
        $ctx = PrepaidContext::fromRequest($request);

        $cardNumber = (string) ($request->input('card_number') ?? $request->input('cardNumber') ?? '');
        $cardUid    = (string) ($request->input('card_uid') ?? $request->input('cardUid') ?? '');

        $card = Card::query()
            ->where('merchant_id', $ctx->merchant->id)
            ->where(function ($q) use ($cardNumber, $cardUid) {
                $q->where('card_number', $cardNumber);
                if ($cardUid !== '') {
                    $q->orWhere('card_uid', $cardUid);
                }
            })
            ->first();

        if (! $card) {
            return PrepaidResponse::make(TicketingCode::ERROR_CARD_NOT_FOUND);
        }

        $histories = CardHistory::query()
            ->where('card_id', $card->id)
            ->orderByDesc('id')
            ->limit(200)
            ->get();

        // ⭐ `/dolan/v1/edc/card-history` memakai envelope {data, response}
        //   TANPA array `errors` (beda dari envelope standar prepaid).
        $data = $histories->map(fn ($h) => [
            'amount'       => (int) $h->amount,
            'card_number'  => (string) $card->card_number,
            'card_uid'     => (string) $card->card_uid,
            'datetime'     => $h->created_at?->format('Y-m-d H:i:s') ?? '',
            'last_balance' => (int) $h->last_balance,
            'prev_balance' => (int) $h->prev_balance,
            'reff_no'      => (string) ($h->trx_desc ?? ''),
            'reg_db'       => (string) ($card->reg_db ?? ''),
        ])->all();

        return response()->json([
            'data'     => $data,
            'response' => [
                'code'           => TicketingCode::NO_ERROR,
                'message'        => 'OK',
                'host_timestamp' => now()->format('Y-m-d H:i:s'),
                'ip'             => (string) $request->ip(),
                'latency'        => 0.0,
            ],
        ]);
    }

    // ── 10. terminal + product code ─────────────────────────────────────
    public function terminalProductCode(Request $request): JsonResponse
    {
        $ctx = PrepaidContext::fromRequest($request);

        $terminals = Terminal::query()
            ->where('merchant_id', $ctx->merchant->id)
            ->where('active', true)
            ->orderBy('terminal_code')
            ->get();

        $codes = Product::query()
            ->where('merchant_id', $ctx->merchant->id)
            ->where('active', true)
            ->orderBy('code')
            ->pluck('code')
            ->all();

        return PrepaidResponse::make(TicketingCode::NO_ERROR, null, [
            'terminals' => $terminals->map(fn ($t) => [
                'terminal'   => (string) $t->terminal_code,
                'name'       => (string) $t->name,
                'outlet_id'  => (string) ($t->outlet_id ?? ''),
                'online'     => (bool) $t->online,
            ])->all(),
            'product_codes' => array_map('strval', $codes),
        ]);
    }

    // ── 11. diagnostic ───────────────────────────────────────────────────
    public function diagnostic(Request $request): JsonResponse
    {
        $ctx = PrepaidContext::fromRequest($request);

        $dbOk = true;
        try {
            DB::select('select 1');
        } catch (\Throwable) {
            $dbOk = false;
        }

        // ⭐ Wire `DiagnosticModel` — semua field String.
        // ⭐ jumlah antrean sync yang belum terkirim (lihat device_sync_batches)
        $unsynced = DB::table('device_sync_batches')
            ->where('merchant_id', $ctx->merchant->id)
            ->where('status', 'received')
            ->count();

        return PrepaidResponse::make(TicketingCode::NO_ERROR, null, [
            'active_session'            => '',
            'active_user'               => '',
            'battery'                   => '',
            'brand'                     => '',
            'cpu'                       => '',
            'disk'                      => '',
            'memory'                    => '',
            'mid'                       => (string) $ctx->merchant->code,
            'sn'                        => '',
            'tid'                       => (string) ($ctx->terminal?->terminal_code ?? ''),
            'type'                      => 'server',
            'unreleased_kit'            => '',
            'unsynced_close_cashier'    => '0',
            'unsynced_refund'           => '0',
            'unsynced_sale'             => '0',
            'unsynced_topup'            => (string) $unsynced,
            'user_role'                 => '',
        ]);
    }

    // ── helper ───────────────────────────────────────────────────────────
    /**
     * ⭐ F6.8 — tenant untuk jejak audit (`audit_logs.merchant_id` NOT NULL).
     *
     * Kalau konteks tidak bisa ditentukan → null → baris audit dilewati
     * (tidak diisi asal-asalan).
     */
    private function merchantIdForAudit(Request $request): ?int
    {
        try {
            $ctx = PrepaidContext::fromRequest($request);

            return (int) $ctx->merchant->id;
        } catch (\Throwable) {
            return null;
        }
    }

    /**
     * Nominal top-up dari settings (JSONB array), fallback ke config.
     *
     * @return list<int>
     */
    private function topupAmounts(int $merchantId): array
    {
        $row = DB::table('settings')
            ->where('merchant_id', $merchantId)
            ->whereNull('outlet_id')
            ->where('key', 'prepaid.topup_amounts')
            ->value('value');

        $values = is_string($row) ? json_decode($row, true) : $row;

        if (! is_array($values) || $values === []) {
            $values = config('prepaid.topup_amounts', [50000, 100000, 150000, 200000]);
        }

        $out = [];
        foreach ($values as $v) {
            if (is_numeric($v)) {
                $out[] = (int) $v;
            }
        }
        sort($out);

        return array_values($out);
    }
}
