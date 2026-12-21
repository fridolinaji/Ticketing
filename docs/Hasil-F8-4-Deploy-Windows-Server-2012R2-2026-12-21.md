# Hasil F8-4 — Deploy Native Windows Server 2012 R2 (21 Des 2026)

> Status: **DEPLOYMENT INTI SELESAI & TERVERIFIKASI** di server klien nyata.
> Bukti: `07-verify.ps1` → `PASS=34 FAIL=0 WARN=0`.
> Yang belum: uji flow APK end-to-end dari tablet (§8).

---

## 1. Target & hasil akhir

| Item | Nilai |
|:--|:--|
| Host | `100.126.73.43` (Tailscale), hostname `WIN-0TT3GEQP005` |
| OS | Windows Server 2012 R2, build `6.3.9600`, PowerShell **4.0** |
| Install root | `D:\Aplikasi\Ticketing` (app legacy klien di `D:\Aplikasi\htm2016.1\...` **tidak disentuh**) |
| Web | IIS 8.5 + PHP-CGI/FastCGI, site `Ticketing`, pool `TicketingAppPool` |
| Endpoint | `http://127.0.0.1:8080` ✅ · `https://192.168.2.8` ✅ · `https://localhost` ✅ |
| PHP | 8.4.29 NTS x64 (vs17), 10 extension wajib, Composer 2.11.4 |
| DB | PostgreSQL 16.10 portable, service `TicketingPG`, port **5433 localhost-only** |
| Lisensi | merchant #1 `taman-kyai-langgeng` → `active`, berlaku s/d **2027-01-21**, `write_allowed=yes` |
| Task | `Ticketing-Schedule` (schedule:run/menit) + `Ticketing-Queue` (queue:work/5 mnt) → `Ready` |

### Bukti nyata (potongan output)

```
netsh http add sslcert ipport=0.0.0.0:443  -> SSL Certificate successfully added
TLS handshake ke 192.168.2.8:443 berhasil (CN=ticketing.onsite.local, O=Ticketing Wahana, C=ID)
HTTPS + verifikasi CA/nama via OpenSSL: {"status":"ok","time":"2026-12-21T17:28:24+07:00"}
GET /api/health -> 200 {status:ok}
GET /login      -> 200 (front controller jalan)
RINGKASAN: PASS=34 FAIL=0 WARN=0
```

---

## 2. Akar masalah & perbaikannya (semua dari eksekusi nyata)

### 2.1 HTTPS tidak bisa di-bind (`netsh http add sslcert` → Error 1312)

Tiga sebab kumulatif:

| # | Penyebab | Gejala | Perbaikan |
|:--|:--|:--|:--|
| 1 | **PFX format OpenSSL 3** (PBES2/AES-256) | Import gagal: *"The specified network password is not correct"* (menyesatkan) | Ekspor **legacy**: `-keypbe PBE-SHA1-3DES -certpbe PBE-SHA1-3DES -macalg sha1` |
| 2 | **`-KeyStorageLocation` tidak ada di PS 4.0** `Import-PfxCertificate` | Import gagal **diam-diam** (diperparalel `SilentlyContinue`) | Hapus parameter tersebut |
| 3 | **ACL `MachineKeys` rusak + profil SYSTEM kosong** | `netsh add sslcert` → 1312 "specified logon session does not exist" | Normalisasi ACL (`SYSTEM`/`Administrators`=F, `Everyone`=RX) + buat `systemprofile\Desktop` & folder crypto |

> ⭐ Section `system.webServer/security/ssl` **tidak ada** di build IIS ini
> (`appcmd list config` → *Unknown config section*). Sertifikat **wajib**
> di-bind lewat **http.sys** (`netsh http add sslcert`).

### 2.2 HTTP 500 / situs mati

