# Runbook Deploy — Ticketing Wahana (server lokal onsite)

> **Owner:** Hermes (profile `ticketing`) · **Target:** server onsite klien (LAN lokal, 24 tablet gate/loket)
> **Status dokumen:** 23 Nov 2026 · berlaku untuk F0–F6.15 + **P0-2 (config produksi)** + **P0-3 (backup)**
> **Acuan:** `Design-Doc-Ticketing-Wahana.md` v2.2 · `Plan-F6-Kriptografi-TLS.md` · `Plan-F5-Lisensi-Bulanan.md`

---

## 0. Ringkasan: apa yang WAJIB ada sebelum tablet boleh dipakai

| # | Prasyarat | Kenapa | Status |
|:-:|:--|:--|:--|
| 1 | ⭐ **CA internal trusted di 24 tablet** | Tanpa CA trusted → `getUserMedia` (scan QR) & PWA install **mati** (`getUserMedia` butuh secure context) | Checklist: `docs/deploy/CA-Distribution-Checklist.md` |
| 2 | ⭐ **HTTPS aktif** (bukan http) | Sama seperti #1 + token/kredensial tidak boleh lewat plaintext | `config/tls.php` + template nginx |
| 3 | ⭐ **Lisensi aktif** | Endpoint lisensi memblokir operasi tulis bila lisensi kedaluwarsa | Redeem kode manual di `/admin/license` |
| 4 | Migrasi DB | Tabel/kolom baru (lisensi, keyring, `debug_token_hash`) | `php artisan migrate --force` |
| 5 | Build aset frontend | `public/build` **tidak di-git** → tanpa build, CSS/JS tidak termuat | `npm ci && npm run build` |
| 6 | Public key penerbit | Server klien hanya punya public key → tidak bisa terbitkan lisensi sendiri | `license_trusted_keys` |
| 7 | ⭐ **`.env` produksi aman** | `ProductionGuard` **mengakhiri app** kalau `APP_DEBUG=true`, `APP_KEY` kosong, `SESSION_SECURE_COOKIE` bukan true, atau `INTERNAL_SERVICE_TOKEN` kosong | `backend/.env.example` (P0-2) |
| 8 | ⭐ **Backup DB + uji restore** | Tanpa backup, satu galat = data penjualan hilang. Uji restore wajib (backup tanpa uji = bukan backup) | `backend/tools/backup-db.sh` + `restore-db.sh --drill` (P0-3) |
| 9 | ⭐ **Bridge dalam APK** | Tanpa modul bridge di APK, tombol "Buka Gerbang" & "Cetak Struk" mati di tablet | `device-apps` → `assembleRelease` (P0-1) |

---

## 1. Deploy backend

```bash
# 1. Ambil kode
cd /var/www/ticketing-wahana      # sesuaikan path server
git pull

# 2. Dependensi + aset  ⭐ WAJIB (public/build tidak di-git)
composer install --no-dev --optimize-autoloader
npm ci && npm run build

# 3. Migrasi  ⭐ WAJIB dijalankan di DB yang dipakai aplikasi
php artisan migrate --force

# 4. Cache & permission
php artisan config:cache
php artisan route:cache
php artisan view:cache
chown -R www-data:www-data storage bootstrap/cache
```

### ⭐ Cek cepat setelah deploy
```bash
php artisan migrate:status     # semua migrasi "Ran"
php ../tools/verify_f0.php      # 48/48
php ../tools/verify_tls.php     # kesiapan TLS
php artisan gate:master-key status   # keyring master key
```

---

## 1B. ⭐ P0-2 — Konfigurasi produksi (wajib)

