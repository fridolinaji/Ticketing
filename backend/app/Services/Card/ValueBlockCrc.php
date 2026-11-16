<?php

namespace App\Services\Card;

/**
 * ⭐ CRC-32 (zlib / ISO-HDLC) untuk value block kartu MIFARE.
 *
 * ─────────────────────────────────────────────────────────────────────────
 * SUMBER: implementasi vendor `libmdd-lib.so` (fungsi `mddTicketingGenerateCrc`
 * dan `mddTicketingValidateCrc`), dibongkar via disassembly ARM + emulasi
 * Unicorn (oracle byte-per-byte, bukan asumsi).
 *
 * ─────────────────────────────────────────────────────────────────────────
 * BENTUK VALUE BLOCK (16 byte) — terverifikasi dari kode native:
 *
 *   [0..3]   saldo     int32  little-endian
 *   [4..7]   ATC       uint32 little-endian  (Application Transaction Counter)
 *   [8]      counter   1 byte                 (anti-replay, wrap 0..5)
 *   [9..11]  MAC       3 byte  (MAC sebelumnya)
 *   [12..15] MAC       4 byte  (MAC sekarang, little-endian)
 *
 * ─────────────────────────────────────────────────────────────────────────
 * ALGORITMA MAC:
 *
 *   init = (blok == 12) ? (counter == 0xFF ? 0 : counter) : 0
 *   crc  = crc32(init, valueBlock[0 .. (16 - offset) - 1])
 *   MAC  = 4 byte crc little-endian  -> ditulis di valueBlock[12..15]
 *
 *   `offset` = ukuran field MAC (4). Dengan offset 4, CRC mencakup 12 byte
 *   [0..11] — yaitu saldo + ATC + counter + MAC sebelumnya, TANPA
 *   menyertakan MAC itu sendiri.
 *
 * ⚠️ PENTING — init:
 *   zlib `crc32(crc, buf, len)` membalik nilai awal dengan XOR 0xFFFFFFFF
 *   sebelum dan sesudah proses. Native memanggil `crc32(0, buf, 12)`,
 *   sehingga hasil identik dengan `crc32($data)` bawaan PHP.
 *   Untuk seed selain 0 (counter), semantik yang sama HARUS dipakai.
 *
 * TEST VECTOR dari native (oracle):
 *   crc32(0, 0xFF x 12) = 0xBB99FF8A   -> sama dengan crc32() bawaan PHP
 */
final class ValueBlockCrc
{
    /** Ukuran value block MIFARE. */
    public const BLOCK_SIZE = 16;

    /** Offset field MAC (4 byte) di dalam value block. */
    public const MAC_OFFSET = 4;

    /** Indeks blok value block utama di MIFARE Classic. */
    public const MAIN_VALUE_BLOCK = 12;

    /** @var list<int>|null */
    private static ?array $table = null;

    /**
     * CRC-32 zlib dengan seed (semantik zlib: XOR 0xFFFFFFFF di awal & akhir).
     */
    public static function crc32Seeded(string $data, int $seed = 0): int
    {
        if ($data === '') {
            return $seed & 0xFFFFFFFF;
        }

        $crc = ($seed ^ 0xFFFFFFFF) & 0xFFFFFFFF;
        $table = self::table();

        $len = strlen($data);
        for ($i = 0; $i < $len; $i++) {
            $crc = $table[($crc ^ ord($data[$i])) & 0xFF] ^ ($crc >> 8);
        }

        return ($crc ^ 0xFFFFFFFF) & 0xFFFFFFFF;
    }

    /**
     * Hitung seed CRC untuk sebuah value block.
     *
     * Aturan native: hanya untuk blok 12 (value block utama) counter dipakai
     * sebagai seed; counter 0xFF dianggap "belum di-set" -> seed 0.
     */
    public static function seedFor(string $valueBlock, int $blockIndex = self::MAIN_VALUE_BLOCK): int
    {
        if (strlen($valueBlock) < self::BLOCK_SIZE) {
            throw new \InvalidArgumentException('Value block harus 16 byte.');
        }

        if ($blockIndex !== self::MAIN_VALUE_BLOCK) {
            return 0;
        }

        $counter = ord($valueBlock[8]);

        return $counter === 0xFF ? 0 : $counter;
    }

    /**
     * Hitung MAC (4 byte little-endian) untuk sebuah value block.
     *
     * @param  string $valueBlock 16 byte
     * @return string 4 byte MAC
     */
    public static function mac(string $valueBlock, int $blockIndex = self::MAIN_VALUE_BLOCK): string
    {
        if (strlen($valueBlock) !== self::BLOCK_SIZE) {
            throw new \InvalidArgumentException('Value block harus 16 byte.');
        }

        $seed = self::seedFor($valueBlock, $blockIndex);
        $covered = self::BLOCK_SIZE - self::MAC_OFFSET;   // 12 byte
        $crc = self::crc32Seeded(substr($valueBlock, 0, $covered), $seed);

        return pack('V', $crc);
    }

    /**
     * Tulis MAC ke dalam value block (mengembalikan salinan baru, 16 byte).
     */
    public static function withMac(string $valueBlock, int $blockIndex = self::MAIN_VALUE_BLOCK): string
    {
        if (strlen($valueBlock) !== self::BLOCK_SIZE) {
            throw new \InvalidArgumentException('Value block harus 16 byte.');
        }

        $mac = self::mac($valueBlock, $blockIndex);

        // 12 byte data + 4 byte MAC = 16 byte
        return substr($valueBlock, 0, self::BLOCK_SIZE - 4).$mac;
    }

    /**
     * Validasi MAC sebuah value block (meniru `mddTicketingValidateCrc`).
     */
    public static function verify(string $valueBlock, int $blockIndex = self::MAIN_VALUE_BLOCK): bool
    {
        if (strlen($valueBlock) !== self::BLOCK_SIZE) {
            return false;
        }

        $expected = self::mac($valueBlock, $blockIndex);
        $stored = substr($valueBlock, 12, 4);

        return hash_equals($expected, $stored);
    }

    /**
     * @return list<int>
     */
    private static function table(): array
    {
        if (self::$table !== null) {
            return self::$table;
        }

        $table = [];
        for ($i = 0; $i < 256; $i++) {
            $c = $i;
            for ($k = 0; $k < 8; $k++) {
                $c = ($c & 1) ? (0xEDB88320 ^ ($c >> 1)) : ($c >> 1);
            }
            $table[$i] = $c & 0xFFFFFFFF;
        }

        return self::$table = $table;
    }
}
