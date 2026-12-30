<?php

namespace App\Http\Controllers\Api\Gate;

use App\Http\Controllers\Controller;
use App\Models\DeviceCredential;
use App\Models\GateSector;
use App\Models\Product;
use App\Models\ProductPrice;
use App\Models\Terminal;
use App\Support\Gate\DolanResponse;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ Endpoint gerbang non-tiket.
 *
 *   POST dolan/v1/gate/sync       body { terminal }
 *   POST dolan/v1/key-ceremony    body { debug_token, sn, enable_mdd_card }
 *   POST gate/transaction         body { ...CardTransaction }
 *
 * Bentuk `TerminalData` mengikuti field APK persis:
 *   product & product_code = List, product_price = int, enable_mdd_card = int.
 */
class GateController extends Controller
{
    /** Sync konfigurasi terminal + produk yang boleh dijual di gate ini. */
    public function sync(Request $request): JsonResponse
    {
        /** @var Terminal $terminal */
        $terminal = $request->attributes->get('gate_terminal');
        /** @var DeviceCredential|null $credential */
        $credential = $request->attributes->get('gate_credential');

        $merchant = $terminal->merchant()->first();

        // ⭐ Satu gate dapat melayani BEBERAPA wahana (product_sectors per terminal).
        $sectors = GateSector::where('terminal_id', $terminal->id)->get();
        $productIds = $sectors->pluck('product_sector_id')
            ->map(fn ($id) => DB::table('product_sectors')->where('id', $id)->value('product_id'))
            ->filter()
            ->unique()
            ->values();

        $products = Product::whereIn('id', $productIds)->get();

        // ⭐ FASE 7 — **fee per `kode_gate`**, BUKAN harga produk pertama.
        // 1 terminal bisa melayani BEBERAPA wahana ⇒ tiap wahana punya
        // `kode_gate` sendiri (bucket sendiri) dan harganya bisa berbeda.
        // Dulu `$products->first()` ⇒ harga gate bisa salah untuk wahana lain.
        $gateFees = [];

        foreach ($sectors as $sector) {
            $sectorRow = DB::table('product_sectors')
                ->where('id', $sector->product_sector_id)
                ->first();

            if (! $sectorRow) {
                continue;
            }

            $product = Product::where('id', $sectorRow->product_id)->first();

            if (! $product) {
                continue;
            }

            // ⭐ Harga efektif `price_type='default'` (D6 — season pricing
            //   di luar scope; go-live diblokir bila klien pakai high_season).
            $price = ProductPrice::where('product_id', $product->id)
                ->where('price_type', 'default')
                ->where(function ($q) {
                    $q->whereNull('effective_to')->orWhere('effective_to', '>=', now());
                })
                ->orderByDesc('effective_from')
                ->first();

            $gateFees[] = [
                'kode_gate'    => (int) $sectorRow->kode_gate,
                'product_id'   => (int) $product->id,
                'product_code' => (string) $product->code,
                'product_name' => (string) $product->name,
                'price'        => (int) ($price->price ?? 0),
            ];
        }

        // Urutkan deterministik supaya payload stabil.
        usort($gateFees, fn ($a, $b) => $a['kode_gate'] <=> $b['kode_gate']);

        // ⭐ FASE 7 — `kode_gate` milik terminal INI (device perlu tahu gate
        //   mana yang ia layani ⇒ fee mana yang dipakai saat potong).
        //   Terminal yang memetakan >1 `kode_gate` ⇒ **ambigu** ⇒ 0
        //   (device tidak boleh menebak; R2: terminal GATE = 1 wahana).
        $ownGateCodes = array_values(array_unique(array_column($gateFees, 'kode_gate')));
        $ownKodeGate = count($ownGateCodes) === 1 ? (int) $ownGateCodes[0] : 0;

        // ⭐ Produk "default" = wahana pertama yang ter-mapping (urut kode_gate).
        $defaultFee = $gateFees[0] ?? null;
        $defaultProduct = $defaultFee
            ? Product::where('id', $defaultFee['product_id'])->first()
            : $products->first();
        $price = $defaultFee ? ProductPrice::where('product_id', $defaultFee['product_id'])
            ->where('price_type', 'default')
            ->where(function ($q) {
                $q->whereNull('effective_to')->orWhere('effective_to', '>=', now());
            })
            ->orderByDesc('effective_from')
            ->first() : null;

        $fmt = config('gate.datetime_format', 'Y-m-d H:i:s');

        $payload = [
            'terminal'             => (string) $terminal->terminal_code,
            'name'                 => (string) $terminal->name,
            'type'                 => (string) ($terminal->terminalType?->code ?? ''),
            'sn'                   => (string) ($credential?->sn ?? ''),
            'merchant'             => (string) ($merchant?->code ?? ''),
            'product'              => $products->pluck('name')->values()->all(),
            'product_code'         => $products->pluck('code')->values()->all(),
            'default_product_code' => (string) ($defaultProduct?->code ?? ''),
            'product_price'        => (int) ($price?->price ?? 0),
            'status'               => $terminal->online ? 'online' : 'offline',
            'last_sync'            => $terminal->updated_at?->format($fmt) ?? '',
            'qris_mid'             => (string) ($terminal->bank_mid ?? ''),
            'qris_tid'             => (string) ($terminal->bank_tid ?? ''),
            'qris_provider'        => (string) ($terminal->bank_code ?? ''),
            'qris_token'           => '',
            'debug_token'          => (string) ($credential?->debug_token ?? ''),
            'enable_mdd_card'      => (int) (bool) ($credential?->enable_mdd_card ?? false),
            // ⭐ FASE 7 — fee per `kode_gate` (device pakai ini).
            //   ⭐ DITARUH DI AKHIR ⇒ field lama TIDAK bergeser (device lama
            //   baca by-name, tapi kontrak jadi lebih mudah dibaca).
            'gate_fees'            => $gateFees,
            // ⭐ FASE 7 — gate milik terminal ini (0 = ambigu/tak ada).
            'kode_gate'            => $ownKodeGate,
            // ⭐⭐⭐ PROFIL I/O (28 Des 2026) — konfigurasi reader & palang
            //   per perangkat. Device TIDAK rebuilding untuk model reader /
            //   palang yang berbeda; cukup ubah profil di admin.
            //   ⚠️ Profil BUKAN izin buka palang (tetap fail-closed K-A1).
            'io_profile'           => \App\Models\TerminalIoProfile::forTerminal(
                (int) $terminal->id,
                (int) $terminal->merchant_id,
            ),
        ];

        return DolanResponse::business(DolanResponse::RC_OK, 'OK', $payload);
    }

