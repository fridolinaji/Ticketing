<?php

declare(strict_types=1);

namespace Ticketing\CryptoService\Tests;

use PHPUnit\Framework\TestCase;
use Ticketing\CryptoService\Crypto\DeriveKey;
use Ticketing\CryptoService\Http\LibraryEndpoints;
use Ticketing\CryptoService\Http\LibraryGateway;

/**
 * ⭐ Uji gateway `library/v1/*` (bukan HTTP sungguhan — pakai fake upstream).
 */
final class LibraryGatewayTest extends TestCase
{
    private const MK = '30313233343536373839414230313233';
    private const MC = '30313233343536373839414230313233';
    private const WK = '30313233343536373839414230313233';

    private function gateway(FakeUpstream $upstream): LibraryGateway
    {
        return new LibraryGateway(new DeriveKey(self::MK, self::MC, self::WK), $upstream);
    }

    /**
     * ⭐ Semua 9 endpoint library harus dikenali.
     */
    public function test_all_nine_endpoints_are_supported(): void
    {
        $expected = [
            '/library/v1/card-info',
            '/library/v1/topup-balance',
            '/library/v1/topup-tickets',
            '/library/v1/deduct-balance',
            '/library/v1/void-balance',
            '/library/v1/card-refund',
            '/library/v1/redeem-ticket',
            '/library/v1/post-perso',
            '/library/v1/audit-history',
        ];

        self::assertSame($expected, array_keys(LibraryEndpoints::all()));

        foreach ($expected as $p) {
            self::assertTrue(LibraryEndpoints::supports($p), $p.' harus didukung');
        }

        self::assertFalse(LibraryEndpoints::supports('/library/v1/tidak-ada'));
        self::assertFalse(LibraryEndpoints::supports('/api/v1/topup-inquiry'));
    }

    /**
     * ⭐ Request terenkripsi → diteruskan ke upstream sebagai JSON plaintext.
     */
    public function test_encrypted_request_is_decrypted_and_forwarded(): void
    {
        $upstream = new FakeUpstream('{"result":"ok"}');
        $gateway = $this->gateway($upstream);

        $payload = ['card_number' => '6281000000000001', 'amount' => '50000'];
        $deriver = new DeriveKey(self::MK, self::MC, self::WK);

        $body = json_encode(['data' => $deriver->encryptRequest(json_encode($payload))]);

        $result = $gateway->handle('/library/v1/card-info', (string) $body);

        self::assertSame(200, $result['status']);
        self::assertCount(1, $upstream->calls);
        self::assertSame('/internal/library/v1/card-info', $upstream->calls[0]['path']);
        self::assertSame($payload, $upstream->calls[0]['payload']);
    }

    /**
     * ⭐ Respons upstream harus dikembalikan TERENKRIPSI (ciphertext mentah).
     */
    public function test_response_is_encrypted_and_decryptable(): void
    {
        $upstream = new FakeUpstream('{"result":"ok","x":1}');
        $gateway = $this->gateway($upstream);
        $deriver = new DeriveKey(self::MK, self::MC, self::WK);

        $body = json_encode(['data' => $deriver->encryptRequest('{"card_number":"6281"}')]);

        $result = $gateway->handle('/library/v1/topup-balance', (string) $body);

        self::assertStringStartsWith('text/plain', $result['content_type']);
        // bukan JSON — ciphertext mentah
        self::assertStringNotContainsString('"result"', $result['body']);
        self::assertSame('{"result":"ok","x":1}', $deriver->decryptRequest($result['body']));
    }

    /**
     * ⭐ Endpoint tak dikenal ⇒ 404.
     */
    public function test_unknown_endpoint_returns_404(): void
    {
        $result = $this->gateway(new FakeUpstream())->handle('/library/v1/entah', '{}');

        self::assertSame(404, $result['status']);
    }

    /**
     * ⭐ Body tanpa field `data` ⇒ 400 dengan pesan jelas.
     */
    public function test_missing_data_field_returns_400(): void
    {
        $result = $this->gateway(new FakeUpstream())->handle('/library/v1/card-info', '{"bukan":"data"}');

        self::assertSame(400, $result['status']);
        // ⭐ Pesan menyebut field wire yang benar (`_`).
        self::assertStringContainsString('"_"', $result['body']);
    }