```bash
# 1. Acuan produksi
cp .env.example .env
php artisan key:generate

# 2. Isi WAJIB (lihat .env.example):
#    APP_ENV=production      APP_DEBUG=false
#    APP_URL=https://<host onsite>
#    SESSION_SECURE_COOKIE=true   SESSION_HTTP_ONLY=true
#    INTERNAL_SERVICE_TOKEN=<random panjang>
#    BRIDGE_TOKEN=<random panjang>
#    DB_* → PostgreSQL produksi

# 3. Verifikasi — app HARUS gagal boot bila konfigurasi belum aman:
php artisan about
#   Kalau muncul "Konfigurasi produksi tidak aman: ..." → perbaiki dulu.
#   Kalau Environment=production & Debug Mode=OFF → aman.

# 4. Jangan lupa cache setelah ubah .env
php artisan config:cache && php artisan route:cache && php artisan view:cache
```

⭐ `ProductionGuard` hanya aktif di `APP_ENV=production` — lokal & testing tidak terpengaruh ✓.

---

## 1C. ⭐ P0-3 — Backup DB & uji restore (wajib)

```bash
# Backup sekali (verifikasi otomatis: file ada, tidak nol, DAPAT DIBACA pg_restore)
backend/tools/backup-db.sh

# Uji restore ke DB uji (data asli TIDAK disentuh) + cek isi + bersihkan
backend/tools/restore-db.sh --drill
```

⏰ Jadwal (sudah dipasang di crontab server dev — pasang juga di produksi):
```cron
15 2 * * * /path/ke/backend/tools/backup-db.sh      >> /var/log/ticketing-backup.log 2>&1
30 3 * * 0 /path/ke/backend/tools/restore-db.sh --drill >> /var/log/ticketing-backup.log 2>&1
```

| Aspek | Nilai |
|:--|:--|
| Lokasi default | `/home/hype_amd/backups/ticketing` (**bukan /tmp** — tmpfs = RAM) |
| Format | `pg_dump -Fc` (custom, compressed) ⇒ bisa `pg_restore` per objek |
| Verifikasi | ukuran ≥ 1 KB **dan** `pg_restore --list` berhasil |
| Retensi | harian 14 hari · mingguan 8 minggu (file Senin) |
| Restore ke produksi | `restore-db.sh <file> --prod` → minta konfirmasi ketik nama DB |

⭐ **Cek restore tiap minggu** — file backup yang tidak pernah diuji restore
   sering kali sudah korup/ketimpa tanpa disadari ✓.

---

## 2. TLS & reverse proxy

- Template nginx: `deploy/nginx/ticketing.conf` (TLS 1.2/1.3, HSTS, header keamanan).
- `config/tls.php` diaktifkan lewat `.env`:

```dotenv
TLS_ENABLED=true
TLS_FORCE_HTTPS=true
TLS_HSTS_MAXAGE=31536000
TLS_TRUSTED_CA_PATH=/etc/ssl/certs/ticketing-internal-ca.pem
```

- ⭐ **Self-signed certificate tidak cukup** — perangkat harus **trust** CA-nya
  (24 tablet). Lihat checklist CA.
- Session cookie harus `secure` (otomatis mengikuti mode TLS) — kalau cookie tidak
  `Secure`, sesi bisa bocor lewat http.

---

## 3. Lisensi (bulanan flat)

### 3.1 Aktivasi kode manual (jalur cadangan, offline-safe)
1. Minta kode ke tim kami (ditandatangani RSA-SHA256, private key hanya di sisi kami).
2. Panel: `/admin/license` → tempel kode → **Redeem kode** → device ID (opsional).
3. Server memverifikasi tanda tangan → lisensi dibuat/diperbarui + event `activated` tercatat.

Kode **tidak bisa** diterbitkan sendiri oleh server klien (hanya public key yang ada di sana)
→ lisensi tetap bernilai komersial.

### 3.2 Perpanjangan
- Cara cepat: terbitkan kode baru dari mesin penerbit, lalu redeem di panel.
- Cara otomatis: cloud provider (`license.cloud_api_url`) — status di
  `/admin/license` → "Test Koneksi Cloud". **Kalau cloud tidak terjangkau, sistem
  tetap jalan** (mode kode manual).

