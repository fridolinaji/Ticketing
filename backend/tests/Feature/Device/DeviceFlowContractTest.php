<?php

namespace Tests\Feature\Device;

use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\DeviceCredential;
use App\Models\GateSector;
use App\Models\Merchant;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Str;
use Tests\TestCase;

/**
 * ⭐⭐⭐ HARNESS FLOW PENDAFTARAN KARTU → TOP-UP → DEDUCT.
 *
 * Plan: `docs/superpowers/plans/2026-12-22-perbaikan-komunikasi-apk-server-lokal.md`
 * Fase 1 (Task 1.3).
 *
 * ⚠️ MENGAPA HARNESS INI PENTING:
 *
 * Bukti lapangan (21 Des 2026, IIS log `u_ex261221.log`): APK **sudah** bisa
 * connect ke server lokal klien — 27 request `okhttp/4.12.0`, 24× HTTP 200.
 * TAPI **flow registrasi kartu / top-up / deduct TIDAK PERNAH**请求 sukses:
 * nol request `card/register`, `topup-confirm`, `deduct` di log.
 *
 * Akar cause (proven 22 Des 2026, uji in-process kernel Laravel):
 *  1. ⛔ `TopupConfirmRequest` & `DeductPrepaidRequest` **tidak punya field
 *     `username`** ⇒ middleware `vendor.device` menolak **401**
 *     ("Perangkat tidak dikenali atau tidak aktif").
 *  2. ⚠️ `kode_gate` tidak dikirim ⇒ `GateScopeResolver` menolak **1025**
 *     ("kode_gate wajib diisi") — HANYA kalau terminal punya ≠1 gate mapping.
 *
 * Harness ini mengunci kontrak itu supaya tidak bisa regresi lagi.
 *
 * ⭐ PAYLOAD DI SINI **PERSIS** mengikuti DTO APK
 * (`device-apps/shared/.../api/PrepaidDtos.kt`) + field tambahan yang
 * harus dikirim APK setelah fix Fase 2.
 */
class DeviceFlowContractTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private string $merchantCode;

    /** Terminal POS uji (kode gate 2 — sama dengan LOKET1 di server klien). */
    private string $tid = 'TEST-FLOW-01';
    private string $token;
    private int $kodeGate = 2;
    private string $cardNumber = '6281000000000099';

    protected function setUp(): void
    {
        parent::setUp();

        // ⭐ `RefreshDatabase` mengosongkan DB ⇒ merchant/sector harus di-seed.
        $this->seed(ReferenceDataSeeder::class);

        $this->merchant = Merchant::query()->where('code', 'taman-kyai-langgeng')->firstOrFail();
        $this->merchantCode = (string) $this->merchant->code;

        [$this->tid, $this->token, $this->kodeGate] = $this->siapkanTerminalPosDenganGate();
    }

    // ── helper ────────────────────────────────────────────────────────────

    /**
     * ⭐ Terminal POS + credential device + 1 gate_sector.
     *
     * ⚠️ `gate_sectors` WAJIB diisi `merchant_id` + `quota_number` — keduanya
     * NOT NULL di schema (terbukti saat setup: error SQL "null value in
     * column merchant_id").
     *
     * @return array{0:string,1:string,2:int}
     */
    private function siapkanTerminalPosDenganGate(): array
    {
        $type = TerminalType::query()->where('code', '4')->firstOrFail(); // ⚠️ '4' = POS

        // ⭐ `ReferenceDataSeeder` hanya membuat `kode_gate=1` (untuk terminal
        // gate). Test ini memakai `kode_gate=2` — sama dengan LOKET1 di server
        // klien (terverifikasi 22 Des 2026). Jadi sector dibuat di sini.
        $sector = ProductSector::query()
            ->where('merchant_id', $this->merchant->id)
            ->where('kode_gate', $this->kodeGate)
            ->first();

        if ($sector === null) {
            $product = \App\Models\Product::query()
                ->where('merchant_id', $this->merchant->id)
                ->firstOrFail();

            $sector = ProductSector::query()->create([
                'merchant_id'   => $this->merchant->id,
                'product_id'    => $product->id,
                'kode_gate'     => $this->kodeGate,
                'quota_number'  => 100,
                'sector_name'   => 'Loket Masuk',
                'active'        => true,
            ]);
        }

        $terminal = Terminal::query()->create([
            'merchant_id'      => $this->merchant->id,
            'terminal_code'    => $this->tid,
            'name'             => 'Test Flow POS',
            'terminal_type_id' => $type->id,
            'active'           => true,
        ]);

        GateSector::query()->create([
            'merchant_id'      => $this->merchant->id,
            'terminal_id'      => $terminal->id,
            'product_sector_id'=> $sector->id,
            'quota_number'     => 100,
        ]);

        // ⭐ Token alfanumerik (tanpa simbol) — sama seperti hasil pairing
        // setelah Fase 3 & provision-device.php.
        $token = Str::password(32, true, true, false, false);

        DeviceCredential::query()->create([
            'merchant_id'       => $this->merchant->id,
            'terminal_id'       => $terminal->id,
            'terminal_code'     => $this->tid,
            'token_hash'        => Hash::make($token),
            'debug_token_hash'  => Hash::make($token),
            'sn'                => 'ANDROID-TESTFLOW',
            'enable_mdd_card'   => true,
        ]);

        return [$this->tid, $token, $this->kodeGate];
    }

    /** @return array<string,string> Header device. */
    private function hdr(): array
    {
        return ['X-Device-Token' => $this->token];
    }

    // ── skenario ───────────────────────────────────────────────────────────

    /**
     * ⭐⭐⭐ SKENARIO UTAMA — flow penuh dengan payload final (setelah fix Fase 2).
     *
     * 6 langkah: register → inquiry → confirm → deduct → cek saldo → fail-closed.
     */
    public function test_flow_lengkap_registrasi_topup_deduct_dengan_payload_apk(): void
    {
        // 1. registrasi kartu — DTO RegisterCardRequest
        $this->postJson('/api/v1/card/register', [
            'tid'           => $this->tid,
            'card_uid'      => 'A1B2C3D4E5F60718',
            'card_number'   => $this->cardNumber,
            'reg_db'        => 'E2E_DB',
            'card_type'     => 1,
            'card_expirity' => '2027-12-31',
        ], $this->hdr())
            ->assertOk()
            ->assertJsonPath('response.code', 0);

        $this->assertNotNull(
            Card::query()->where('card_number', $this->cardNumber)->first(),
            'kartu harus terdaftar di DB setelah register'
        );

        // 2. inquiry — DTO TopupInquiryRequest + username (+ kode_gate eksplisit)
        $inq = $this->postJson('/api/v1/topup-inquiry', [
            'tid'         => $this->tid,
            'card_number' => $this->cardNumber,
            'amount'      => '50000',
            'bid'         => $this->merchantCode,
            'username'    => 'cashier',
            'kode_gate'   => $this->kodeGate,
            'reff_no'     => 'E2E-1',
        ], $this->hdr())
            ->assertOk()
            ->assertJsonPath('response.code', 0);

        $approval = (string) ($inq->json('data.approval_code') ?? '');
        $this->assertNotSame('', $approval, 'inquiry harus mengembalikan approval_code');

        // 3. confirm — DTO TopupConfirmRequest + username + approval_code
        $this->postJson('/api/v1/topup-confirm', [
            'approval_code'   => $approval,
            'card_number'     => $this->cardNumber,
            'last_balance'    => '0',
            'payment_method'  => 'cash',
            'payment_notes'   => '',
            'payment_provider'=> '',
            'reff_no'         => 'E2E-2',
            'sam_report'      => '',
            'tid'             => $this->tid,
            'username'        => 'cashier',
        ], $this->hdr())
            ->assertOk()
            ->assertJsonPath('response.code', 0);

        // 4. deduct — DTO DeductPrepaidRequest + username
        $this->postJson('/api/v1/deduct', [
            'amount'           => '25000',
            'bid'              => $this->merchantCode,
            'card_number'      => $this->cardNumber,
            'device_timestamp' => '',
            'last_balance'     => '50000',
            'mid'              => $this->merchantCode,
            'prev_balance'     => '50000',
            'reff_no'          => 'E2E-3',
            'request_timestamp'=> '',
            'sam_report'       => '',
            'tid'              => $this->tid,
            'username'         => 'cashier',
        ], $this->hdr())
            ->assertOk()
            ->assertJsonPath('response.code', 0);

        // 5. saldo benar-benar terpotong (bukan cuma response 200)
        $bal = $this->postJson('/api/v1/card-validation', [
            'tid'         => $this->tid,
            'card_number' => $this->cardNumber,
            'card_uid'    => 'A1B2C3D4E5F60718',
            'username'    => 'cashier',
        ], $this->hdr())
            ->assertOk()
            ->assertJsonPath('response.code', 0);

        $this->assertSame(
            '25000',
            (string) $bal->json('data.card_balance'),
            'saldo harus 50000 - 25000 = 25000'
        );

        $bucket = CardGateBalance::query()
            ->where('kode_gate', $this->kodeGate)
            ->first();

        $this->assertNotNull($bucket, 'harus ada bucket saldo per kode_gate');
        $this->assertSame(25000, (int) $bucket->last_balance);
        $this->assertSame(50000, (int) $bucket->prev_balance);
        $this->assertSame(-25000, (int) $bucket->diff);

        // 6. deduct melebihi saldo ⇒ FAIL-CLOSED (uang tidak boleh minus)
        $this->postJson('/api/v1/deduct', [
            'amount'           => '999999',
            'bid'              => $this->merchantCode,
            'card_number'      => $this->cardNumber,
            'last_balance'     => '25000',
            'mid'              => $this->merchantCode,
            'prev_balance'     => '25000',
            'reff_no'          => 'E2E-4',
            'tid'              => $this->tid,
            'username'         => 'cashier',
        ], $this->hdr())
            ->assertOk()
            ->assertJsonPath('response.code', 4099);
    }

    /**
     * ⛔ REGRESI BUG-1 — `topup-confirm` TANPA `username` harus DITOLAK 401.
     *
     * Ini persis kondisi APK lama (DTO `TopupConfirmRequest` tanpa `username`).
     * Kalau test ini gagal (jadi 200), berarti proteksi auth hilang.
     */
    public function test_topup_confirm_tanpa_username_ditolak_401(): void
    {
        $this->daftarkanKartu();

        $this->postJson('/api/v1/topup-confirm', [
            'approval_code'   => 'APPROVAL-MANUAL',
            'card_number'     => $this->cardNumber,
            'last_balance'    => '0',
            'payment_method'  => 'cash',
            'payment_notes'   => '',
            'payment_provider'=> '',
            'reff_no'         => 'E2E-NOUSER-1',
            'sam_report'      => '',
            'tid'             => $this->tid,
            // ⛔ TIDAK ADA 'username' — seperti DTO APK lama
        ], $this->hdr())
            ->assertStatus(401);
    }

    /**
     * ⛔ REGRESI BUG-1 — `deduct` TANPA `username` harus DITOLAK 401.
     */
    public function test_deduct_tanpa_username_ditolak_401(): void
    {
        $this->daftarkanKartu();

        $this->postJson('/api/v1/deduct', [
            'amount'           => '25000',
            'bid'              => $this->merchantCode,
            'card_number'      => $this->cardNumber,
            'device_timestamp' => '',
            'last_balance'     => '50000',
            'mid'              => $this->merchantCode,
            'prev_balance'     => '50000',
            'reff_no'          => 'E2E-NOUSER-2',
            'request_timestamp'=> '',
            'sam_report'       => '',
            'tid'              => $this->tid,
            // ⛔ TIDAK ADA 'username'
        ], $this->hdr())
            ->assertStatus(401);
    }

    /**
     * ⚠️ REGRESI BUG-2 — `topup-inquiry` tanpa `kode_gate`:
     * terminal dengan **tepat 1** gate mapping ⇒ auto-resolve (tidak error).
     *
     * Ini kondisi server klien saat ini (LOKET1 & 01 → 1 mapping).
     * Kalau nanti terminal dipetakan ke >1 wahana, auto-resolve mati ⇒
     * APK harus mengirim `kode_gate` eksplisit (Fase 2 Task 2.2).
     */
    public function test_topup_inquiry_tanpa_kode_gate_auto_resolve_kalau_satu_mapping(): void
    {
        $this->daftarkanKartu();

        $this->postJson('/api/v1/topup-inquiry', [
            'tid'         => $this->tid,
            'card_number' => $this->cardNumber,
            'amount'      => '50000',
            'bid'         => $this->merchantCode,
            'username'    => 'cashier',
            'reff_no'     => 'E2E-NOGATE-1',
            // ⛔ TIDAK ADA 'kode_gate'
        ], $this->hdr())
            ->assertOk()
            ->assertJsonPath('response.code', 0);
    }

    /**
     * ⛔ Terminal dengan >1 gate mapping + tanpa `kode_gate` ⇒ DITOLAK.
     *
     * Server WAJIB menolak (fail-closed) — device tidak boleh menebak bucket
     * saldo, karena saldo masuk bucket salah = uang hilang.
     */
    public function test_topup_inquiry_tanpa_kode_gate_ditolak_kalau_lebih_dari_satu_mapping(): void
    {
        $this->daftarkanKartu();

        // Tambah wahana kedua ke terminal yang sama ⇒ jadi ambigu.
        $sector2 = ProductSector::query()
            ->where('kode_gate', '!=', $this->kodeGate)
            ->where('active', true)
            ->firstOrFail();

        $terminal = Terminal::query()->where('terminal_code', $this->tid)->firstOrFail();

        GateSector::query()->create([
            'merchant_id'       => $this->merchant->id,
            'terminal_id'       => $terminal->id,
            'product_sector_id' => $sector2->id,
            'quota_number'      => 100,
        ]);

        $this->postJson('/api/v1/topup-inquiry', [
            'tid'         => $this->tid,
            'card_number' => $this->cardNumber,
            'amount'      => '50000',
            'bid'         => $this->merchantCode,
            'username'    => 'cashier',
            'reff_no'     => 'E2E-AMBIG-1',
        ], $this->hdr())
            ->assertOk()
            ->assertJsonPath('response.code', 1025);
    }

    /**
     * ⛔ `topup-confirm` tanpa `approval_code` ⇒ ditolak 1025
     * (kontrak berurutan: inquiry dulu, baru confirm).
     */
    public function test_topup_confirm_tanpa_approval_code_ditolak(): void
    {
        $this->daftarkanKartu();

        $this->postJson('/api/v1/topup-confirm', [
            // ⛔ TIDAK ADA 'approval_code'
            'card_number'     => $this->cardNumber,
            'last_balance'    => '0',
            'payment_method'  => 'cash',
            'payment_notes'   => '',
            'payment_provider'=> '',
            'reff_no'         => 'E2E-NOAPP-1',
            'sam_report'      => '',
            'tid'             => $this->tid,
            'username'        => 'cashier',
        ], $this->hdr())
            ->assertOk()
            ->assertJsonPath('response.code', 1025);
    }

    // ── util ───────────────────────────────────────────────────────────────

    private function daftarkanKartu(): void
    {
        $this->postJson('/api/v1/card/register', [
            'tid'           => $this->tid,
            'card_uid'      => 'A1B2C3D4E5F60718',
            'card_number'   => $this->cardNumber,
            'reg_db'        => 'E2E_DB',
            'card_type'     => 1,
            'card_expirity' => '2027-12-31',
        ], $this->hdr())
            ->assertOk()
            ->assertJsonPath('response.code', 0);
    }
}