    /**
     * ⭐ Body kosong ⇒ 400.
     */
    public function test_empty_body_returns_400(): void
    {
        $result = $this->gateway(new FakeUpstream())->handle('/library/v1/card-info', '');

        self::assertSame(400, $result['status']);
    }

    /**
     * ⭐ Payload terenkripsi dengan kunci salah ⇒ 400, tanpa membocorkan detail.
     */
    public function test_garbage_payload_returns_400_without_leaking(): void
    {
        $body = json_encode(['data' => base64_encode('bukan ciphertext yang benar')]);

        $result = $this->gateway(new FakeUpstream())->handle('/library/v1/card-info', (string) $body);

        self::assertSame(400, $result['status']);
        self::assertStringNotContainsString('AES', $result['body']);
        self::assertStringNotContainsString('key', strtolower($result['body']));
    }

    /**
     * ⭐ Status upstream diteruskan (mis. 404 dari server ticketing).
     */
    public function test_upstream_status_is_forwarded(): void
    {
        $upstream = new FakeUpstream('{"error":"tidak ditemukan"}', 404);
        $gateway = $this->gateway($upstream);
        $deriver = new DeriveKey(self::MK, self::MC, self::WK);

        $body = json_encode(['data' => $deriver->encryptRequest('{}')]);

        $result = $gateway->handle('/library/v1/card-info', (string) $body);

        self::assertSame(404, $result['status']);
    }

    /**
     * ⭐ Path upstream harus memetakan benar untuk 9 endpoint.
     */
    public function test_upstream_paths_are_mapped(): void
    {
        self::assertSame('/internal/library/v1/card-info', LibraryEndpoints::upstreamPath('/library/v1/card-info'));
        self::assertSame('/internal/library/v1/audit-history', LibraryEndpoints::upstreamPath('/library/v1/audit-history'));
    }

    /**
     * ⭐ Base64 TIDAK valid (bukan sekadar ciphertext salah) ⇒ 400.
     *
     * ⭐ Kasus ini sebelumnya bocor jadi HTTP 500 karena
     * `InvalidArgumentException` tidak tertangkap. Test ini menjaga agar
     * tidak regressi.
     */
    public function test_invalid_base64_returns_400_not_500(): void
    {
        $result = $this->gateway(new FakeUpstream())->handle(
            '/library/v1/card-info',
            (string) json_encode(['data' => '!!!bukan base64!!!'])
        );

        self::assertSame(400, $result['status']);
    }


    /**
     * ⭐⭐ KONTRAK WIRE ASLI: `SecureApiRequest` memakai @SerializedName("_")
     * sehingga field JSON-nya "_" (BUKAN "data").
     * Sumber: DEX id.mdd.mifare_mdd_lib.model.api.SecureApiRequest
     *
     * ⭐ Test ini menjaga kompatibilitas dengan APK existing.
     */
    public function test_underscore_envelope_is_accepted(): void
    {
        $upstream = new FakeUpstream('{"ok":true}');
        $gateway = $this->gateway($upstream);
        $deriver = new DeriveKey(self::MK, self::MC, self::WK);

        $body = json_encode(['_' => $deriver->encryptRequest('{"card_number":"6281"}')]);

        $result = $gateway->handle('/library/v1/card-info', (string) $body);

        self::assertSame(200, $result['status']);
        self::assertSame('6281', $upstream->calls[0]['payload']['card_number']);
    }

    /**
     * ⭐ Alias "data" tetap diterima (dipakai tooling internal & APK baru).
     */
    public function test_data_alias_is_still_accepted(): void
    {
        $upstream = new FakeUpstream('{"ok":true}');
        $gateway = $this->gateway($upstream);
        $deriver = new DeriveKey(self::MK, self::MC, self::WK);

        $body = json_encode(['data' => $deriver->encryptRequest('{"card_number":"6281"}')]);

        $result = $gateway->handle('/library/v1/card-info', (string) $body);

        self::assertSame(200, $result['status']);
        self::assertSame('6281', $upstream->calls[0]['payload']['card_number']);
    }

    /**
     * ⭐ Envelope tanpa `_` maupun `data` ⇒ 400.
     */
    public function test_envelope_without_ciphertext_field_returns_400(): void
    {
        $result = $this->gateway(new FakeUpstream())->handle(
            '/library/v1/card-info',
            (string) json_encode(['lain' => 'xyz'])
        );

        self::assertSame(400, $result['status']);
    }

}
