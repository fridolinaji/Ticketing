# Panduan Setup Server Lokal Klien — Ticketing Wahana

> **Paket:** `deploy/` · **Target:** server lokal di lokasi klien (bukan public server)
> **Stack:** Laravel 13 (PHP 8.2+) · PostgreSQL · nginx/Apache + PHP-FPM · systemd
> **Zona waktu:** Asia/Jakarta (WIB)

---

## 0. Gambaran Besar

```
┌─────────────────────────────┐        ┌──────────────────────────────────┐
│  TABLET LOKET / GATE        │        │  SERVER LOKAL KLIEN              │
│  (WiFi onsite, IP tetap)    │        │  (IP mis. 192.168.1.10)          │
│                             │        │                                  │
│  • APK release (HTTPS only) │◄──────►│  nginx :443  ──► PHP-FPM        │
│  • CA internal terinstall   │  HTTPS │                    │             │
│  • reader USB + PWA scan QR │        │              PostgreSQL :5432     │
│                             │        │                    │             │
│                             │        │              crypto-service :8090 │
└─────────────────────────────┘        └──────────────────────────────────┘
```

**Kenapa server lokal, bukan public server:**
- Data tiket & saldo kartu tidak keluar dari jaringan onsite.
- Tidak butuh domain publik, tidak butuh port forwarding.
- Scan QR & validasi tetap jalan saat internet onsite mati (server lokal hidup).
- Biaya hosting recurring = 0 (klien punya server sendiri).

---

## 1. Yang Perlu Disiapkan Dulu

| # | Kebutuhan | Keterangan |
|:-:|:--|:--|
| 1 | **Server Linux** | Ubuntu 22.04 / Debian 12 recommended. Min. 2 vCPU, 4 GB RAM, 20 GB disk. |
| 2 | **IP statis** | Tablet harus punya **IP server yang tidak berubah** saat tablet me-reconnect. Kalau DHCP → reserve IP di router. |
| 3 | **Tablet** | Gate + Loket, Android 7+ (API 24), WiFi ke **LAN yang sama** dengan server. |
| 4 | **Akses root** | Untuk install PHP/PostgreSQL/nginx + setup systemd. |

> ⭐ **Poin paling penting:** IP server **wajib statis**. Kalau IP berubah, tablet tidak bisa connect (persis seperti yang terjadi di pilot: `192.168.1.24` → `192.168.0.111`).

---

## 2. Copy Paket ke Server

Dari PC development:

```bash
# Asumsikan paket sudah di-zip: deploy-ticketing-wahana-<tanggal>.tar.gz
scp deploy-ticketing-wahana-*.tar.gz user@IP_SERVER:/tmp/
```

Di server:

```bash
sudo mkdir -p /opt/ticketing-packages
sudo tar -xzf /tmp/deploy-ticketing-wahana-*.tar.gz -C /opt/ticketing-packages
cd /opt/ticketing-packages
ls -la
```

Struktur paket:

```
deploy-ticketing-wahana/
├── README.md
├── server/          ← source Laravel + crypto-service (tanpa vendor/)
├── apk/             ← APK release Loket & Gate
├── tls/             ← template nginx/Apache + panduan CA
├── scripts/         ← 6 skrip instalasi (urutan 01 → 06)
└── docs/            ← panduan ini + panduan tablet
```

---

## 3. Instalasi (6 Langkah)

### Langkah 1 — Cek Prasyarat

```bash
sudo bash scripts/01-check-server.sh
```

Script mengecek: OS, PHP ≥ 8.2 + extension wajib (`pdo_pgsql`, `mbstring`, `openssl`, `curl`, `xml`, `dom`, `zip`, `bcmath`, `gd`, `intl`), Composer, PostgreSQL, nginx/Apache, PHP-FPM, openssl, resource.

**Kalau ada yang ❌**, install dulu. Untuk Ubuntu/Debian:

