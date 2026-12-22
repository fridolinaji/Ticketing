<?php

namespace Tests\Feature\Device;

use App\Models\DeviceCredential;
use App\Models\DevicePairingCode;
use App\Models\GateSector;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Exceptions\DevicePairingException;
use App\Services\Device\DevicePairingService;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;
use Tests\TestCase;

/**
 * ⭐⭐⭐ REGRESI KONTRAK PAIRING (fix 22 Des 2026).
 *
 * Plan: `docs/superpowers/plans/2026-12-22-perbaikan-komunikasi-apk-server-lokal.md`
 * Fase 3 (Task 3.1–3.4).
 *
 * 3 cacat yang terbukti dari IIS log 21 Des 2026:
 *
 * 1. ⛔ **Token device ber-simbol** ⇒ 3× HTTP 401 di `key-ceremony`
 *    (19:48, 19:58, 19:59) lalu 200 (20:05). Pola khas "token tidak cocok",
 *    BUKAN masalah jaringan/TLS — request-nya sampai server, dibalas 401.
 *    Akar: `Str::password(40)` default bisa menghasilkan `; - * / ,` dan
 *    SPASI; token disalin manual operator ⇒ karakter khusus pecah.
 *
 * 2. ⛔ **Validasi pairing ⇒ HTTP 302 redirect** (bukan JSON) ⇒ device tidak
 *    bisa membaca pesan error. Bukti probe: body `{}` → 302; body `{}` +
 *    `Accept: application/json` → 422 JSON.
 *
 * 3. ⚠️ **Re-pairing dengan SN berbeda** menimpa credential lama tanpa jejak
 *    ⇒ device yang sedang jalan kehilangan akses tanpa alasan yang jelas.
 *    ✅ Sah (device replacement) — jadi TIDAK diblokir, tapi **diaudit**.
 */
class DevicePairingContractTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private DevicePairingService $pairing;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(ReferenceDataSeeder::class);

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        $this->pairing = app(DevicePairingService::class);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 0. Pairing code: 8 karakter alfanumerik, berlaku 24 JAM
    //    (plan 22 Des 2026 Task 1.1 —_long window, bukan 15 menit_)
    // ═══════════════════════════════════════════════════════════════════

    public function test_exception_punya_http_status_per_jenis_kegagalan(): void
    {
        // ⭐ Task 1.2 — endpoint /dolan/v1/device/claim (BARU) memakai status
        //   HTTP nyata. Factory LAMA (invalidCode/invalidMapping/invalidTerminal)
        //   tetap pairingCode 600 ⇒ endpoint pairing LAMA tidak berubah.

        $this->assertSame(401, DevicePairingException::invalidCode('kode salah')->httpStatus());
        $this->assertSame(401, DevicePairingException::invalidMapping('mapping ambigu')->httpStatus());
        $this->assertSame(401, DevicePairingException::invalidTerminal('terminal mati')->httpStatus());

        $this->assertSame(404, DevicePairingException::terminalNotFound('tidak ada')->httpStatus());
        $this->assertSame(409, DevicePairingException::stateConflict('konflik state')->httpStatus());
    }

    public function test_factory_claim_baru_memakai_pairing_code_khusus(): void
    {
        // ⭐ 600 = kode pairing salah (default factory lama)
        //   404 = terminal tidak ditemukan
        //   409 = konflik state
        $this->assertSame(600, DevicePairingException::invalidCode('x')->pairingCode);
        $this->assertSame(404, DevicePairingException::terminalNotFound('x')->pairingCode);
        $this->assertSame(409, DevicePairingException::stateConflict('x')->pairingCode);
    }

    public function test_factory_lama_tidak_berubah_kontraknya(): void
    {
        // ⭐ BACKWARD COMPAT: 3 factory lama tetap pairingCode 600 ⇒
        //   endpoint /dolan/v1/device/pairing (LAMA) tetap HTTP 200 + code 600.
        $this->assertSame(600, DevicePairingException::invalidCode('x')->pairingCode);
        $this->assertSame(600, DevicePairingException::invalidMapping('x')->pairingCode);
        $this->assertSame(600, DevicePairingException::invalidTerminal('x')->pairingCode);
    }

    public function test_pairing_code_delapan_karakter_berlaku_24_jam(): void
    {
        $terminal = $this->gateTerminal('gate-ctr-ttl-1');
        $this->mapToGate($terminal, 401);

        $issued = $this->pairing->issue(
            (int) $terminal->id,
            (int) $this->merchant->id,
            401,
            null,
        );

        // 8 karakter ALFANUMERIK (tanpa simbol/spasi) — aman diketik & di QR
        $this->assertMatchesRegularExpression('/^[A-Za-z0-9]{8}$/', $issued['code']);

        // berlaku 24 jam, bukan 15 menit
        // ⚠️ Arah operand: `now()->diffInMinutes($expires)` — kalau dibalik
        // (expires → now) hasilnya NEGATIF.
        $minutes = now()->diffInMinutes($issued['expires_at']);
        $this->assertGreaterThan(
            23 * 60,
            $minutes,
            'pairing code harus berlaku ~24 jam (bukan 15 menit)',
        );
    }

    public function test_kode_pairing_lama_enam_digit_masih_bisa_diredeem(): void
    {
        // BACKWARD COMPAT: device lama di lapangan pakai kode 6 digit
        $terminal = $this->gateTerminal('gate-ctr-legacy-1');
        $this->mapToGate($terminal, 402);

        $plain = '123456';
        DevicePairingCode::create([
            'merchant_id' => $this->merchant->id,
            'terminal_id' => $terminal->id,
            'kode_gate'   => 402,
            'code_hash'   => Hash::make($plain),
            'expires_at'  => now()->addMinutes(15),
        ]);

        $result = $this->pairing->redeem(402, $plain, 'ANDROID-legacy');

        $this->assertSame('ANDROID-legacy', $result['sn']);
        $this->assertMatchesRegularExpression('/^[A-Za-z0-9]{40}$/', $result['device_token']);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 1. Token device WAJIB alfanumerik (tanpa simbol & tanpa spasi)
    // ═══════════════════════════════════════════════════════════════════

    public function test_token_device_alfanumerik_tanpa_simbol_maupun_spasi(): void
    {
        $terminal = $this->gateTerminal('gate-ctr-tok-1');
        $this->mapToGate($terminal, 301);

        $issued = $this->pairing->issue($terminal->id, (int) $this->merchant->id, 301, null);
        $result = $this->pairing->redeem(301, $issued['code'], 'SN-CTR-001');

        $token = (string) $result['device_token'];

        $this->assertSame(
            DevicePairingService::TOKEN_LENGTH,
            strlen($token),
            'panjang token harus tepat TOKEN_LENGTH',
        );

        $this->assertMatchesRegularExpression(
            '/^[A-Za-z0-9]+$/',
            $token,
            'token device WAJIB alfanumerik — simbol/spasi pecah saat disalin manual operator',
        );
    }

    public function test_token_device_alfanumerik_konsisten_di_semua_pairing(): void
    {
        $terminal = $this->gateTerminal('gate-ctr-tok-2');
        $this->mapToGate($terminal, 302);

        // ⭐ 5 kali pairing ⇒ cek SEMUA token, bukan cuma yang pertama.
        //    Token ber-simbol muncul secara acak ⇒ 1 sampel bisa lolos.
        for ($i = 0; $i < 5; $i++) {
            $issued = $this->pairing->issue($terminal->id, (int) $this->merchant->id, 302, null);
            $result = $this->pairing->redeem(302, $issued['code'], 'SN-CTR-002-' . $i);

            $this->assertMatchesRegularExpression(
                '/^[A-Za-z0-9]+$/',
                (string) $result['device_token'],
                "token pada pairing ke-{$i} mengandung simbol/spasi",
            );
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    // 2. Validasi pairing ⇒ 422 JSON, BUKAN 302 redirect
    // ═══════════════════════════════════════════════════════════════════

    public function test_validasi_pairing_tanpa_accept_header_tetap_json_422(): void
    {
        // ⭐ TANPA header `Accept: application/json` — persis kondisi device
        //    Retrofit lama. Dulu jawabannya HTTP 302 (redirect HTML).
        //
        // ⚠️ `kode_gate` sengaja DIKOSONGKAN ⇒ payload benar-benar invalid
        //    ⇒ `validate()` gagal ⇒ inilah yang dulu jadi 302 redirect.
        //    (Kalau payload format-nya valid, `validate()` lolos dan error
        //    datang sebagai HTTP 200 + `response.code` — itu kontrak device.)
        $response = $this->post('/dolan/v1/device/pairing', [
            'code' => '123456',
            'sn' => 'SN-CTR-003',
        ]);

        $this->assertSame(
            422,
            $response->getStatusCode(),
            'validasi gagal harus 422 JSON, bukan 302 redirect (device tidak bisa baca error)',
        );

        $this->assertStringContainsString(
            'application/json',
            (string) $response->headers->get('Content-Type'),
            'respons validasi harus JSON',
        );

        $this->assertIsArray($response->json('response'), 'body harus punya envelope response');
        $this->assertSame(600, $response->json('response.code'));
        $this->assertNotEmpty($response->json('errors'), 'body harus berisi detail error per field');
    }

    public function test_validasi_pairing_kode_kurang_dari_enam_digit_422_json(): void
    {
        $response = $this->post('/dolan/v1/device/pairing', [
            'kode_gate' => 303,
            'code' => '12',
            'sn' => 'SN-CTR-004',
        ]);

        $this->assertSame(422, $response->getStatusCode());
        $this->assertNotEmpty($response->json('errors'));
    }

    // ═══════════════════════════════════════════════════════════════════
    // 3. Re-pairing SN berbeda ⇒ SAH, tapi ADA JEJAK audit
    // ═══════════════════════════════════════════════════════════════════

    public function test_repairing_sn_berbeda_diterima_dan_tercatat_di_audit(): void
    {
        $terminal = $this->gateTerminal('gate-ctr-rep-1');
        $this->mapToGate($terminal, 304);

        // ⭐ Pairing pertama — SN-LAMA.
        $issued = $this->pairing->issue($terminal->id, (int) $this->merchant->id, 304, null);
        $this->pairing->redeem(304, $issued['code'], 'SN-LAMA');

        $credential = DeviceCredential::query()
            ->where('terminal_code', $terminal->terminal_code)
            ->firstOrFail();
        $this->assertSame('SN-LAMA', $credential->sn);

        // ⭐ Pairing kedua dari perangkat BERBEDA — device replacement (SAH).
        $issued2 = $this->pairing->issue($terminal->id, (int) $this->merchant->id, 304, null);
        $result = $this->pairing->redeem(304, $issued2['code'], 'SN-BARU');

        $this->assertTrue(
            (bool) ($result['sn_replaced'] ?? false),
            'service harus menandai bahwa SN lama digantikan',
        );
        $this->assertSame('SN-LAMA', (string) ($result['previous_sn'] ?? ''));

        $credential->refresh();
        $this->assertSame('SN-BARU', $credential->sn, 'SN harus berpindah ke perangkat baru');
    }

    public function test_jejak_audit_repairing_sn_berbeda_tersimpan(): void
    {
        $terminal = $this->gateTerminal('gate-ctr-rep-2');
        $this->mapToGate($terminal, 305);

        $issued = $this->pairing->issue($terminal->id, (int) $this->merchant->id, 305, null);
        $this->postJson('/dolan/v1/device/pairing', [
            'kode_gate' => 305,
            'code' => $issued['code'],
            'sn' => 'SN-AUDIT-LAMA',
        ])->assertOk();

        $issued2 = $this->pairing->issue($terminal->id, (int) $this->merchant->id, 305, null);
        $this->postJson('/dolan/v1/device/pairing', [
            'kode_gate' => 305,
            'code' => $issued2['code'],
            'sn' => 'SN-AUDIT-BARU',
        ])->assertOk();

        // ⚠️ `terminal_code` disimpan di dalam `after_data` (JSON), bukan kolom
        //    terpisah ⇒ filter lewat operator `->>`.
        $rows = DB::table('audit_logs')
            ->where('action', 'device.pairing.consumed')
            ->whereRaw("after_data->>'terminal_code' = ?", [$terminal->terminal_code])
            ->orderBy('id')
            ->get();

        $this->assertCount(2, $rows, 'harus ada 2 jejak pairing');

        $reasons = $rows->map(fn ($r) => $r->after_data ? json_decode($r->after_data, true)['reason'] ?? null : null)->all();

        $this->assertContains(
            'redeem_ok',
            $reasons,
            'pairing pertama (SN baru) ⇒ reason=redeem_ok',
        );
        $this->assertContains(
            'replaced_sn',
            $reasons,
            'pairing kedua (SN berbeda) ⇒ HARUS ada jejak reason=replaced_sn',
        );
    }

    public function test_pairing_sn_sama_tidak_menandai_replaced(): void
    {
        $terminal = $this->gateTerminal('gate-ctr-rep-3');
        $this->mapToGate($terminal, 306);

        $issued = $this->pairing->issue($terminal->id, (int) $this->merchant->id, 306, null);
        $this->pairing->redeem(306, $issued['code'], 'SN-SAMA');

        $issued2 = $this->pairing->issue($terminal->id, (int) $this->merchant->id, 306, null);
        $result = $this->pairing->redeem(306, $issued2['code'], 'SN-SAMA');

        $this->assertFalse(
            (bool) ($result['sn_replaced'] ?? false),
            'pairing ulang di perangkat yang sama = rotasi token sah, BUKAN penggantian perangkat',
        );
    }

    public function test_respons_pairing_tidak_membocorkan_sn_lama_ke_device(): void
    {
        $terminal = $this->gateTerminal('gate-ctr-rep-4');
        $this->mapToGate($terminal, 307);

        $issued = $this->pairing->issue($terminal->id, (int) $this->merchant->id, 307, null);
        $this->postJson('/dolan/v1/device/pairing', [
            'kode_gate' => 307,
            'code' => $issued['code'],
            'sn' => 'SN-RAHASIA-LAMA',
        ])->assertOk();

        $issued2 = $this->pairing->issue($terminal->id, (int) $this->merchant->id, 307, null);
        $response = $this->postJson('/dolan/v1/device/pairing', [
            'kode_gate' => 307,
            'code' => $issued2['code'],
            'sn' => 'SN-BARU-2',
        ])->assertOk();

        $body = $response->getContent();

        $this->assertStringNotContainsString(
            'SN-RAHASIA-LAMA',
            $body,
            'SN lama (info internal tenant) TIDAK boleh keluar ke device',
        );
        $this->assertStringNotContainsString('previous_sn', $body);
        $this->assertStringNotContainsString('sn_replaced', $body);
        $this->assertStringNotContainsString('merchant_id', $body);
    }

    // ── helper ───────────────────────────────────────────────────────────

    private function gateTerminal(string $code): Terminal
    {
        $type = TerminalType::where('code', '2')->firstOrFail();

        return Terminal::create([
            'merchant_id'      => $this->merchant->id,
            'terminal_code'    => $code,
            'name'             => $code,
            'terminal_type_id' => $type->id,
            'active'           => true,
        ]);
    }

    private function mapToGate(Terminal $terminal, int $kodeGate): void
    {
        $product = Product::where('merchant_id', $this->merchant->id)->firstOrFail();

        $sector = ProductSector::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'product_id' => $product->id, 'kode_gate' => $kodeGate],
            ['quota_number' => 100, 'sector_name' => 'Sektor ' . $kodeGate, 'active' => true],
        );

        GateSector::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_id' => $terminal->id, 'product_sector_id' => $sector->id],
            ['quota_number' => 100],
        );
    }
}