### 3.3 Device
| Aksi | Endpoint / UI |
|:--|:--|
| Lihat perangkat | `/admin/license` → tabel Perangkat aktif |
| Cabut perangkat | `/admin/license` → tombol **Cabut** (heartbeat berikutnya ditolak 403) |
| Pulihkan | `/admin/license` → tombol **Pulihkan** (device_secret tidak berubah) |

---

## 4. Rotasi master key (F6.7)

⭐ **Invarian:** rotasi **tidak memutus device** — plaintext shared key per-device
tidak berubah; hanya enkripsi at-rest yang diganti. Device **tidak perlu disentuh**.

```bash
# 1. Lihat status keyring (aktif, retiring, retired + fingerprint)
php artisan gate:master-key status

# 2. Tambah versi baru (status retiring) — kunci acak 24 byte
php artisan gate:master-key add --to=2

# 3. Cek rencana rotasi (tidak mengubah apa pun)
php artisan gate:master-key rotate --to=2 --dry-run

# 4. Rotasi semua device
php artisan gate:master-key rotate --to=2

# 5. Jadikan versi 2 AKTIF (dipakai untuk enkripsi baru)
php artisan gate:master-key activate --to=2

# 6. Tutup versi lama — hanya setelah semua device terrotasi
php artisan gate:master-key retire --to=1
```

⛔ **Jangan** melakukan langkah 6 sebelum `status` menunjukkan 0 device di versi 1
(perintah menolak bila masih ada).

Jejak audit: `audit_logs` action `crypto.master_key_rotated` (per tenant, tanpa materi kunci).

---

## 5. Rotasi kunci KARTU — BELUM didokumentasikan (batas)

Rotasi di atas hanya untuk **master key at-rest server**.
Rotasi **kunci kartu** (card engine key / MK-MC-WK dari reader) **tidak** ada di sini:
kartu yang circulating harus di-rekey → **field work** + file SDK reader vendor.
Jangan menjanjikan rotasi kartu sebelum itu terverifikasi.

---

## 6. Checklist 24 tablet

| # | Item | Status |
|:-:|:--|:--|
| 1 | CA internal terinstall & trusted | ⬜ |
| 2 | `https://<server-onsite>` terbuka tanpa warning sertifikat | ⬜ |
| 3 | Kamera (scan QR) bisa dibuka → `getUserMedia` jalan | ⬜ |
| 4 | PWA bisa di-install (Add to Home Screen) | ⬜ |
| 5 | Gate offline test: matikan server → scan QR tetap jalan | ⬜ |
| 6 | Bridge lokal (port 8xxx) respond | ⬜ |

---

## 7. Pemulihan (troubleshooting)

| Gejala | Penyebab | Tindakan |
|:--|:--|:--|
| Halaman admin kosong / tanpa styling | `public/build` tidak ikut deploy | `npm ci && npm run build` |
| Kamera tidak bisa dibuka | CA tidak trusted / bukan HTTPS | Pasang CA, pakai https |
| Scan QR tidak jalan | browser butuh secure context | Sama seperti di atas |
| "Lisensi kedaluwarsa" | lisensi habis masa | Redeem kode baru di `/admin/license` |
| Device tidak bisa heartbeat | device dicabut / secret salah | `/admin/license` → Pulihkan |
| Tabel/ kolom belum ada | migrasi belum jalan | `php artisan migrate --force` |
| 419 saat POST dari UI | token CSRF tidak terkirim | Layout harus punya meta `csrf-token` |

---

---

## 8. Hardening server (P0-6 — audit keamanan pra-go-live)

⭐ Ini **wajib** di server onsite. Semua item sudah teruji otomatis oleh
`backend/tests/Feature/Security/P0SecurityAuditTest.php` (15 test).

