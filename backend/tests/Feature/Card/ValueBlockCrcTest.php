<?php

namespace Tests\Feature\Card;

use App\Services\Card\ValueBlockCrc;
use Tests\TestCase;

/**
 * ⭐ Validasi CRC-32 value block kartu terhadapvektor acuan.
 *
 * Vektor dihasilkan dari zlib (libc yang sama dipakai native Android
 * `libmdd-lib.so`), dan vektor pertama diambil langsung dari oracle native
 * lewat emulasi Unicorn (fungsi `mddTicketingGenerateCrc`).
 */
class ValueBlockCrcTest extends TestCase
{
    /**
     * Vektor acuan: [data hex, seed, crc expected].
     *
     * @return list<array{0:string,1:int,2:int}>
     */
    public static function vectors(): array
    {
        return [
            // ⭐ ORACLE NATIVE: mddTicketingGenerateCrc -> crc32(0, 0xFF x 12)
            ['ffffffffffffffffffffffff', 0, 0xBB99FF8A],

            ['6dcfaca4', 0, 2717037995],
            ['6003ba7ddfb6831272deceea3eee685e', 3, 845615853],
            ['02036dcaf85062467f79c93a542968e6', 3, 1272761532],
            ['01d53d5fa294d87cc7c73eed', 1, 3835688745],
            ['c5cd76fa791e0523', 256, 1555636670],
            ['0f5f0c7b', 255, 2879408014],
            ['69ba1ccb9bc0dc3f', 0, 2757179638],
            ['9c03142539c428d80136d6f17ca323b2', 0, 2381305480],
            ['88126832ef73b647', 0, 2826432602],
            ['67fb7c812bd08ab6e636b9fcb020aa03', 2, 4271681673],
            ['1d0f4d951de3c734', 0, 1915514415],
            ['c1c7a9737b4ad25671b5fcca9647b4a3', 3, 734260751],
        ];
    }

    public function test_seeded_crc32_matches_reference_vectors(): void
    {
        foreach (self::vectors() as [$hex, $seed, $expected]) {
            $actual = ValueBlockCrc::crc32Seeded(hex2bin($hex), $seed);

            $this->assertSame(
                $expected,
                $actual,
                "crc32Seeded({$hex}, {$seed}) harus = {$expected}"
            );
        }
    }

    public function test_seed_zero_matches_builtin_php_crc32(): void
    {
        // zlib: crc32(0, data) identik dengan crc32(data) bawaan PHP
        for ($i = 0; $i < 20; $i++) {
            $data = random_bytes(random_int(1, 32));

            $this->assertSame(
                crc32($data),
                ValueBlockCrc::crc32Seeded($data, 0),
                'seed 0 harus sama dengan crc32() bawaan PHP'
            );
        }
    }

    public function test_seed_uses_counter_from_value_block(): void
    {
        // counter 0x05 -> seed 5 ; counter 0xFF -> seed 0 ; blok lain -> 0
        $block = str_repeat("\x00", 16);

        $withCounter = substr_replace($block, "\x05", 8, 1);
        $this->assertSame(5, ValueBlockCrc::seedFor($withCounter));

        $withFF = substr_replace($block, "\xFF", 8, 1);
        $this->assertSame(0, ValueBlockCrc::seedFor($withFF));

        $this->assertSame(0, ValueBlockCrc::seedFor($withCounter, 13));
    }

    public function test_mac_covers_twelve_bytes_and_is_four_bytes(): void
    {
        $block = str_repeat("\x00", 16);

        $mac = ValueBlockCrc::mac($block);

        $this->assertSame(4, strlen($mac), 'MAC harus 4 byte');

        // MAC harus sama dengan crc32Seeded(vb[0..11], seed)
        $expected = ValueBlockCrc::crc32Seeded(substr($block, 0, 12), 0);
        $this->assertSame(pack('V', $expected), $mac);
    }

    public function test_mac_changes_when_covered_bytes_change(): void
    {
        $block = str_repeat("\x00", 16);
        $macA = ValueBlockCrc::mac($block);

        // ubah byte di dalam area tercakup [0..11]
        $block2 = substr_replace($block, "\x01", 3, 1);
        $macB = ValueBlockCrc::mac($block2);

        $this->assertNotSame($macA, $macB, 'MAC harus berubah bila data tercakup berubah');
    }

    public function test_with_mac_keeps_sixteen_bytes_and_verifies(): void
    {
        $block = random_bytes(16);

        $signed = ValueBlockCrc::withMac($block);

        $this->assertSame(16, strlen($signed), 'value block hasil harus tetap 16 byte');
        $this->assertSame(substr($block, 0, 12), substr($signed, 0, 12), '12 byte data tak boleh berubah');
        $this->assertTrue(ValueBlockCrc::verify($signed), 'MAC hasil harus valid');
    }

    public function test_verify_rejects_tampered_block(): void
    {
        $block = random_bytes(16);
        $signed = ValueBlockCrc::withMac($block);

        // rusak 1 byte di area tercakup -> MAC tidak cocok
        $tampered = substr_replace($signed, chr((ord($signed[5]) ^ 0xFF)), 5, 1);
        $this->assertFalse(ValueBlockCrc::verify($tampered), 'MAC harus gagal bila data dirusak');

        // rusak counter tanpa perbarui MAC -> harus gagal (counter jadi seed)
        $tampered2 = substr_replace($signed, chr((ord($signed[8]) + 1) & 0xFF), 8, 1);
        $this->assertFalse(ValueBlockCrc::verify($tampered2), 'MAC harus gagal bila counter berubah');
    }

    public function test_mac_is_little_endian_crc(): void
    {
        $block = str_repeat("\x00", 16);
        $mac = ValueBlockCrc::mac($block);
        $crc = ValueBlockCrc::crc32Seeded(substr($block, 0, 12), 0);

        $this->assertSame(
            chr($crc & 0xFF).chr(($crc >> 8) & 0xFF).chr(($crc >> 16) & 0xFF).chr(($crc >> 24) & 0xFF),
            $mac,
            'MAC harus little-endian dari crc32'
        );
    }
}
