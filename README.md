# Ticketing Wahana

Sistem ticketing untuk wahana & taman bermain — rebuild dari nol atas sistem existing.
Monorepo: server ticketing, aplikasi loket, aplikasi gerbang (gate), dan
service kripto kartu.

## Paket

| Path | Isi |
|:--|:--|
| `backend/` | **Server ticketing** — Laravel 13 + PHP 8.2 + PostgreSQL. API + admin panel web (web-only untuk operator) |
| `crypto-service/` | Service kripto terpisah — permukaan `library/v1/*`, satu-satunya pemegang master key kartu (MK/MC/WK) |
| `device-apps/loket/` | **APK Loket** — Android/Kotlin. Registrasi kartu, top-up saldo, scan QR tiket |
| `device-apps/gate/` | **APK Gate** — Android/Kotlin. Validasi tiket, potong saldo kartu, buka palang |
| `device-apps/shared/` | Kode bersama gate & loket (kripto kartu, value block, sesi perangkat) |
| `device-apps/bridge/` | Bridge service native ↔ server (top-up / deduct) |
| `device-apps/card-reader-vendor/` | Adapter reader kartu (USB DECARD + NFC) & stub JNI vendor |
| `tools/` | Tool RE & verifikasi: card engine, oracle native, decompile korpus, cek parity kunci |
| `docs/` | Spec, kontrak API/perangkat, format kartu, rencana implementasi |
| `deploy/` | Artefak & skrip deployment |

## Alur utama

```
Kasir/loket → beli tiket & top-up saldo kartu
             → pengunjung tap kartu di gate wahana
             → saldo terpotong, palang buka
             → gate exit: sisa saldo di-reset 0
```

Kartu RF-ID menjadi tiket: kartu disewa (biaya sewa + deposit) dan **state saldo
ada di kartu**, bukan hanya di server.

## Stack

- **Server:** Laravel 13 · PHP 8.2+ · PostgreSQL · Tailwind + Alpine.js
- **Device:** Android native (Kotlin) · minSdk 21 (Android 5+) · `armeabi-v7a`
- **Waktu:** Asia/Jakarta (WIB) end-to-end — app layer **dan** DB layer
- **Kriptografi kartu:** 3DES + AES-CBC/PKCS5, value block MIFARE, parity
  PHP↔Kotlin dikunci otomatis oleh generator vektor + golden vector

## Aturan Handling Secret

> **Kredensial & material kunci TIDAK pernah ada di repo ini.**
> Master key kartu, shared key perangkat, private key penanda tangan APK,
> dan kredensial database berada di luar version control (mode 600).
> Lihat `backend/.env.example` untuk daftar variabel yang perlu diisi.

Repo ini memuat material proprietary vendor MDD (korpus decompile + `.so`
reader) **hanya sebagai ground truth** pengembangan — bukan untuk distribusi.

## Build

```bash
# Server
cd backend && composer install && php artisan migrate

# Device (butuh Android SDK + NDK)
cd device-apps && ./gradlew :loket:assembleDebug :gate:assembleDebug
```

## Test

```bash
cd backend && php artisan test          # server
cd device-apps && ./gradlew test        # device (unit test)
```

## Dokumentasi

Source of truth project: `D:\Obsidian-Hermes\Projects\Ticketing Wahana\`
(`Index.md`, `Project-Map.md`, `Discussion-Log.md`, spec & plan per fase).