```bash
sudo apt update && sudo apt install -y \
  nginx postgresql postgresql-contrib \
  php8.3-fpm php8.3-cli php8.3-pgsql php8.3-mbstring php8.3-xml \
  php8.3-curl php8.3-zip php8.3-bcmath php8.3-gd php8.3-intl \
  unzip git rsync curl

# Composer
curl -sS https://getcomposer.org/installer | sudo php -- --install-dir=/usr/local/bin --filename=composer

# PostgreSQL
sudo systemctl enable --now postgresql
```

> **Distro RPM (Rocky/Alma)?** Ganti `apt` → `dnf`, `php8.3` → `php83-php`, paket PostgreSQL → `postgresql-server`. Sisanya sama.

### Langkah 2 — Setup Database

```bash
sudo -u postgres bash scripts/02-setup-database.sh
```

Membuat role + database PostgreSQL, lalu jalankan migration. Password di-generate otomatis dan disimpan di `deploy/.deploy-credentials.env` (mode 600).

> ⭐ **Script ini idempotent** — aman dijalankan ulang. Database yang sudah ada **tidak dihapus**.

### Langkah 3 — Setup Aplikasi

```bash
sudo bash scripts/03-setup-app.sh
```

Yang dilakukan:
1. Copy source → `/var/www/ticketing-wahana/backend` (backup dulu kalau ada)
2. Set permission (`www-data`), storage writable
3. `composer install --no-dev` (butuh internet; kalau server offline, jalankan di PC lalu copy `vendor/`)
4. Generate `.env` dari `.env.example`, isi DB + `APP_KEY` + token
5. `artisan migrate` + seed data referensi
6. `config:cache`, `route:cache`, `view:cache`

> ⚠️ **Production guard.** Aplikasi HALT dengan pesan jelas kalau `APP_ENV=production` tapi `INTERNAL_SERVICE_TOKEN` kosong, `APP_DEBUG=true`, atau `SESSION_SECURE_COOKIE=false`. Ini **memsafety-kan** deploy, bukan error. Isi token-nya:
> ```bash
> openssl rand -hex 32
> ```

### Langkah 4 — Setup TLS

```bash
sudo bash scripts/04-setup-tls.sh
```

Membuat:
- `/etc/ssl/ticketing/ca.crt` — **CA publik** (diberi ke tablet)
- `/etc/ssl/ticketing/ca.key` — private key CA (**jangan keluar dari server**)
- `/etc/ssl/ticketing/server.crt` — certificate server
- `/etc/ssl/ticketing/server.key` — private key server (mode 600)
- `/etc/ssl/ticketing/ticketing-ca.crt` — **salinan CA untuk didistro ke tablet**

**Kenapa CA, bukan self-signed langsung?**
Android 7+ (API 24) **tidak** mempercayai CA yang di-install user, kecuali app-nya opt-in lewat `network_security_config`. Kalau tablet diberi file `.crt` langsung, ia jadi "user CA" dan ditolak. Dengan CA terpisah, `ca.crt` tetap "user CA" — sama saja. Yang membedakan: **CA terpisah** = satu CA untuk semua tablet, dan server bisa meng-*rotate* certificate server tanpa ganti CA.

> ⭐ **WAJIB:** `subjectAltName` (SAN) memuat **IP server**. Browser & Android mengecek SAN, bukan CN. Script otomatis menuliskan `IP:<ip-server>,DNS:<hostname>,DNS:localhost,IP:127.0.0.1`.

**Verifikasi:**
```bash
openssl x509 -in /etc/ssl/ticketing/server.crt -noout -ext subjectAltName
# harus memuat: IP Address:192.168.1.10
```

### Langkah 5 — Setup Web Server

```bash
sudo bash scripts/05-setup-webserver.sh              # nginx (default)
# atau
sudo WEBSERVER=apache sudo bash scripts/05-setup-webserver.sh
```

Yang dilakukan:
- Pasang vhost HTTPS (self-signed CA internal), HTTP → redirect HTTPS
- `systemd` service: `ticketing-wahana-worker` (queue worker)
- `systemd` service: `ticketing-crypto` (crypto-service, port 8090)
- Cron rotasi log harian

### Langkah 6 — Aktivasi Lisensi (WAJIB)