| Gejala | Akar masalah | Perbaikan |
|:--|:--|:--|
| `<handler> scriptProcessor could not be found in <fastCGI> application configuration` (HRESULT `0x80070585`) | Handler IIS 8.5 **wajib** punya atribut `scriptProcessor` | Tambah `scriptProcessor="D:\Aplikasi\Ticketing\php\php-cgi.exe"` |
| *"Cannot read configuration file"* (W3SVC-WP 2307) | ACL `C:\inetpub\temp\apppools\<Pool>` | Beri RX/F ke `IIS AppPool\<Pool>` |
| W3SVC **1172** "did not construct valid URLs for virtual site", `0x80070057` | `bindingInformation` bukan 3 bagian / **IP di field hostname** (`*:443:192.168.2.8`) | Format `ip:port:host` → `*:443:` |
| `appcmd add site` → *"The identifier is not supported"* | `add site` menuntut nama **posisional** | Semua site dikelola via XML di `04-setup-iis.ps1` (idempoten) |
| `netsh add sslcert` → *"The parameter is incorrect"* padahal cert sudah benar | `netsh` **menolak** dua entri sslcert dengan **appid yang sama** untuk ipport berbeda → tiap ipport butuh **appid sendiri** |
| Installer HTTPS tidak idempoten (binding hilang setelah re-run) | `netsh http delete sslcert` lalu add ulang bisa meninggalkan http.sys dalam keadaan gagal. Pola aman: **cek dulu** (`netsh http show sslcert`), lewati kalau sudah ter-bind |
| `appcmd add site` menghapus situs lalu gagal ⇒ aplikasi 404 | `add site` menghapus situs lama lebih dulu; kalau add berikutnya gagal, situs hilang. Kelola site via XML `applicationHost.config` (idempoten) + selalu cek `appcmd list site /text:state` |
| 404 semua URL non-file | blok `<requestFiltering allowUnlisted="false">` membuat `web.config` ditolak | `web.config` **hanya** berisi `<rewrite>` |

### 2.3 Runtime Windows 2012 R2

| Gejala | Akar masalah | Perbaikan |
|:--|:--|:--|
| `wusa.exe` exit 5 / DISM exit 50 | tidak boleh update OS / reboot | UCRT **app-local** dari `.msu` via `expand.exe -F:*` |
| `0xC0000135 STATUS_DLL_NOT_FOUND` (PHP & `initdb`) | UCRT tidak ada di System32 | Salin `ucrtbase.dll` + `api-ms-win-crt-*.dll` ke `php\` **dan** `pgsql\bin\` |
| `0xC0000139 STATUS_ENTRYPOINT_NOT_FOUND` | hanya folder `apifwd` disalin | Salin **seluruh** `amd64*` (termasuk `ucrtbase.dll`) |
| `php.ini` → `syntax error` | komentar `#` berisi `(`, `=` atau `"` tidak diterima parser PHP | File ASCII-only, komentar **hanya `;`** |
| Extension tidak termuat | ditulis setelah `[opcache]` | Pindah ke section **global sebelum `[opcache]`** |
| `openssl` dianggap built-in | `php_openssl.dll` **wajib** di Windows | Jangan dihapus dari daftar extension |
| `initdb: password prompt and password file cannot be specified together` | `-W` + `--pwfile` | Hapus `-W`/`--pwprompt` |
| `pg_ctl -S automatic` ditolak | nilai tidak valid | `-S auto` |
| Public schema tidak writable | PostgreSQL 15+ | `owner` public schema = user `ticketing` |
| `Set-Content -NoNewline` tidak ada | PS 5.0+ | Helper `WriteFileNoBom` via `[System.IO.File]::WriteAllText` |
| `.ps1` UTF-8 tanpa BOM rusak | PS 4.0 baca sebagai ANSI | Semua `.ps1` = **ASCII-only + UTF-8 BOM** |

---

## 3. Temuan penting untuk APK

- Sertifikat memakai **SAN** (Android mengabaikan CN). SAN:
  `IP:192.168.2.8`, `IP:127.0.0.1`, `DNS:localhost`, `DNS:ticketing.onsite.local`,
  `DNS:WIN-0TT3GEQP005`.
- **.NET Framework 4.0 tidak mendukung IP-SAN** → `Invoke-WebRequest` ke
  `https://192.168.2.8` dari server akan bilang *"Could not establish trust
  relationship"* walaupun sertifikat benar. **Android/Conscrypt mendukung
  IP-SAN** — dibuktikan probe OpenSSL di server (verify_peer +
  verify_peer_name) → `200 {"status":"ok"}`.
- Tablet **wajib** install CA internal (`ca.crt`) sebagai **CA credential**
  (bukan "VPN & apps") untuk build release.

---

## 4. Lisensi (Opsi 2 anti-tamper)

- Status **dihitung dari signed grant**, bukan kolom DB.
- `php artisan license:status --merchant=1` → `active`, grant terverifikasi
  dari public key, `boleh tulis: ya`.
- Public key issuer ada di `license\trusted-keys.json` (ACL Administrators +
  SYSTEM). **Private key penerbit tidak ada di server klien** dan tidak ada
  di paket deploy.
- `-CodeFile` dipakai saat redeem ⇒ kode aktivasi tidak masuk command line/log.

---

## 5. Paket deploy

`deploy/dist/ticketing-wahana-windows-20261221.zip` (391 MB)

