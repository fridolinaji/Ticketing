# Ringkasan Cepat — Deploy ke Server Lokal Klien

> Detail lengkap: `docs/Panduan-Setup-Server.md` (server) & `docs/Panduan-Setup-Tablet.md` (tablet)

---

## TL;DR — 6 Perintah

```bash
# 0. Copy paket ke server, lalu:
sudo bash scripts/01-check-server.sh      # cek prasyarat (exit 0 = siap)
sudo -u postgres bash scripts/02-setup-database.sh   # DB + user + migrate
sudo bash scripts/03-setup-app.sh         # install app (composer + .env + optimize)
sudo bash scripts/04-setup-tls.sh         # CA + certificate (self-signed)
sudo bash scripts/05-setup-webserver.sh   # nginx/Apache + systemd
sudo bash scripts/07-license-activate.sh  # ⭐ redeem kode lisensi dari vendor
sudo bash scripts/06-verify-deployment.sh # verifikasi end-to-end (exit 0 = sukses)
```

Semua skrip **idempotent** — aman dijalankan ulang.

> ⭐ **Langkah 7 (lisensi) WAJIB.** Tanpa redeem kode dari vendor, **top-up &
> transaksi ditolak (403)** — read/laporan tetap jalan. Ini proteksi pembayaran.

---

## Isi Paket

| Folder | Isi |
|:--|:--|
| `server/backend/` | Source Laravel 13 (tanpa `vendor/`, tanpa `.env`) |
| `server/crypto-service/` | Crypto service (library surface) |
| `apk/` | `loket-release.apk`, `gate-release.apk` (HTTPS only, signed) |
| `tls/nginx/`, `tls/apache/` | Template vhost HTTPS + parameter server IP |
| `scripts/` | 7 skrip (00 build paket, 01–06 install server) |
| `docs/` | Panduan server, panduan tablet, checklist distribusi CA |
| `SHA256SUMS` | Checksum semua file (verifikasi integritas) |

---

## 3 Hal yang Paling Sering Gagal

| # | Gejala | Penyebab | Solusi |
|:-:|:--|:--|:--|
| 1 | Tablet: "tidak bisa menghubungi server" | **CA belum terinstall/aktif** di tablet | Panduan tablet §2 — wajib install `ticketing-ca.crt` **dan** aktifkan di "Trusted credentials → User" |
| 2 | Tablet: "tidak bisa menghubungi server" | **IP server berubah** (DHCP) | Reserve IP di router. Ini penyebab nomor 1 di pilot. |
| 3 | Server: app HALT "ProductionGuard" | `INTERNAL_SERVICE_TOKEN` kosong / `APP_DEBUG=true` | Isi `.env` → `php artisan optimize:clear && php artisan config:cache` |
| 4 | Top-up ditolak "Lisensi belum diaktivasi" | Kode lisensi belum di-redeem | `sudo bash scripts/07-license-activate.sh --code='LIC1...'` |

> ⭐ **Poin #1 paling penting.** Tablet yang sudah install CA pun masih gagal kalau CA-nya belum **diaktifkan** di tab "Trusted credentials → User" (Android 7+). Gejalanya identik dengan server mati — tapi server-nya sehat.

---

## Konsep Penting

**Self-signed ≠ langsung bisa dipakai.**
Android 7+ tidak percaya CA user-installed. Solusinya dua lapis:
1. Tablet meng-install CA klien sebagai "CA certificate" (Settings → Security).
2. APK release melakukan opt-in lewat `network_security_config`
   (`<certificates src="user" />`) — **cleartext HTTP tetap dimatikan**.

Tanpa lapis #2, koneksi HTTPS ke server lokal akan gagal dengan SSL error
walau CA sudah terinstall di tablet.

---

## Setelah Deploy — Checklist Ringkas

- [ ] `01-check-server.sh` → exit 0
- [ ] `07-license-activate.sh` → lisensi aktif (kode dari vendor)
- [ ] `06-verify-deployment.sh` → exit 0
- [ ] CA terinstall **dan aktif** di semua tablet
- [ ] APK release terinstall (package ID **tanpa** `.debug`)
- [ ] Pairing device berhasil dari admin panel
- [ ] Scan QR tiket valid → "LANGSUNG MASUK"
- [ ] Scan QR tiket sama 2x → "SUDAH DIPAKAI"
- [ ] Top-up di Loket → saldo bertambah
- [ ] IP server sudah di-reserve (statis) di router
- [ ] Backup DB terjadwal

---

## Kalau Server-nya Belum Ready

| Item | Minimal | Recommended |
|:--|:--|:--|
| OS | Ubuntu 20.04 / Debian 11 | Ubuntu 22.04 / Debian 12 |
| CPU | 2 vCPU | 4 vCPU |
| RAM | 2 GB | 4 GB |
| Disk | 20 GB | 40 GB+ |
| PHP | 8.2 | 8.3 |
| PostgreSQL | 13 | 15+ |

Server lokal **tidak butuh domain publik, tidak butuh port forwarding, tidak butuh internet** (kecuali saat `composer install` — kalau offline, jalankan `composer install` di PC lalu copy folder `vendor/`).