```bash
sudo bash scripts/07-license-activate.sh --code='LIC1.xxxxx.yyyyy'
```

Kode aktivasi diterbitkan oleh **vendor (kami)** — dikirim via WhatsApp/email
bersama invoice. Alternatif: panel admin → `/admin/license` → **"Redeem kode"**.

> ⭐ **Tanpa lisensi aktif, top-up & transaksi DITOLAK (403).** Read & laporan
> tetap jalan. Ini proteksi pembayaran — sistem tidak bisa dipakai tanpa bayar.
>
> **Perpanjangan:** kami terbitkan kode baru → redeem lagi. Issue kode baru
> **sebelum** periode lama habis (kode lama tetap berlaku sampai `not_after`).

Detail: `docs/Panduan-Lisensi.md`.

### Langkah 7 — Verifikasi

```bash
sudo bash scripts/06-verify-deployment.sh
```

Outputnya harus **semua ✅**. Script ini read-only — tidak mengubah apa pun.

Yang diperiksa: service aktif, konfigurasi nginx valid, signature certificate cocok dengan CA, `/up` → 200, HTTP redirect ke HTTPS, HTTPS via **IP server** (SAN check — ini yang dipakai tablet!), API device → 401 (auth aktif), konfigurasi `.env` production, migration tak pending, timezone WIB.

---

## 4. Verifikasi Manual (kalau mau cek langsung)

```bash
# Health check
curl -i http://127.0.0.1/up

# HTTPS dengan CA internal
curl -i --cacert /etc/ssl/ticketing/ca.crt https://192.168.1.10/

# Dari tablet (via Chrome) — harus tanpa warning
# buka: https://192.168.1.10/
```

---

## 5. Operasional Sehari-hari

### Service

```bash
systemctl status ticketing-wahana-worker
systemctl status ticketing-crypto
systemctl restart ticketing-wahana-worker
journalctl -u ticketing-wahana-worker -f
```

### Log aplikasi

```bash
tail -f /var/www/ticketing-wahana/backend/storage/logs/laravel.log
tail -f /var/log/ticketing-wahana-worker.log
```

### Update aplikasi

```bash
# 1. Backup
cd /var/www/ticketing-wahana/backend
php artisan migrate:status
sudo -u postgres pg_dump -Fc ticketing > /backup/ticketing-$(date +%F).dump

# 2. Copy source baru (paket versi baru)
sudo bash scripts/03-setup-app.sh   # auto-backup source lama

# 3. Migrate & verify
cd /var/www/ticketing-wahana/backend && php artisan migrate --force
sudo bash scripts/06-verify-deployment.sh
```

### Backup database (cron)

```bash
sudo tee /etc/cron.daily/ticketing-db-backup >/dev/null <<'EOF'
#!/bin/sh
mkdir -p /var/backups/ticketing
sudo -u postgres pg_dump -Fc ticketing \
  | gzip > /var/backups/ticketing/ticketing-$(date +%F-%H%M).dump.gz
find /var/backups/ticketing -name '*.dump.gz' -mtime +14 -delete
EOF
sudo chmod +x /etc/cron.daily/ticketing-db-backup
```

### Kalau `.env` diubah

```bash
cd /var/www/ticketing-wahana/backend
php artisan optimize:clear && php artisan config:cache
```

> `config:cache` membuat Laravel **tidak membaca `.env`** anymore. Selalu re-cache setelah ubah `.env`.

---

## 6. Troubleshooting

