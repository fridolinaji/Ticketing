# `card-reader-vendor` — SATU-SATUNYA modul terikat vendor

> **Keputusan Aji (Sesi 54):** hardware reader **tidak diganti**, hanya
> software-nya yang dibangun ulang.

## Kenapa modul ini ada

Auth Crypto1 MIFARE dikerjakan **firmware reader** (bukti: `mifareAuth` di
`libnative-lib.so` cuma JNI wrapper ke method Java reader). Jadi:

| Yang | Pemilik |
|:--|:--|
| Auth Crypto1, transfer blok | **firmware reader** (hardware, tidak diganti) |
| Adapter SDK reader | ⭐ modul ini (vendor) |
| MAC/CRC value block, counter, state machine, alur | **kita** (`:shared`) |

## Aturan keras

1. ⛔ **Kelas vendor tidak boleh di-import di luar modul ini.**
2. ✅ Semua modul bicara ke `id.mdd.ticketing.shared.card.CardReader` (interface kita).
3. ✅ Bila lisensi/SDK berubah → **hanya modul ini** yang diganti.

## Yang dibutuhkan dari klien

| # | Kebutuhan | Status |
|:-:|:--|:--|
| 1 | **Izin lisensi** penggunaan SDK reader | ⬜ perlu dikonfirmasi ke pemasok |
| 2 | **File SDK** (jar/aar + `.so` reader) | ⬜ belum diterima |
| 3 | Nama API reader (auth/read/write) | ⬜ diambil dari DEX (`readerLib`) |

## Memasang SDK (saat diterima)

Tambahkan dependency di `build.gradle.kts` modul ini, lalu implementasikan
`VendorReaderBridge` **secara langsung** (tanpa reflection) dan hapus
implementasi reflection.

> Saat ini modul **sengaja dikompilasi tanpa SDK** — implementasinya memakai
> reflection supaya build tetap hijau di environment yang belum menerima SDK.
