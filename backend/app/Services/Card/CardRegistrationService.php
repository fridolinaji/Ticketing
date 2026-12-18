<?php

namespace App\Services\Card;

use App\Exceptions\PrepaidBusinessException;
use App\Models\Card;
use App\Services\Prepaid\CardLedger;
use App\Services\Prepaid\PrepaidContext;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ F8.4 — Registrasi kartu (di layar loket).
 *
 * ⭐ Membuat baris `cards` berstatus **aktif** + `registered_at` terisi.
 *
 * ⭐ **Saldo awal dicatat lewat LEDGER** (`CardLedger::credit`), bukan
 *   langsung menulis `cards.balance_cached` — supaya `card_transactions`
 *   + `card_histories` ikut terbentuk. Kalau hanya menulis cache, saldo
 *   awal akan hilang begitu ledger dibaca ulang
 *   (`Card::currentBalance()` membaca transaksi terakhir, bukan cache).
 *
 * ⭐ **Duplikat ditolak**, bukan menimpa: `cards` punya
 *   `UNIQUE (merchant_id, card_uid)` dan `UNIQUE (merchant_id, card_number)`.
 *   Menimpa berarti menghancurkan riwayat pelanggan.
 *
 * ⭐ **Tenant dari konteks** (`PrepaidContext`), bukan dari input bebas —
 *   anti cross-tenant.
 */
class CardRegistrationService
{
    public function __construct(private readonly CardLedger $ledger) {}

    /**
     * Registrasi kartu baru.
     *
     * @param array $p  `card_number`, `card_uid`, `card_expirity`, `balance`
     * @return Card
     *
     * @throws PrepaidBusinessException
     */
    public function register(array $p, PrepaidContext $ctx): Card
    {
        $merchantId = (int) $ctx->merchant->id;

        $cardNumber = trim((string) self::field($p, 'card_number') ?? '');
        $cardUid    = trim((string) self::field($p, 'card_uid') ?? '');

        // ⭐ `cards.card_uid` = NOT NULL di DB (ditemukan saat TDD) — UID
        //   MIFARE selalu ada, jadi wajib diisi. `card_number` boleh kosong
        //   (tidak semua kartu Exclusive tercetak nomornya).
        if ($cardUid === '') {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_INVALID_CARD,
                'card_uid wajib diisi'
            );
        }

        $this->assertNotDuplicate($merchantId, $cardNumber, $cardUid);

        // ⭐⭐⭐ DEFAULT PERSONA (K-C — kartu token UID, 17 Des 2026).
        //
        // ⭐ Tanpa aktivasi kartu, persona TAK bisa dibaca dari kartu ⇒
        //   server WAJIB mengisinya sendiri:
        //
        //   - `card_expirity` WAJIB terisi (default +1 tahun).
        //     ⚠️ `TopupService::assertUsable()` HANYA memproteksi expiry
        //     bila kolom ini tidak kosong ⇒ kosong = kartu tidak pernah
        //     kedaluwarsa = kebocoran pendapatan.
        //   - `card_type` default 3 (tipe persona vendor) ⇒ kontrak ke vendor
        //     tetap sama.
        //   - `reg_db` default 16 digit (epoch detik + 6 nol) ⇒ penanda
        //     "kartu terdaftar sejak kapan".
        $expiry = trim((string) (self::field($p, 'card_expirity') ?? ''));
        if ($expiry !== '') {
            $expiry = \Illuminate\Support\Carbon::parse($expiry)->format('Y-m-d');
        } else {
            $expiry = now()->addYear()->format('Y-m-d');
        }

        $cardType = self::field($p, 'card_type');
        $cardType = ($cardType === null || $cardType === '') ? 3 : (int) $cardType;

        $regDb = trim((string) (self::field($p, 'reg_db') ?? ''));
        if ($regDb === '') {
            $regDb = sprintf('%d000000', time());
        }

        $card = Card::create([
            'merchant_id'     => $merchantId,
            'card_uid'        => $cardUid,
            'card_number'     => $cardNumber !== '' ? $cardNumber : null,
            'reg_db'          => $regDb,
            'bank_type'       => self::field($p, 'bank_type'),
            'card_type'       => $cardType,
            'deposit_amount'  => 0,
            'card_expirity'   => $expiry,
            'ticket_expirity' => self::field($p, 'ticket_expirity'),
            'is_block'        => false,
            'status'          => 'active',
            'balance_cached'  => 0,
            'registered_at'   => now(),
        ]);

        $balance = $this->toAmount(self::field($p, 'balance'));
        if ($balance < 0) {
            throw new PrepaidBusinessException(
                TicketingCode::ERROR_TOPUP_BALANCE,
                'saldo awal tidak boleh negatif'
            );
        }

        if ($balance > 0) {
            // ⭐ lewat ledger ⇒ `card_transactions` + `card_histories` terbentuk.
            $this->ledger->credit(
                card: $card,
                amount: $balance,
                type: 'topup',
                terminalId: $ctx->terminal?->id,
                outletId: $ctx->outlet?->id,
                idempotencyKey: 'register:'.$merchantId.':'.($cardUid ?: $cardNumber),
                description: 'Saldo awal saat registrasi kartu',
            );

            $card->refresh();
        }

        return $card;
    }

    /**
     * ⭐ Tolak duplikat dengan pesan yang jelas.
     *
     * `cards` punya UNIQUE pada `(merchant_id, card_uid)` dan
     * `(merchant_id, card_number)` — jadi pengecekan di sini hanya supaya
     * pesannya ramah, bukan untuk menjaga integritas database.
     */
    private function assertNotDuplicate(int $merchantId, string $cardNumber, string $cardUid): void
    {
        $query = Card::query()->where('merchant_id', $merchantId);

        if ($cardNumber !== '') {
            $exists = (clone $query)->where('card_number', $cardNumber)->exists();
            if ($exists) {
                throw new PrepaidBusinessException(
                    TicketingCode::ERROR_INVALID_CARD,
                    'Nomor kartu sudah terdaftar: '.$cardNumber
                );
            }
        }

        if ($cardUid !== '') {
            $exists = (clone $query)->where('card_uid', $cardUid)->exists();
            if ($exists) {
                throw new PrepaidBusinessException(
                    TicketingCode::ERROR_INVALID_CARD,
                    'UID kartu sudah terdaftar: '.$cardUid
                );
            }
        }
    }

    /**
     * Ambil field dari payload (snake_case + fallback camelCase).
     */
    private static function field(array $p, string $snake): mixed
    {
        if (array_key_exists($snake, $p)) {
            return $p[$snake];
        }
        $camel = lcfirst(str_replace(' ', '', ucwords(str_replace('_', ' ', $snake))));

        return $p[$camel] ?? null;
    }

    /**
     * Nominal uang = integer (tanpa float).
     */
    private function toAmount(mixed $raw): int
    {
        if ($raw === null || $raw === '') {
            return 0;
        }
        if (is_int($raw) || is_float($raw)) {
            return (int) $raw;
        }
        $s = str_replace(['.', ',', ' '], '', trim((string) $raw));

        return is_numeric($s) ? (int) $s : 0;
    }
}
