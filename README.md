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

## Status Operasional (14 Des 2026)

✅ **Kartu `54082C39` terpersona native, terdaftar di server, dan dipakai top-up via LOKET**
— saldo fisik == saldo server (selisih 0). Lihat
`docs/superpowers/plans/2026-12-14-aktivasi-kartu-stock-vendor-tool.md`.

Empat akar masalah yang ditemukan & diperbaiki saat aktivasi:

| Akar | Gejala | Fix |
|:--|:--|:--|
| Payload venue ter-*forge* | write persona ditolak `0x5001` | taruh payload **MENTAH** di `files/vendor_dr_forged.hex` ⇒ forge dilewati |
| Param ke-4 `mddTicketingSetPerso` | expiry tertulis `31536000` ⇒ terbaca `1971-01-01` | param ke-4 = expiry **ABSOLUT** (`cSessionId + delta`) |
| Keyboard virtual | tap grid nominal mendarat di tombol 's' ⇒ `card_number` salah | `ime disable` sebelum tap |
| **Bug produksi** param expiry | jalur produksi kirim **delta** ⇒ kartu persona baru terkunci expiry 1971 ⇒ `0x100f` saat top-up | `NativePersonaParams.hostCardExpirity()` (epoch absolut + guard overflow int32) |

Bukti param ke-4 = **absolut**: (1) empiris — delta `31536000` → terbaca `1971-01-01`,
`cSessionId+delta` → terbaca `2027-12-14`; (2) kontrak vendor `MifareTicketingV2:548` —
`hostCardExpirity = cSessionId + delta` dihitung di **Java** lalu diteruskan apa adanya.

Catatan teknis: MAC value block = CRC-32 LE **seed = byte counter**; blok `B57/B58` &
`B61/B62` adalah log transaksi MDD (geser 4 blok per top-up).

**Profil persona dikirim saat registrasi:** app kini mengirim `reg_db`/`card_type`/
`card_expirity` (read-back native `mddTicketingGetRegDbJNI`) ⇒ proteksi expiry di server
(`TopupService::assertUsable`) aktif **otomatis**, tanpa postreconcile manual.

### Tooling

| Script | Fungsi |
|:--|:--|
| `device-apps/tools/reconnect-adb-tcp.sh` | pulihkan ADB-over-TCP (Android 7.1 re-enumerate `adbd`) |
| `device-apps/tools/deploy_loket_tablet.sh` | install APK LOKET ke tablet + verifikasi |
| `device-apps/tools/verify_persona_ondevice.sh` | verifikasi read-back persona di perangkat |
| `device-apps/tools/capture_card_dump.py` | capture dump 64 blok dari tablet (streaming) |
| `device-apps/tools/run_activation_54082C39.sh` | orkestrasi re-persona + dump |
| `device-apps/tools/adb_tcp_hold.py` | diagnosis handshake ADB-over-TCP |

> ⚠️ **Micro-USB harus dicabut** saat reader dipakai: nancok ⇒ tablet masuk gadget mode
> ⇒ USB host mati ⇒ reader DECARD tidak pernah enumerate (ADB TCP tetap hidup).

## Build

```bash
# Server
cd backend && composer install && php artisan migrate

# Device (butuh Android SDK + NDK)
cd device-apps && ./gradlew :loket:assembleDebug :gate:assembleDebug
```

> Gradle wrapper tidak ikut di repo ⇒ pakai instalasi lokal:
> `export PATH="/home/hype_amd/gradle-8.13/bin:$PATH"` lalu `gradle :loket:assembleDebug`.

## Test

```bash
cd backend && php artisan test          # server
cd device-apps && ./gradlew test        # device (unit test)
```

## Dokumentasi

Source of truth project: `D:\Obsidian-Hermes\Projects\Ticketing Wahana\`
(`Index.md`, `Project-Map.md`, `Discussion-Log.md`, spec & plan per fase).
