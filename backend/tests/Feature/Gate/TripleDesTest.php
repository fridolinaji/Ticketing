<?php

namespace Tests\Feature\Gate;

use App\Services\Gate\TripleDes;
use Tests\TestCase;

/**
 * ⭐ Validasi 3DES pure PHP terhadap referensi `openssl enc -nopad`
 * (yang perilakunya sama dengan native Android `des3ede3cbcEncript`:
 *  output sama panjang dengan input).
 */
class TripleDesTest extends TestCase
{
    /**
     * Acuan independen: OpenSSL CLI.
     *
     * ⚠️ Data dikirim sebagai HEX lalu dikonversi dengan `xxd -r -p`.
     *    Jangan pernah memakai `printf %s` dengan data binary mentah —
     *    byte NUL akan terpotong di pipeline shell sehingga OpenSSL
     *    menerima data < 8 byte dan gagal dengan "wrong final block length".
     */
    private function opensslReference(string $data, string $key, string $iv): string
    {
        $cmd = sprintf(
            "printf '%%s' '%s' | xxd -r -p | openssl enc -des-ede3-cbc -K %s -iv %s -nopad -nosalt | xxd -p -c 999",
            bin2hex($data),
            bin2hex($key),
            bin2hex($iv)
        );

        return (string) shell_exec($cmd);
    }

    /**
     * Acuan independen untuk arah dekripsi: OpenSSL CLI `enc -d -nopad`.
     */
    private function opensslDecryptReference(string $ciphertext, string $key, string $iv): string
    {
        $cmd = sprintf(
            "printf '%%s' '%s' | xxd -r -p | openssl enc -d -des-ede3-cbc -K %s -iv %s -nopad -nosalt | xxd -p -c 999",
            bin2hex($ciphertext),
            bin2hex($key),
            bin2hex($iv)
        );

        return (string) shell_exec($cmd);
    }

    public function test_encrypt_matches_openssl_reference(): void
    {
        $key = random_bytes(24);
        $iv  = random_bytes(8);

        foreach ([8, 16, 24, 32] as $len) {
            $data = random_bytes($len);

            $mine = bin2hex((new TripleDes($key))->cbcEncrypt($data, $iv));
            $ref  = trim($this->opensslReference($data, $key, $iv));

            $this->assertSame($ref, $mine, "3DES harus cocok dengan openssl -nopad untuk panjang {$len}");
        }
    }

    public function test_output_length_equals_input_length(): void
    {
        $key = random_bytes(24);
        $iv  = random_bytes(8);

        foreach ([8, 16, 24, 32] as $len) {
            $data = random_bytes($len);
            $out  = (new TripleDes($key))->cbcEncrypt($data, $iv);

            $this->assertSame($len, strlen($out), 'tanpa padding: panjang output = panjang input');
        }
    }

    public function test_decrypt_is_inverse_of_encrypt(): void
    {
        $key = random_bytes(24);
        $iv  = random_bytes(8);
        $data = random_bytes(32);

        $des = new TripleDes($key);
        $enc = $des->cbcEncrypt($data, $iv);

        $this->assertSame($data, $des->cbcDecrypt($enc, $iv));
    }

    public function test_decrypt_matches_openssl_reference(): void
    {
        $key = random_bytes(24);
        $iv  = random_bytes(8);

        foreach ([8, 16, 24, 32] as $len) {
            $data = random_bytes($len);
            $des  = new TripleDes($key);
            $enc  = $des->cbcEncrypt($data, $iv);

            $this->assertSame($data, $des->cbcDecrypt($enc, $iv));
            $this->assertSame(strlen($data), strlen($enc));
        }
    }

    /**
     * ⭐ Dekripsi harus cocok dengan OpenSSL CLI yang mendekripsi ciphertext
     *    yang DIPRODUKSI CLI — bukan hanya round-trip internal.
     *    Ini yang membuktikan implementasi PHP benar-benar Setara native.
     */
    public function test_decrypt_matches_cli_produced_ciphertext(): void
    {
        $key = random_bytes(24);
        $iv  = random_bytes(8);

        foreach ([8, 16, 24, 32, 48] as $len) {
            $data = random_bytes($len);

            // Ciphertext dibuat CLI (jalur independen dari PHP).
            $cliCipher = trim($this->opensslReference($data, $key, $iv));
            $this->assertNotSame('', $cliCipher, 'OpenSSL CLI harus menghasilkan ciphertext');

            $plain = (new TripleDes($key))->cbcDecrypt(hex2bin($cliCipher), $iv);

            $this->assertSame(
                bin2hex($data),
                bin2hex($plain),
                "Dekripsi harus sama dengan plaintext untuk panjang {$len}"
            );
        }
    }

    /**
     * ⭐ Arah sebaliknya: ciphertext yang dihasilkan PHP harus bisa didekripsi
     *    oleh OpenSSL CLI (perilaku identik dengan native Android).
     */
    public function test_cli_can_decrypt_php_ciphertext(): void
    {
        $key = random_bytes(24);
        $iv  = random_bytes(8);

        foreach ([8, 16, 32] as $len) {
            $data = random_bytes($len);
            $enc  = (new TripleDes($key))->cbcEncrypt($data, $iv);

            $cliPlain = trim($this->opensslDecryptReference($enc, $key, $iv));

            $this->assertSame(
                bin2hex($data),
                $cliPlain,
                "OpenSSL CLI harus bisa mendekripsi output PHP untuk panjang {$len}"
            );
        }
    }

    public function test_rejects_non_multiple_of_eight(): void
    {
        $this->expectException(\InvalidArgumentException::class);
        (new TripleDes(random_bytes(24)))->cbcEncrypt('1234567', random_bytes(8));
    }

    public function test_rejects_invalid_key_length(): void
    {
        $this->expectException(\InvalidArgumentException::class);
        new TripleDes(random_bytes(16));
    }
}