    /**
     * Key ceremony — device meminta sesi kunci kartu.
     * Body: { debug_token, sn, enable_mdd_card }  (dari decompile keyCeremony()).
     */
    public function keyCeremony(Request $request): JsonResponse
    {
        $sn            = $request->input('sn');
        $debugToken    = $request->input('debug_token');
        $enableMddCard = (int) (bool) $request->input('enable_mdd_card');

        /** @var Terminal|null $terminal */
        $terminal = $request->attributes->get('gate_terminal');
        /** @var DeviceCredential|null $credential */
        $credential = $request->attributes->get('gate_credential');

        if ($credential) {
            // ⭐⭐⭐ SN = IDENTITAS DEVICE.
            //
            // Gejala lapangan (30 Des 2026, server klien): device loket baru
            // consume pairing code terminal yang SALAH ⇒ server diam-diam
            // menimpa SN credential terminal itu ⇒ device lama kehilangan akses
            // dan device baru diam-diam memakai shared key device lama ⇒
            // key ceremony "sukses" tapi parity device↔server GAGAL.
            //
            // ⇒ Guard: SN yang diminta **dipakai device lain** ⇒ TOLAK.
            //   Device replacement yang sah tetap jalan (SN belum dipakai
            //   device lain) — alur itu lewat PAIRING, bukan ceremony.
            //
            // Perbandingan CASE-INSENSITIVE: APK Gate mengirim lowercase,
            // APK Loket uppercase (keduanya dari ANDROID_ID).
            $registeredSn = trim((string) $credential->sn);
            $requestedSn = trim((string) $sn);

            if ($requestedSn !== '' && $registeredSn !== ''
                && strcasecmp($requestedSn, $registeredSn) !== 0) {
                $other = DeviceCredential::query()
                    ->whereRaw('upper(sn) = upper(?)', [$requestedSn])
                    ->where('id', '!=', $credential->id)
                    ->first();

                if ($other !== null) {
                    return DolanResponse::protocol(
                        409,
                        'SN device sudah dipakai device lain — pairing ulang ke terminal yang benar.',
                    );
                }
            }

            $credential->forceFill([
                // ⭐ SN disimpan KANONIK (uppercase) supaya tidak ada 2 baris
                //   dengan device yang sama hanya beda huruf besar/kecil.
                'sn'              => $requestedSn !== '' ? strtoupper($requestedSn) : $credential->sn,
                'enable_mdd_card' => (bool) $enableMddCard,
                'last_seen_at'    => now(),
                'updated_at'      => now(),
            ])->save();
        }

        $fmt = config('gate.datetime_format', 'Y-m-d H:i:s');
        $createdAt = now();

        // ⭐ `debug_response` = debug certificate 3DES (payload kunci untuk device).
        // Device menerimanya lalu memanggil `activateDebug(ctx, debugResponse)`.
        // Tanpa material -> state PENDING, BUKAN berpura-pura sukses.
        $state = 'PENDING';
        $debugResponse = '';

        try {
            if (! $credential) {
                // ⭐ Tanpa kredensial device tidak ada shared key ⇒ tidak boleh
                //   berpura-pura sukses. State tetap PENDING.
                throw new \RuntimeException('Kredensial device tidak ditemukan untuk key ceremony.');
            }

            // ⭐ Shared key milik device INI (24 byte). Dibuat saat provisioning,
            //   disimpan terenkripsi di `device_credentials.device_key_ciphertext`.
            //   Tidak pernah travels di network.
            $deviceKey = app(\App\Services\Gate\DeviceKeyService::class)->keyFor($credential);

            $certificate = app(\App\Services\Gate\DebugCertificate::class)->generate($deviceKey);
            $debugResponse = $certificate['debug_response'];
            // ⭐ IV TIDAK dikirim. Device menghitungnya sendiri dari shared
            //   key-nya: `SHA-256(key || "ticketing-debug-iv-v1")[0..8]`.
            //   ⇒ Kontrak wire TETAP PERSIS 5 field seperti device existing.
            $state = 'SUCCESS';
        } catch (\Throwable $e) {
            report($e);
        }

        // ⭐ F6.8 — jejak audit kriptografi (TANPA materi kunci).
        //   Yang dicatat: state, sn, terminal, versi master key — bukan kunci.
        app(\App\Services\Audit\CryptoAuditLogger::class)->log(
            $state === 'SUCCESS'
                ? \App\Services\Audit\CryptoAuditLogger::ACTION_KEY_CEREMONY_ISSUED
                : \App\Services\Audit\CryptoAuditLogger::ACTION_KEY_CEREMONY_FAILED,
            [
                'state'         => $state,
                'sn'            => (string) $sn,
                'terminal_code' => (string) ($terminal?->terminal_code ?? ''),
                'key_version'   => (int) ($credential?->device_key_version ?? 0),
                'reason'        => $state === 'SUCCESS' ? null : 'key_ceremony_failed',
            ],
            merchantId: $terminal?->merchant_id !== null ? (int) $terminal->merchant_id : null,
            actorType: 'device',
            ip: $request->ip(),
        );

        // ⭐ NAMA FIELD = snake_case, KONSISTEN dengan kontrak existing:
        //   - `created_at`, `expired_at`, `debug_response`  (test GateApiTest
        //     mendokumentasikan bentuk ini sebagai kontrak APK)
        //   - tiket (`inquiry`/`redeem`/`exit`) juga snake_case
        //   - prepaid (`/api/v1/*`) juga snake_case
        $payload = [
            'created_at'     => $createdAt->format($fmt),
            'expired_at'     => $createdAt->copy()->addHours(24)->format($fmt),
            'imei'           => (string) ($credential?->imei ?? ($sn ?: '')),
            'state'          => $state,
            'debug_response' => $debugResponse,
        ];

        return DolanResponse::business(DolanResponse::RC_OK, 'OK', $payload);
    }