| # | Item | Cara menerapkan | Status |
|:-:|:--|:--|:--|
| 1 | `expose_php = Off` | `php.ini` **atau** vhost/pool: `php_admin_value[expose_php] = Off` | ⬜ onsite |
| 2 | `display_errors = Off` | `php.ini` (error tetap masuk log) | ⬜ onsite |
| 3 | `APP_DEBUG=false` terbaca sebagai `false` | ⭐ **jangan** pakai `(bool) env(...)` — `filter_var(..., FILTER_VALIDATE_BOOL)` | ✅ kode |
| 4 | `GATE_REQUIRE_DEVICE_TOKEN=true` | wajib di `.env` produksi — tanpa ini cukup tahu kode terminal (`GATE01`) untuk memanggil API device | ✅ kode + guard |
| 5 | `api/v1/sync/*` wajib device token | ✅ route sudah pakai `device.auth` + `throttle:device` | ✅ kode |
| 6 | Route login di-rate-limit | ✅ `throttle:login` (5 percobaan/menit per IP+user) | ✅ kode |
| 7 | Header `Permissions-Policy` + CSP | ✅ `config/tls.php` → header `tls.headers` | ✅ kode |
| 8 | `device_secret` terenkripsi at-rest | ✅ AES-256-GCM (APP_KEY) + prefix `enc:v1:`; kolom `license_activations.device_secret` = **TEXT** | ✅ kode |
| 9 | Halaman `welcome.blade.php` Laravel dihapus | ✅ | ✅ kode |
| 10 | Backup + uji restore | `backend/tools/backup-db.sh` (harian 02:15) + `restore-db.sh --drill` (mingguan) | ✅ terpasang |

⚠️ **Catatan proxy/CA**: `X-Powered-By` dihapus oleh item 1. Kalau masih muncul,
`php.ini` yang aktif bukan yangdiedit — cek `php -i | grep "Loaded Configuration"`.

### 8.1 ⚠️ Backup cron HANYA jalan kalau mesin hidup

⭐ Terverifikasi 24 Nov 2026: cron 02:15 **tidak** jalan karena mesin dev
tidur saat jadwalnya (`uptime` hanya 2:50 jam) ⇒ backup harian & drill
mingguan terlewat **tanpa ada error yang terlihat**.

**Di server onsite (PC/VPS khusus) ini tidak boleh terjadi.** Wajib dijalankan admin:

```bash
# 1. Pastikan cron aktif & stderr masuk log (kalau tidak, kegagalan diam-diam)
crontab -l | grep ticketing
grep CRON /var/log/syslog | tail -20

# 2. Matikan sleep/hibernate, atau pakai systemd timer yang membangunkan
#    mesin (OnCalendar + Persistent=true)

# 3. Alarm bila backup &gt; 26 jam (isi monitoring / WA admin)
find /home/hype_amd/backups/ticketing -name 'ticketing-*.dump' -mmin +1560
```

⭐ Backup manual tetap bisa dipakai kapan saja:
`bash backend/tools/backup-db.sh` · uji restore: `bash backend/tools/restore-db.sh --drill`
(terverifikasi 24 Nov 2026: 217 KB, 575 entri, restore 59 tabel, DB uji bersih).

⚠️ **Device token harus diprovisikan ke tablet**: nilai token ada di
`backend/.env` (`SEED_DEVICE_TOKEN`) dan harus sama dengan yang dipasang di
konfigurasi device APK (field work, P1).

---

*Runbook disusun 19 Nov 2026 (Sesi 68). Bagian F6.6 (TLS) & F6.8 (audit) diselesaikan
bersamaan; checklist CA & template nginx ada di `docs/deploy/` & `deploy/nginx/`.
**P0-6 (audit keamanan pra-go-live) ditambahkan 24 Nov 2026** — 1 celah kritis
(route sinkron tanpa auth), 1 jebakan konfigurasi `(bool) env()`, 1 secret plaintext,
serta 6 Finding lain; semuanya ditutup + dikunci 15 regression test.*
