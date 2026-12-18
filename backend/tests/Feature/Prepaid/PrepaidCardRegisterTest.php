<?php

namespace Tests\Feature\Prepaid;

use App\Models\Card;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ Registrasi kartu dari device LOKET — `POST /api/v1/card/register`.
 *
 * Perilaku yang dikunci di sini:
 *  1. Device dengan token valid + `tid` ⇒ kartu terdaftar di merchant device.
 *  2. ⭐⭐⭐ MERCHANT DIAMBIL DARI TERMINAL, BUKAN dari payload `mid`.
 *     Kalau merchant ikut payload, device A bisa mendaftarkan kartu ke
 *     merchant B (cross-tenant) — ini yang dikunci test kedua.
 *  3. Tanpa token ⇒ ditolak (401), bukan data palsu.
 *  4. `card_uid` kosong ⇒ error bisnis (kontrak: HTTP 200 + `response.code`),
 *     bukan fatal 500, dan tidak ada baris kartu yang dibuat.
 */
class PrepaidCardRegisterTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
    }

    private function token(): string
    {
        return (string) env('SEED_DEVICE_TOKEN');
    }

    public function test_device_berhasil_mendaftarkan_kartu(): void
    {
        $response = $this->postJson('/api/v1/card/register', [
            'debugToken' => $this->token(),
            'tid'        => 'pos-taman-kyai-langgeng-1-0051',
            'card_uid'   => 'AABBCCDDEEFF',
            'card_number'=> 'TEST-CARD-001',
        ]);

        $response->assertOk();
        $this->assertSame(0, (int) $response->json('response.code'));

        $card = Card::query()->where('card_uid', 'AABBCCDDEEFF')->first();

        $this->assertNotNull($card, 'Kartu harus terdaftar di DB.');
        $this->assertSame('TEST-CARD-001', $card->card_number);
        $this->assertSame(0, (int) $card->balance_cached, 'Saldo awal kartu baru = 0.');
        $this->assertNotNull($card->registered_at);
    }

    /**
     * ⭐⭐⭐ T3.5 (14 Des 2026) — profil persona ikut tersimpan saat registrasi.
     *
     * App LOKET mengirim `reg_db` / `card_type` / `card_expirity` hasil
     * READ-BACK kartu fisik. Backend wajib menyimpannya, karena
     * `TopupService::assertUsable()` **hanya** memproteksi expiry kalau
     * `card_expirity` terisi ⇒ tanpa ini proteksi expiry server TIDAK aktif.
     */
    public function test_profil_persona_kartu_tersimpan_saat_registrasi(): void
    {
        $response = $this->postJson('/api/v1/card/register', [
            'debugToken'    => $this->token(),
            'tid'           => 'pos-taman-kyai-langgeng-1-0051',
            'card_uid'      => 'AABBCCDDEEFF',
            'card_number'   => 'TEST-CARD-PERSONA',
            'reg_db'        => '1797235178000000',
            'card_type'     => 3,
            'card_expirity' => '2027-12-14',
        ]);

        $response->assertOk();
        $this->assertSame(0, (int) $response->json('response.code'));

        $card = Card::query()->where('card_uid', 'AABBCCDDEEFF')->first();

        $this->assertNotNull($card);
        $this->assertSame('1797235178000000', $card->reg_db, 'reg_db harus tersimpan.');
        $this->assertSame(3, (int) $card->card_type, 'card_type harus tersimpan.');
        $this->assertSame('2027-12-14', $card->card_expirity, 'card_expirity harus tersimpan.');
    }

    /**
     * ⭐⭐⭐ T3.5 — request TANPA persona tetap jalan, **persona diisi server**.
     *
     * ⭐⭐⭐ K-C (kartu token UID, 17 Des 2026): persona **TIDAK lagi**
     * dibaca dari kartu ⇒ server WAJIB mengisinya sendiri:
     *
     *  - `card_expirity` default = **+1 tahun** dari sekarang.
     *    ⚠️ WAJIB terisi — `TopupService::assertUsable()` hanya memproteksi
     *    expiry bila kolom ini tidak kosong ⇒ kosong = kebocoran pendapatan.
     *  - `card_type` default = 3 (tipe persona vendor).
     *  - `reg_db` default = 16 digit (epoch detik + 6 nol).
     *
     * ⭐ Perilaku LAMA (kosong ⇒ proteksi expiry mati) sudah **diubah
     * sengaja** oleh Task 2.3 plan kartu-token-uid.
     */
    public function test_registrasi_tanpa_persona_tetap_berhasil(): void
    {
        $response = $this->postJson('/api/v1/card/register', [
            'debugToken'  => $this->token(),
            'tid'         => 'pos-taman-kyai-langgeng-1-0051',
            'card_uid'    => 'AABBCCDDEEFF',
            'card_number' => 'TEST-CARD-NOPROFILE',
        ]);

        $response->assertOk();
        $this->assertSame(0, (int) $response->json('response.code'));

        $card = Card::query()->where('card_uid', 'AABBCCDDEEFF')->first();

        $this->assertNotNull($card);

        // ⭐ `card_expirity` default server = +1 tahun (WIB).
        $expectedExpiry = now()->addYear()->format('Y-m-d');
        $this->assertSame(
            $expectedExpiry,
            $card->card_expirity,
            'card_expirity WAJIB diisi server (+1 tahun) bila tidak dikirim.',
        );

        // ⭐ `card_type` default 3.
        $this->assertSame(3, (int) $card->card_type, 'card_type default = 3.');

        // ⭐ `reg_db` default 16 digit (epoch detik + 6 nol).
        $this->assertNotNull($card->reg_db);
        $this->assertMatchesRegularExpression('/^\d{16}$/', (string) $card->reg_db);
    }

    public function test_merchant_diambil_dari_terminal_bukan_dari_payload(): void
    {
        // ⭐ Merchant lain — device mencoba mendaftarkan kartu ke merchant yang
        //   bukan miliknya (permintaan cross-tenant).
        $otherId = DB::table('merchants')->insertGetId([
            'code'        => 'LAIN001',
            'name'        => 'Merchant Lain',
            'legal_name'  => 'PT Merchant Lain',
            'active'      => 1,
            'created_at'  => now(),
            'updated_at'  => now(),
        ]);

        $terminalMerchantId = (int) DB::table('terminals')
            ->where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')
            ->value('merchant_id');

        $this->postJson('/api/v1/card/register', [
            'debugToken' => $this->token(),
            'tid'        => 'pos-taman-kyai-langgeng-1-0051',
            'mid'        => 'LAIN001',
            'card_uid'   => 'BBCCDDEEFF00',
        ])->assertOk();

        $card = Card::query()->where('card_uid', 'BBCCDDEEFF00')->first();

        $this->assertNotNull($card, 'Kartu harus tetap terdaftar.');
        $this->assertSame(
            $terminalMerchantId,
            (int) $card->merchant_id,
            '⛔ Kartu harus masuk merchant TERMINAL device, bukan merchant dari payload.'
        );
        $this->assertNotSame(
            (int) $otherId,
            (int) $card->merchant_id,
            '⛔ Kartu TIDAK boleh masuk merchant dari payload (cross-tenant).'
        );
    }

    public function test_tanpa_token_ditolak(): void
    {
        $this->postJson('/api/v1/card/register', [
            'tid'      => 'pos-taman-kyai-langgeng-1-0051',
            'card_uid' => 'CCDDEEFF0011',
        ])->assertUnauthorized();

        $this->assertNull(
            Card::query()->where('card_uid', 'CCDDEEFF0011')->first(),
            'Tanpa token tidak boleh ada kartu yang dibuat.'
        );
    }

    public function test_card_uid_kosong_ditolak_sebagai_error_bisnis(): void
    {
        $response = $this->postJson('/api/v1/card/register', [
            'debugToken' => $this->token(),
            'tid'        => 'pos-taman-kyai-langgeng-1-0051',
            'card_uid'   => '',
        ]);

        // ⭐ Kontrak prepaid: error bisnis = HTTP 200 + `response.code` != 0.
        $response->assertOk();
        $this->assertNotSame(0, (int) $response->json('response.code'));
        $this->assertNull(
            Card::query()->where('card_uid', '=', '')->first(),
            'Kartu tanpa UID tidak boleh dibuat.'
        );
    }
}