Isi: 8 installer `.ps1`, `config\php.ini` + `config\web.config`, TLS publik
(`ca.crt`, `server.crt`, `server-chain.crt`), aset offline (PHP 8.4.29,
PostgreSQL 16.10, VC++ redist, UCRT `.msu`, URL Rewrite 2.1, Composer,
`app.zip` 10.688 entri), panduan setup, `SHA256SUMS` (22 entri, 0 mismatch).

Audit paket: **tidak ada** `.env` asli, private key, `.pfx`, kode aktivasi,
`BRIDGE_TOKEN`, atau `APP_KEY`. Builder: `deploy/scripts/00-build-windows-package.sh`.

> `server.pfx` **tidak** disertakan di paket (private key). Diserahkan
> out-of-band; `04-setup-iis.ps1` membaca password dari
> `config\db-secret.txt` (variabel `PFX_PASSWORD`).

---

## 6. Commit

- `59d8dee` — feat(deploy): paket native Windows Server 2012 R2 + perbaikan IIS/HTTPS
  (isi: `.gitignore`, `tools/license-vendor/issue-license.sh`,
  `backend/app/Console/Commands/LicenseStatusCommand.php` + test,
  `deploy/docs/Panduan-Setup-Server-Windows.md`, `deploy/windows/**`,
  `deploy/scripts/00-build-windows-package.sh`)
- 9 file dirty milik sesi paralel (`device-apps/bridge/`,
  `device-apps/card-reader-vendor/`, `device-apps/loket/.../AndroidManifest.xml`)
  **sengaja tidak ikut commit**.

Test: `P0SecurityAuditTest` 17/17 ✅ · `LicenseStatusCommandTest` 3/3 ✅ ·
full suite backend (809 test) ✅.

---

## 7. Pelanggaran yang sempat terjadi & sudah diperbaiki

- `BRIDGE_TOKEN` sempat tercetak ke log saat mendiagnosis import sertifikat →
  **sudah dirotasi** (nilai baru tidak pernah ditampilkan).
- Password PFX sempat muncul di output PowerShell saat rotasi → **PFX lama
  dibuang, PFX baru dibuat**; password lama tidak berlaku lagi.
- `ping.php` (file uji diagnostik) & `lic_code.txt` sudah dihapus dari server.
- Halaman `public/` tidak pernah memuat `.env`.

---

## 8. Yang MASIH belum selesai (blocker go-live)
> ⭐ **Housekeeping wajib setelah troubleshoot**: skrip diagnosa yang pernah
> dijalankan via `schtasks` (mis. `TicketingSSLBind` yang meng-hardcode
> `netsh http add sslcert` sebagai SYSTEM) **harus dihapus** setelah berhasil —
> kalau tidak, task itu bisa mengubah binding HTTPS sendiri sewaktu-waktu.
> Likewise: bersihkan `C:\Users\<user>\AppData\Local\Temp\*.ps1`.

1. **Uji flow APK end-to-end dari tablet** — belum. Butuh:
   - APK release terpasang di tablet + **CA internal** terpasang,
   - Base URL `https://192.168.2.8/`,
   - pairing merchant `taman-kyai-langgeng`,
   - reader USB OK. Tablet `192.168.1.49` masih **unreachable**.
2. **Durable offline queue** belum ada (masih blocker go-live).
3. **Rotasi key lisensi** belum diuji end-to-end.
4. Klien dengan akses root masih bisa patch PHP/public key → proteksi lisensi
   hanya menaikkan barrier, bukan-IT security boundary mutlak.
5. Sertifikat & CA masih **CA internal pilot** — untuk produksi ganti dengan
   sertifikat milik klien sendiri.
6. `appcmd` untuk site **tidak** dipakai di installer (semua via XML) agar
   idempoten — jangan diubah ke `appcmd add site` tanpa mengecek format
   binding.

---

## 9. Pelajaran reusable (kandidat skill)

- **Windows 2012 R2 + PHP/IIS** adalah kombinasi renegosiasi: UCRT app-local,
  PFX legacy 3DES, `scriptProcessor` wajib, binding 3 bagian, dan
  `security/ssl` tidak tersedia.
- **Diagnosa harus berbasis output nyata**, bukan tebakan: setiap gejala
  (1312, 0x80070057, 0x80070585, 1172, 2307) dipetakan ke akar masalah
  yang berbeda dan membutuhkan perbaikan berbeda.
- **Powershell 4.0** bukan PowerShell modern: `-NoNewline`, `-KeyStorageLocation`,
  `New-ScheduledTask*`, dan `-Encoding utf8BOM` tidak tersedia.

### 9.1 Insiden regresi & defenses (21 Des 2026, pasca go-live)

