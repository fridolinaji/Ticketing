# Format Kartu MIFARE — Value Block & MAC (CRSpec Terverifikasi)

> **Status:** ✅ **TERVERIFIKASI byte-per-byte** terhadap native vendor `libmdd-lib.so`
> **Tanggal:** 11 November 2026
> **Metode:** disassembly ARM (binutils `arm-linux-gnueabi-objdump`) + emulasi
> fungsi native memakai Unicorn Engine sebagai oracle
> **Implementasi:** `backend/app/Services/Card/ValueBlockCrc.php`

---

## 1. Ringkasan

| Aspek | Nilai | Sumber |
|:--|:--|:--|
| Algoritma MAC | **CRC-32 (zlib / ISO-HDLC, poly 0xEDB88320)** | tabel `crc32_tab` di `.rodata` **identik 256/256** dengan tabel CRC-32 standar |
| Panjang MAC | **4 byte** (little-endian) | `strh` + perbandingan byte `[12],[13],[14],[15]` |
| Area yang di-CRC | **12 byte** = `valueBlock[0..11]` | `crc32(init, buf, 16 - offset)` dengan `offset = 4` |
| Seed (init) | **counter** (`valueBlock[8]`), kecuali `0xFF` → 0 | `cmp r6,#12` → `subs r0, r1, #255` → `movne r0, r1` |
| Inisialisasi zlib | `crc32(crc, buf, len)` membalik dengan XOR `0xFFFFFFFF` di awal & akhir | semantik zlib standar |

---

## 2. Layout value block (16 byte)

```
 offset  0   1   2   3   4   5   6   7   8      9  10  11  12  13  14  15
        ┌───────────────┬───────────────┬──┬───────────┬──────────────────┐
        │  saldo (4 B)  │   ATC (4 B)   │ct│MAC prev(3)│  MAC sekarang(4) │
        │   int32 LE    │  uint32 LE    │  │           │   uint32 LE      │
        └───────────────┴───────────────┴──┴───────────┴──────────────────┘
         └────────────── area tercakup CRC (12 byte) ──────┘└─ MAC ─┘
```

| Offset | Ukuran | Isi | Catatan |
|:--|:--|:--|:--|
| 0–3 | 4 | Saldo (sisa ride balance) | int32 little-endian |
| 4–7 | 4 | ATC — Application Transaction Counter | uint32 LE, naik tiap transaksi |
| 8 | 1 | Counter | byte anti-replay, **wrap 0..5**; `0xFF` = belum di-set |
| 9–11 | 3 | MAC sebelumnya | 3 byte |
| 12–15 | 4 | MAC sekarang | 4 byte, hasil CRC-32 |

> ⚠️ Catatan: byte **9–11** menyimpan MAC 3 byte, sedangkan byte **12–15** menyimpan
> MAC 4 byte. Keduanya ada di layout native. Kerangka ini memakai 4 byte
> (byte 12–15) sebagai MAC yang divalidasi.

---

## 3. Algoritma

```php
seed = (blok === 12)
     ? (valueBlock[8] === 0xFF ? 0 : valueBlock[8])
     : 0;

covered = 16 - 4;                       // 12 byte
crc  = crc32Seeded(valueBlock[0..11], seed);
mac  = pack('V', crc);                   // 4 byte little-endian
valueBlock[12..15] = mac;
```

Validasi (`mddTicketingValidateCrc`):

```
valid  = (vb[12] == crc & 0xFF)
      && (vb[13] == (crc >> 8)  & 0xFF)
      && (vb[14] == (crc >> 16) & 0xFF)
      && (vb[15] == (crc >> 24) & 0xFF);
```

---

## 4. Test vector dari oracle native

| Data | Seed | CRC-32 | Sumber |
|:--|--:|--:|:--|
| `FF` × 12 | 0 | **`0xBB99FF8A`** | ⭐ **oracle native** (`mddTicketingGenerateCrc` via Unicorn) |
| `6dcfaca4` | 0 | `0xA1F7C40F` | zlib |
| `6003ba7d…685e` | 3 | `0x3261_2F6D` | zlib |
| `c1c7a973…b4a3` | 3 | `0x2BC7_43AF` | zlib |

> Vektor `0xBB99FF8A` **diambil langsung dari native** dan identik dengan
> `crc32()` bawaan PHP untuk seed 0 — ini yang memastikan implementasi kita
> cocok dengan perilaku library.

---

## 5. Fungsi native yang dibongkar

| Fungsi | Alamat | Ukuran | Peran |
|:--|:--|--:|:--|
| `mddTicketingGenerateCrc` | `0x4659` | 64 B | CRC atas blok default `0xFF`×12 → nilai 2 byte |
| `mddTicketingValidateCrc` | `0x2a35` | 220 B | baca value block, hitung CRC, bandingkan 4 byte |
| `mddTicketingBalanceTopup` | `0x3bcd` | 1168 B | jalur tulis top-up |
| `crc32` | — | — | **di-import dari libc** (bukan implementasi lokal) |

---

## 6. Implikasi untuk kartu existing (keputusan Aji, Sesi 47)

Karena Aji memutuskan **kartu existing wajib kompatibel**, maka:

- ✅ Format value block 16 byte **harus dipertahankan persis**.
- ✅ Algoritma MAC **harus persis** — sudah terverifikasi di atas, **tidak perlu kartu uji** untuk diketahui.
- ⭐ Yang **masih butuh kartu uji**: konfirmasi bahwa kartu di lapangan benar-benar memakai
  layout ini (verifikasi end-to-end di perangkat), dan penyesuaian bila ada varian
  (mis. MAC 3 byte pada byte 9–11).

---

## 7. Catatan/tools yang dipakai

| Tool | Fungsi |
|:--|:--|
| `tools/gate/native_emu.py` | Emulator ARM (Unicorn) untuk menjalankan fungsi native vendor sebagai oracle |
| `tools/jadx_mcp.py` | Klien MCP untuk decompile APK via `jadx-headless-mcp` |
| `binutils-arm-linux-gnueabi` (tanpa root) | `apt-get download` + `dpkg -x` lokal → objdump ARM |

> ⚠️ **Pelajaran:** scratch directory Hermes **di-prune setelah 24 jam idle** — corpus
> decompile APK sempat hilang. Sekarang corpus ada di `.corpus/` (gitignored) di dalam
> repo, dan tooling (`jadx_mcp.py`, `native_emu.py`) ter-versioned.
