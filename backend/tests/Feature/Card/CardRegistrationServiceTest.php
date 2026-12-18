<?php

namespace Tests\Feature\Card;

use App\Models\Card;
use App\Models\Merchant;
use App\Models\User;
use App\Services\Card\CardRegistrationService;
use App\Services\Prepaid\PrepaidContext;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ F8.4 — Registrasi kartu (layanir).
 *
 * Kontrak:
 *  1. Registrasi ⇒ kartu **aktif**, `registered_at` terisi.
 *  2. Saldo awal (opsional) ⇒ dicatat lewat **ledger**, bukan langsung
 *     menulis `balance_cached` — supaya `card_transactions` +
 *     `card_histories` ikut terbentuk (bila kita butuh rekonsiliasi).
 *  3. ⭐ Duplikat (card_number / card_uid sama, tenant sama) ⇒ **ditolak**
 *     dengan kode bisnis yang jelas — bukan menimpa kartu lama.
 *  4. Tenant datang dari **konteks**, bukan dari input bebas.
 *  5. Nomor/UID wajib diisi (minimal salah satu).
 */
class CardRegistrationServiceTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private PrepaidContext $ctx;
    private CardRegistrationService $service;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        $this->ctx = new PrepaidContext($this->merchant);
        // ⭐ Resolve lewat container supaya dependency (CardLedger) ikut ter-wire.
        $this->service = app(CardRegistrationService::class);
    }

    public function test_register_creates_active_card_with_registered_at(): void
    {
        $card = $this->service->register([
            'card_number'  => '6281000000007001',
            'card_uid'     => 'UID-7001',
            'card_expirity'=> now()->addYear()->format('Y-m-d'),
        ], $this->ctx);

        $this->assertNotNull($card->id);
        $this->assertSame('active', $card->status);
        $this->assertNotNull($card->registered_at, 'registered_at wajib terisi.');
        $this->assertSame(0, (int) $card->balance_cached);
        $this->assertFalse((bool) $card->is_block);
    }

    public function test_register_accepts_uid_only(): void
    {
        // ⭐ `card_number` boleh kosong — UID MIFARE selalu ada.
        $card = $this->service->register([
            'card_uid' => 'UID-ONLY-7002',
        ], $this->ctx);

        $this->assertNotNull($card->id);
        $this->assertSame('UID-ONLY-7002', $card->card_uid);
    }

    public function test_register_rejects_duplicate_card_number(): void
    {
        $this->service->register(['card_number' => '6281000000007003', 'card_uid' => 'UID-7003-A'], $this->ctx);

        $this->expectException(\App\Exceptions\PrepaidBusinessException::class);

        $this->service->register(['card_number' => '6281000000007003', 'card_uid' => 'UID-7003-B'], $this->ctx);
    }

    public function test_register_rejects_duplicate_card_uid(): void
    {
        $this->service->register(['card_uid' => 'UID-DUP-7004'], $this->ctx);

        $this->expectException(\App\Exceptions\PrepaidBusinessException::class);

        $this->service->register(['card_uid' => 'UID-DUP-7004'], $this->ctx);
    }

    public function test_register_requires_uid(): void
    {
        // ⭐ `cards.card_uid` NOT NULL di DB — UID wajib.
        $this->expectException(\App\Exceptions\PrepaidBusinessException::class);

        $this->service->register([], $this->ctx);
    }

    public function test_register_requires_uid_even_when_number_given(): void
    {
        $this->expectException(\App\Exceptions\PrepaidBusinessException::class);

        $this->service->register(['card_number' => '6281000000007999'], $this->ctx);
    }

    public function test_register_with_initial_balance_uses_ledger(): void
    {
        $card = $this->service->register([
            'card_number' => '6281000000007005',
            'card_uid'    => 'UID-7005',
            'balance'     => 50000,
        ], $this->ctx);

        $card->refresh();

        $this->assertSame(50000, (int) $card->balance_cached);

        // ⭐ Saldo awal harus TER CATAT di ledger (bukan hanya cache).
        $this->assertDatabaseHas('card_transactions', [
            'card_id'         => $card->id,
            'transaction_type'=> 'topup',
            'amount'          => 50000,
        ]);
    }

    public function test_register_does_not_touch_other_tenant_card(): void
    {
        $other = Merchant::create([
            'code' => 'LAIN', 'name' => 'Tenant Lain', 'active' => true,
        ]);

        $this->service->register(['card_number' => '6281000000007006', 'card_uid' => 'UID-7006-A'], $this->ctx);

        // Kartu dengan nomor sama di tenant LAIN tetap boleh dibuat.
        $card = $this->service->register(
            ['card_number' => '6281000000007006', 'card_uid' => 'UID-7006-B'],
            new PrepaidContext($other),
        );

        $this->assertNotNull($card->id);
        $this->assertSame((int) $other->id, (int) $card->merchant_id);
    }

    public function test_register_rejects_negative_initial_balance(): void
    {
        $this->expectException(\App\Exceptions\PrepaidBusinessException::class);

        $this->service->register([
            'card_number' => '6281000000007007',
            'card_uid'    => 'UID-7007',
            'balance'     => -1000,
        ], $this->ctx);
    }

    // ═══════════════════════════════════════════════════════════════════
    // ⭐ DEFAULT PERSONA (K-C — kartu token UID, 17 Des 2026)
    //
    // ⭐ Tanpa aktivasi kartu, persona TAK bisa dibaca dari kartu ⇒
    //   server WAJIB mengisinya:
    //   - `card_expirity` WAJIB terisi (default +1 tahun). Alasannya:
    //     `TopupService::assertUsable()` HANYA memproteksi expiry bila
    //     kolom ini tidak kosong ⇒ kosong = kartu tidak pernah kedaluwarsa
    //     = kebocoran pendapatan.
    //   - `card_type` default 3 (tipe persona vendor) ⇒ kontrak ke vendor
    //     tetap sama (device lama mengirim `card_type` dari kartu).
    //   - `reg_db` default 16 digit (epoch detik + 6 nol) ⇒ penanda
    //     "kartu terdaftar sejak kapan".
    // ═══════════════════════════════════════════════════════════════════

    public function test_registrasi_mengisi_expiry_card_type_dan_reg_db_default(): void
    {
        $card = $this->service->register([
            'card_number' => '6281000000007008',
            'card_uid'    => 'UID-7008',
        ], $this->ctx);

        $this->assertNotNull(
            $card->card_expirity,
            'card_expirity WAJIB terisi — kalau kosong proteksi expiry mati.'
        );
        $this->assertSame(
            3,
            (int) $card->card_type,
            'card_type default 3 (tipe persona vendor).'
        );
        $this->assertMatchesRegularExpression(
            '/^\d{16}$/',
            (string) $card->reg_db,
            'reg_db default harus 16 digit (epoch + 6 nol).'
        );
    }

    public function test_expiry_default_adalah_satu_tahun_dari_registrasi(): void
    {
        $card = $this->service->register([
            'card_number' => '6281000000007009',
            'card_uid'    => 'UID-7009',
        ], $this->ctx);

        $expected = now()->addYear()->format('Y-m-d');

        $this->assertSame(
            $expected,
            \Illuminate\Support\Carbon::parse($card->card_expirity)->format('Y-m-d')
        );
    }

    public function test_nilai_persona_dari_payload_tidak_di_overwrite_default(): void
    {
        // ⭐ Kalau client memang mengirim persona, itu yang dipakai.
        $card = $this->service->register([
            'card_number'   => '6281000000007010',
            'card_uid'      => 'UID-7010',
            'card_type'     => 4,
            'card_expirity' => '2030-06-30',
            'reg_db'        => '1700000000123456',
        ], $this->ctx);

        $this->assertSame(4, (int) $card->card_type);
        $this->assertSame('2030-06-30', $card->card_expirity);
        $this->assertSame('1700000000123456', $card->reg_db);
    }
}