Setelah server hijau, beberapa skrip troubleshoot lama (antrean proses
sebelumnya) dieksekusi ulang dan **menimpa konfigurasi yang sudah benar**:

| Skrip | Kerusakan | Gejala |
|:--|:--|:--|
| `fix_acl_fastcgi.ps1` | `<environmentVariables>` dihapus dari `<fastCgi>` | semua HTTP 500, tanpa proses `php-cgi` saat request |
| `fix_site_dup.ps1` | binding `https/*:443:` dihapus | HTTPS mati |
| `fix_ssl_and_frt.ps1` | 6 `<section>` manual terdaftar | apphost invalid: *duplicate section* -> IIS total mati |
| `reinstall_iis.ps1` | IIS uninstall/reinstall, apphost baru | config kehilangan section, W3SVC stopped |

**Pertahanan berlapis yang dipasang:**

1. **Installer idempoten** - `04-setup-iis.ps1` menulis ulang blok `<fastCgi>`
   (termasuk `environmentVariables`: `PHPRC` = folder php + `PHP_FCGI_MAX_REQUESTS`),
   binding `ip:port:host`, dan default document. Menjalankannya lagi
   mengembalikan server ke state benar.
2. **Verifier = gerbang regresi** - `07-verify.ps1` (41 cek) memeriksa
   `scriptProcessor`, `PHPRC`, `PHP_FCGI_MAX_REQUESTS`, binding HTTP+HTTPS,
   `sslcert` http.sys, section rewrite manual, dan higiene `public/`.
   Cek `PHPRC` sempat **menangkap** regresi sebelum gejalanya spreading.
3. **Karantina skrip troubleshoot** - 117 skrip lama dipindah ke
   `tools/_archive_troubleshoot/` dan dicabut hak eksekusinya (`chmod -R a-x`).
4. **Build paket anti tabrakan** - `00-build-windows-package.sh` memakai
   staging `mktemp -d` unik per-run + `flock`, karena dua build paralel
   pernah merusak paket (`cp: .../windows/: Not a directory`).

**Akar masalah HTTP.sys (pembuktian):** `netsh http add sslcert` menolak
appid yang sama untuk `ip:port` berbeda (*The parameter is incorrect*).
Solusi: **appid unik per binding** -> `0.0.0.0:443` dan `192.168.2.8:443`
sama-sama aktif.

**Catatan membaca log:** verifier versi lama menghasilkan angka FAIL berbeda
(`33/1` vs `41/0`). Selalu bandingkan dengan **timestamp** log sebelum
menyimpulkan server rusak.

### 9.2 Temuan audit keamanan & scheduler (21 Des 2026)

**ACL file rahasia di server klien (diperketat):**

| Berkas | ACL sebelum | ACL sesudah |
|:--|:--|:--|
| `assets/server.pfx` (private key) | `Everyone:FullControl` | `SYSTEM:F` + `Administrators:F` |
| `config/db-secret.txt` | `Everyone:FullControl` | `SYSTEM:F` + `Administrators:F` |
| `app/.env` | `SYSTEM:F` + `Administrators:F` | + `IIS AppPool\TicketingAppPool:R` ( baca saja ) |

Catatan: AppPool **wajib** punya Read ke `.env` sebagai fallback kalau
`config:cache` gagal (Laravel membaca `.env` saat runtime tanpa cache).
AppPool **tidak boleh** punya Write ke berkas rahasia mana pun.

**Scheduler: task jalan, tapi isinya kosong.**

- `Ticketing-Schedule` -> `Last Result 0` ✅ (berhasil jalan tiap menit)
- `Ticketing-Queue` -> `Last Result -2147020576` (`0x800710E0`, *request
  refused*) = **normal**, karena instance `queue:work --max-time=3600` masih
  berjalan sehingga trigger berikutnya ditolak ✅
- `artisan schedule:list` -> **"No scheduled tasks have been defined"** ⚠️
  → `routes/console.php` masih default Laravel (`inspire`) ⚠️
  → `schedule:run` saat ini **no-op** ⚠️

Konsekuensi: task housekeeping berkala (mis. purge queue/expired session,
expiry top-up prepaid, laporan harian) **belum ada** ⚠️ — harus dirancang
dan disetujui dulu (task baru, bukan tempelan) ⚠️.

**Deteksi baru di `07-verify.ps1` (43 cek ✅):**
1. `Last Result` tiap task (bukan hanya "terdaftar") ✅
2. `schedule:list` -> WARN kalau scheduler kosong ✅

Also note: `schtasks /query /fo LIST /v` tanpa `/tn` meng-*interleave* baris
`Last Result` milik banyak task -> selalu pakai `/tn <nama>` ✅.