    /**
     * Transaksi kartu dari gerbang (top-up / potong / redeem / refund).
     * Bentuk body mengikuti `CardTransaction` di APK.
     */
    public function transaction(Request $request): JsonResponse
    {
        /** @var Terminal $terminal */
        $terminal = $request->attributes->get('gate_terminal');

        $transactionType = (string) ($request->input('transaction_type') ?: 'card');
        $allowed = ['topup', 'deduct', 'redeem', 'refund', 'void', 'exit_reset', 'adjustment', 'card'];
        if (! in_array($transactionType, $allowed, true)) {
            return DolanResponse::business(DolanResponse::RC_GENERAL_ERROR, 'Invalid transaction_type');
        }

        $amount = (int) ($request->input('amount') ?: 0);
        $cardNumber = (string) ($request->input('card_number') ?: '');
        $reffNo = (string) ($request->input('perso_reff') ?: ($request->input('reff_no') ?: ''));

        // Idempotensi: reff_no yang sama tidak boleh tercatat dua kali.
        if ($reffNo !== '') {
            $exists = DB::table('card_transactions')
                ->where('merchant_id', $terminal->merchant_id)
                ->where('reff_no', $reffNo)
                ->exists();
            if ($exists) {
                return DolanResponse::business(DolanResponse::RC_OK, 'Duplicate ignored');
            }
        }

        $cardId = null;
        if ($cardNumber !== '') {
            $cardId = DB::table('cards')->where('merchant_id', $terminal->merchant_id)
                ->where('card_number', $cardNumber)->value('id');

            // ⭐ `card_transactions.card_id` NOT NULL -> kartu tak dikenal harus
            //   jadi error bisnis, BUKAN 500 (yang akan bikin device retry terus).
            if (! $cardId) {
                return DolanResponse::business(DolanResponse::RC_GENERAL_ERROR, 'Card not found');
            }
        } else {
            return DolanResponse::business(DolanResponse::RC_GENERAL_ERROR, 'card_number required');
        }

        $id = DB::table('card_transactions')->insertGetId([
            'merchant_id'      => $terminal->merchant_id,
            'card_id'          => $cardId,
            'terminal_id'      => $terminal->id,
            'outlet_id'        => $terminal->outlet_id,
            'transaction_type' => $transactionType === 'card' ? 'deduct' : $transactionType,
            'kode_gate'        => $request->input('kode_gate'),
            'amount'           => $amount,
            'prev_balance'     => (int) ($request->input('prev_balance') ?: 0),
            'last_balance'     => (int) ($request->input('last_balance') ?: 0),
            'diff'             => (int) ($request->input('last_balance') ?: 0) - (int) ($request->input('prev_balance') ?: 0),
            'reff_no'          => $reffNo !== '' ? $reffNo : null,
            'idempotency_key'  => $reffNo !== '' ? $reffNo : null,
            'device_id'        => $request->header('X-Device-Id'),
            'created_at'       => now(),
        ]);

        return DolanResponse::business(DolanResponse::RC_OK, 'OK', [
            'id'            => (int) $id,
            'transaction_type' => $transactionType,
            'amount'        => $amount,
        ]);
    }
}