| Gejala | Penyebab | Solusi |
|:--|:--|:--|
| Tablet: "tidak bisa menghubungi server" | IP server berubah / IP salah | Reserve IP di router; cek `ip -4 addr` di server |
| Tablet: error TLS / "koneksi tidak aman" | CA belum diinstall di tablet | Install `ticketing-ca.crt` di tablet (panduan tablet) |
| Chrome di tablet masih warning | CA belum **dipercayai** | Android: Settings → Security → install CA + **aktifkan** di "Trusted credentials → User" |
| `curl https://IP` gagal padahal cert ada | SAN tidak memuat IP | `openssl x509 -noout -ext subjectAltName` → regenerate cert dengan `SERVER_HOST` benar |
| 419 / 500 di panel admin | `APP_KEY` berubah / cache basi | `php artisan optimize:clear && php artisan config:cache` |
| Login loop | `SESSION_SECURE_COOKIE=true` tapi diakses via HTTP | Buka via HTTPS, bukan HTTP |
| App halt: "ProductionGuard" | `INTERNAL_SERVICE_TOKEN` kosong / `APP_DEBUG=true` | Isi `.env` sesuai pesan error, lalu `optimize:clear && config:cache` |
| Nginx 502 | PHP-FPM socket path salah | Cek `ls /run/php/php*-fpm.sock`, sesuaikan vhost |
| Migration pending | Source baru, DB belum di-migrate | `php artisan migrate --force` |
| Top-up ditolak "Lisensi belum diaktivasi" | Kode lisensi belum di-redeem | `sudo bash scripts/07-license-activate.sh --code='LIC1...'` |
| "Lisensi kedaluwarsa" | Periode habis | Minta kode baru ke vendor → redeem ulang |
| "tanda tangan tidak cocok" | Trusted key file tidak cocok dg penerbit | Pasang `tls/license/trusted-keys.json` yang benar; `config:clear && config:cache` |
| Queue worker mati | Error di worker | `journalctl -u ticketing-wahana-worker -n 50` |

---

## 7. Checklist Go-Live

| # | Item | Cara verifikasi | ✅ |
|:-:|:--|:--|:-:|
| 1 | Prasyarat terpenuhi | `01-check-server.sh` exit 0 | ⬜ |
| 2 | Database dibuat + migration jalan | `02-setup-database.sh` sukses | ⬜ |
| 3 | App terinstall | `03-setup-app.sh` sukses | ⬜ |
| 4 | TLS dibuat, SAN memuat IP server | `openssl x509 -noout -ext subjectAltName` | ⬜ |
| 5 | HTTPS jalan via IP | `curl --cacert ca.crt https://IP/` | ⬜ |
| 6 | **Lisensi aktif** | `07-license-activate.sh` → "berhasil diaktivasi" | ⬜ |
| 7 | Service aktif & auto-restart | `systemctl is-enabled` | ⬜ |
| 8 | Verify script all-green | `06-verify-deployment.sh` exit 0 | ⬜ |
| 8 | Backup DB terjadwal | `crontab -l` / `/etc/cron.daily/` | ⬜ |
| 9 | CA terinstall di semua tablet | Panduan tablet §4 | ⬜ |
| 10 | APK release terinstall | Panduan tablet §3 | ⬜ |
| 11 | Pairing device berhasil | Panduan tablet §5 | ⬜ |
| 12 | Scan QR tiket di Gate berhasil | Test end-to-end | ⬜ |
| 13 | Top-up di Loket berhasil | Test end-to-end | ⬜ |
| 14 | Timezone server WIB | `php artisan tinker --execute='echo date_default_timezone_get();'` | ⬜ |
| 15 | IP server di-reserve (static) | Router DHCP | ⬜ |

---

## 8. Catatan Keamanan

- **`.env` TIDAK** ada di paket deploy — harus dibuat di server oleh admin.
- **Private key CA** (`ca.key`) tidak pernah keluar dari server. Yang didistro ke tablet hanya `ca.crt` (publik).
- **Password DB** disimpan di `.deploy-credentials.env` (mode 600) — jangan di-commit, jangan dikirim via email.
- Token (`INTERNAL_SERVICE_TOKEN`, device token) generate sendiri di server: `openssl rand -hex 32`.
- APK release = **HTTPS only**, tidak ada cleartext HTTP.
- Timezone aplikasi & DB = **Asia/Jakarta**, eksplisit di app layer.
- Pertimbangkan **mutual TLS** untuk endpoint device kalau tablet berada di jaringan yang tidak sepenuhnya terkendali (lihat `docs/deploy/CA-Distribution-Checklist.md` §4).
