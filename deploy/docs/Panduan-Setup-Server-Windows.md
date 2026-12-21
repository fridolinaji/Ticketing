# Setup Server Ticketing Wahana — WINDOWS Server 2012 R2

> Versi ini untuk **server klien** yang OS-nya Windows.
> Untuk Linux, pakai `Panduan-Setup-Server.md`.
>
> Dokumen ini sudah **diuji eksekusi nyata** di server klien
> `WIN-0TT3GEQP005` (Windows Server 2012 R2, build 6.3.9600) — bukan
> instruksi yang belum pernah dijalankan.

## 0. Ringkasan

| Komponen | Versi | Sumber |
|:--|:--|:--|
| OS | Windows Server 2012 R2 (6.3.9600) x64 | — |
| PHP | 8.4.29 NTS x64 (vs17) | `downloads.php.net` |
| PostgreSQL | 16.10 (binary zip, portable) | `get.enterprisedb.com` |
| Web server | IIS 8.5 + PHP-CGI (FastCGI) | Windows Feature |
| URL Rewrite | 2.1 x64 | `download.microsoft.com` |
| UCRT | KB2999226 **app-local** (dari .msu) | `deploy/windows/assets/ucrt/` |
| TLS | CA internal + sertifikat server (SAN berisi IP) | `deploy/windows/tls/` |

**Lokasi folder di server** (mengikuti konvensi klien `D:\Aplikasi`):

```
D:\Aplikasi\Ticketing\
  ├─ app\            source Laravel + vendor\ + public\build + .env
  ├─ php\            PHP 8.4.29 + php.ini + composer.phar + UCRT app-local
  ├─ pgsql\          PostgreSQL 16 (bin\lib\share) + data\
  ├─ license\        trusted-keys.json  (HANYA Administrators+SYSTEM)
  ├─ config\         db-secret.txt  (password DB, PFX, BRIDGE_TOKEN)
  ├─ assets\         installer (zip/exe/msi) + app.zip + server.pfx + ca.crt
  ├─ bat\            run-schedule.cmd, run-queue.cmd (untuk Task Scheduler)
  ├─ logs\           php-error.log, schedule.log, queue.log
  └─ scripts\        01..08-*.ps1
```

> ⛔ Aplikasi **legacy** klien di
> `D:\Aplikasi\htm2016.1\Ayx TICKETING System vi.9 Suite edition`
> (berjalan di Apache port 7070) **tidak boleh disentuh** — deployment ini
> berdiri sendiri di `D:\Aplikasi\Ticketing` dan tidak memakai port yang sama.

## 1. Prasyarat

| Kebutuhan | Cara cek | Jika belum ada |
|:--|:--|:--|
| PowerShell 4.0 | sudah ada di Windows Server 2012 R2 | — |
| Hak Administrator | `whoami /groups \| findstr S-1-5-32-544` | login sebagai admin |
| TLS 1.2 | diaktifkan otomatis oleh `01-install-prereq.ps1` | — |
| Internet | **tidak wajib** — semua aset sudah di-upload | — |

> ⭐ Semua aset (PHP, PostgreSQL, VC++ redist, URL Rewrite, UCRT) **sudah
> di-upload** ke `D:\Aplikasi\Ticketing\assets\`. Server tidak perlu
> koneksi internet saat instalasi — penting, karena server klien sering
> tanpa akses keluar.

## 2. Cara menjalankan

Buka **PowerShell sebagai Administrator**, lalu jalankan berurutan:

```powershell
cd D:\Aplikasi\Ticketing\scripts

.\01-install-prereq.ps1
.\02-install-php.ps1
.\03-install-postgresql.ps1
.\04-setup-iis.ps1 -BindIp 192.168.2.8
.\05-deploy-app.ps1 -SiteUrl https://192.168.2.8
.\06-license-activate.ps1 -CodeFile D:\Aplikasi\Ticketing\config\license-code.txt
.\07-verify.ps1 -ServerIp 192.168.2.8
.\08-scheduler.ps1
```

> ⚠️ Kalau PowerShell menolak menjalankan `.ps1`:
> ```powershell
> Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass
> ```

### Parameter penting

| Skrip | Parameter | Keterangan |
|:--|:--|:--|
| `04-setup-iis.ps1` | `-BindIp <ip>` | IP server untuk binding HTTP.sys 443 (kosong = semua IP) |
| `04-setup-iis.ps1` | `-PfxPath <path>` | default `assets\server.pfx` |
| `04-setup-iis.ps1` | `-PfxPassword <pw>` | **opsional** — jika kosong, dibaca dari `config\db-secret.txt` (`PFX_PASSWORD`) |
| `05-deploy-app.ps1` | `-SiteUrl <url>` | nilai `APP_URL` di `.env` |
| `06-license-activate.ps1` | `-CodeFile <path>` | **lebih aman** daripada `-Code` → kode tidak masuk command line / log |
| `07-verify.ps1` | `-ServerIp <ip>` | IP yang diuji untuk HTTPS |

> ⭐ Password PFX **tidak pernah** ditulis di command line installer. Letakkan
> di `D:\Aplikasi\Ticketing\config\db-secret.txt`:
> ```
> PFX_PASSWORD=<password pfx>
> DB_PASSWORD=<password database>
> BRIDGE_TOKEN=<token acak 48 hex>
> ```

## 3. Yang dilakukan tiap skrip

### 01-install-prereq.ps1
- Membuat struktur folder di `D:\Aplikasi\Ticketing`
- Mengaktifkan **TLS 1.2** di registry `.NET` (PowerShell 4.0 default-nya hanya
  TLS 1.0 ⇒ `Invoke-WebRequest` ke HTTPS gagal "Could not establish trust
  relationship")
- Memasang **VC++ Redistributable x64** (PHP 8.4 butuh runtime VS2022)
- Install fitur IIS: `Web-Server`, `Web-CGI`, `Web-Static-Content`,
  `Web-Default-Doc`, `Web-Http-Errors`, `Web-Net-Ext45`
- Memasang **URL Rewrite 2.1** (harus **setelah** IIS terpasang)
- Firewall inbound: 443 & 8080

### 02-install-php.ps1
- Ekstrak PHP 8.4.29 NTS x64 → `php\`
- ⭐ **UCRT app-local**: Server 2012 R2 tidak punya KB2999226 dan
  `wusa.exe`/`DISM` tidak bisa dipakai (Access Denied / error 50).
  Solusinya: ekstrak `.msu` dengan `expand.exe -F:*`, lalu salin
  `ucrtbase.dll` + seluruh `api-ms-win-crt-*.dll` ke folder `php\`.
  Tanpa ini: `0xC0000135 STATUS_DLL_NOT_FOUND`.
- `php.ini` ASCII-only, **komentar hanya `;`** (parser PHP tidak toleran
  `#` berisi `(`, `=` atau `"`)
- Extension ditulis di section **global sebelum `[opcache]`**:
  `pdo_pgsql, pgsql, mbstring, openssl, curl, fileinfo, tokenizer, json,
  ctype, bcmath`
  (`openssl` **wajib** — `php_openssl.dll` tidak built-in di Windows)
- Validasi `php -m` — gagal keras kalau ada extension belum termuat
- Composer 2.11.4 (`composer.phar`)

### 03-install-postgresql.ps1
- Ekstrak PostgreSQL 16.10 (portable) → `pgsql\`
- Salin UCRT app-local dari `php\` → `pgsql\bin\` (PostgreSQL juga butuh UCRT)
- `initdb` **tanpa** `-W`/`--pwprompt` (konflik dengan `--pwfile`)
- Service Windows `TicketingPG` (`pg_ctl -S auto`), port **5433**,
  `listen_addresses=localhost` (tidak terekspos ke jaringan)
- User + DB `ticketing`, **owner public schema = ticketing** (PostgreSQL 15+
  tidak lagi memberi hak tulis ke public schema)
- `pg_hba.conf`: SCRAM-SHA-256 untuk koneksi lokal

### 04-setup-iis.ps1
- ⭐ Normalisasi ACL `C:\ProgramData\Microsoft\Crypto\RSA\MachineKeys`
  (`SYSTEM` & `Administrators` = Full, `Everyone` = Read) dan membuat folder
  `systemprofile\Desktop` + folder crypto — tanpa ini import sertifikat &
  `netsh http add sslcert` gagal **1312 "specified logon session does not
  exist"**
- App pool **`TicketingAppPool`** (Integrated, .NET v4.0, `maxInstances=10`)
- ACL `C:\inetpub\temp\apppools\TicketingAppPool` untuk
  `IIS AppPool\TicketingAppPool` — tanpa ini worker gagal dengan
  *"Cannot read configuration file"* (W3SVC-WP 2307)
- `<fastCgi><application fullPath="...\php-cgi.exe" .../></fastCgi>`
  (elemen `<application>`, **bukan** `<add>`)
- Handler **`PHP_via_FastCGI`** untuk `*.php` dengan atribut
  **`scriptProcessor`** — **wajib** di IIS 8.5. Tanpa itu FastCgiModule
  tidak menemukan aplikasi ⇒ HTTP 500 dengan
  `<handler> scriptProcessor could not be found in <fastCGI> application
  configuration` (HRESULT `0x80070585`)
- `SimpleHandler` untuk `.php` **dihapus** (mencegah source PHP diunduh)
- `defaultDocument` = `index.php`
- Site **`Ticketing`** → `D:\Aplikasi\Ticketing\app\public`, pool
  `TicketingAppPool`, binding `http/*:8080:` + `https/*:443:`
  - ⭐ format `bindingInformation` **wajib 3 bagian** `ip:port:host`.
    IP di field hostname (mis. `*:443:192.168.2.8`) membuat W3SVC event
    **1172** "did not construct valid URLs for virtual site" ⇒ situs
    dihentikan (`0x80070057`).
- Import `server.pfx` → `LocalMachine\My`
  - ⭐ PFX **harus format legacy**: Windows 2012 R2 menolak PFX OpenSSL 3
    (PBES2/AES-256). Ekspor dengan:
    ```
    openssl pkcs12 -export -out server.pfx -inkey server.key -in server.crt \
      -certfile ca.crt -passout pass:<PASSWORD> \
      -keypbe PBE-SHA1-3DES -certpbe PBE-SHA1-3DES -macalg sha1
    ```
    PFX OpenSSL 3 ⇒ error menyesatkan *"The specified network password is not
    correct"*.
  - ⭐ PowerShell 4.0 **tidak punya** `-KeyStorageLocation` pada
    `Import-PfxCertificate` — parameter itu membuat import gagal diam-diam.
- ⭐ Bind HTTPS lewat **http.sys** (`netsh http add sslcert`), **bukan**
  section `system.webServer/security/ssl` — section tersebut **tidak ada**
  di build IIS ini (`appcmd list config` → *Unknown config section*).
- Memasang `ca.crt` ke `Cert:\LocalMachine\Root` (klien Windows di LAN bisa
  mempercayai sertifikat server)
- ACL file untuk app pool identity: RX untuk `php\`, `app\`, `app\public\`;
  Modify untuk `logs\`, `php\tmp\`, `storage\`, `bootstrap\cache\`

### 05-deploy-app.ps1
- Ekstrak `app.zip` (source + `vendor\` + `public\build`) → `app\`
- Susun `.env` dari `.env.example`: DB, `APP_URL`,
  `LICENSE_TRUSTED_KEYS_PATH`, `LICENSE_ISSUER_PRIVATE_KEY_PATH=` (kosong)
- `php artisan key:generate --force`
- `php artisan migrate --force`
- `php artisan db:seed --class=ReferenceDataSeeder --force`
- `config:cache` / `route:cache` / `view:cache`
- Salin `web.config` (rule rewrite Laravel) → `app\public\web.config`
  - ⭐ **jangan** menambah blok `<requestFiltering>` dengan
    `allowUnlisted="false"` di `web.config`: section itu **terkunci di level
    server** (bawaan IIS) sehingga `web.config` whole-document ditolak ⇒
    front controller tidak pernah dijalankan (semua URL non-file 404).
    Gejala khasnya: *"This configuration section cannot be used at this path.
    This happens when the section is locked at a higher level."*
    Section `system.webServer/requestFiltering` **memang ADA** di build ini
    (terbukti dari `appcmd list config`), jadi masalahnya **lock level**,
    bukan section hilang.
- ACL: `storage\`, `bootstrap\cache\`, `logs\`, `php\tmp` ⇒ Modify untuk
  **IIS AppPool**; folder `license\` ⇒ **hanya** Administrators + SYSTEM

### 06-license-activate.ps1
- Pasang `trusted-keys.json` (public key penerbit) → `license\`
- ⭐ **Menolak file yang berisi private key** — server klien hanya boleh punya
  public key
- Kosongkan `LICENSE_ISSUER_PRIVATE_KEY_PATH` ⇒ server klien tidak bisa
  terbitkan kode lisensi sendiri
- `php artisan license:redeem <KODE>`
- `php artisan license:status --merchant=<id>` — status **dihitung dari
  grant bertanda tangan**, bukan dari kolom DB

### 07-verify.ps1
Menjalankan **34 pengecekan** dan mencetak `[PASS]` / `[FAIL]` / `[WARN]`:
service PostgreSQL & port loopback-only, PHP + 10 extension, status migrasi,
**status lisensi dari signed grant**, IIS (site/app pool/binding/handler
FastCGI/`scriptProcessor`), HTTP `/api/health` & `/login`, **HTTPS dengan
verifikasi rantai CA + nama host via OpenSSL**, sertifikat (thumbprint,
private key, masa berlaku), CA di Trusted Root, TLS 1.2, keamanan
(tidak ada private key di folder license/config, `trusted-keys.json`
public-key-only, `.env` tidak di `public\`, ACL file rahasia), dan Task
Scheduler.

> Hasil yang sudah terbukti di server klien:
> `RINGKASAN: PASS=34 FAIL=0 WARN=0`

### 08-scheduler.ps1
- Membuat `bat\run-schedule.cmd` & `bat\run-queue.cmd`
- Task **`Ticketing-Schedule`**: `artisan schedule:run` tiap menit (SYSTEM)
- Task **`Ticketing-Queue`**: `artisan queue:work --tries=3 --max-time=3600`
  tiap 5 menit (SYSTEM)
- Task Scheduler Windows 2012 R2 tidak punya cmdlets `New-ScheduledTask*`,
  jadi task dibuat lewat `schtasks.exe`

## 4. Tablet — dua jenis APK

| Build | Base URL | Syarat |
|:--|:--|:--|
| **Release** (produksi) | `https://192.168.2.8/` | CA internal **harus** di-install di tablet |
| **Debug** (pilot LAN) | `http://192.168.2.8:8080/` | cleartext hanya untuk build debug |

### Install CA internal di tablet (WAJIB untuk release)

1. Salin `D:\Aplikasi\Ticketing\assets\ca.crt` ke tablet
2. **Settings → Security → Encryption & credentials → Install a certificate →
   CA certificate**
3. Android 7+ hanya mempercayai CA user yang di-install manual. Itu sebabnya
   `network_security_config` build release memakai `trust-anchors: system + user`.
4. Buka `https://192.168.2.8/` di browser tablet → tidak boleh ada peringatan
   sertifikat.

> ⭐ Sertifikat dibuat dengan **SAN** (bukan CN) karena **Android mengabaikan CN**.
> SAN berisi: `IP:192.168.2.8`, `IP:127.0.0.1`, `DNS:localhost`,
> `DNS:ticketing.onsite.local`, `DNS:WIN-0TT3GEQP005`.
>
> Catatan: **.NET Framework 4.0 tidak mendukung IP-SAN** — `Invoke-WebRequest`
> ke `https://192.168.2.8` dari server akan melaporkan "Could not establish
> trust relationship" walaupun sertifikatnya benar. **Android/Conscrypt
> mendukung IP-SAN** (dibuktikan: OpenSSL di server dengan `verify_peer` +
> `verify_peer_name` → `200 {"status":"ok",...}`). Untuk tes dari Windows,
> pakai `https://localhost/` atau probe berbasis `php`.

## 5. Service & Task yang harus Running

| Service / Task | Startup | Peran |
|:--|:--|:--|
| `W3SVC` | Automatic | IIS |
| `TicketingPG` | Automatic | PostgreSQL 16 (port 5433, localhost only) |
| `Ticketing-Schedule` (Task) | — | `artisan schedule:run` tiap menit |
| `Ticketing-Queue` (Task) | — | `artisan queue:work` tiap 5 menit |

Cek cepat:

```powershell
Get-Service W3SVC, TicketingPG
schtasks /query /fo LIST | findstr Ticketing
```

## 6. Troubleshooting

Semua baris di bawah **terbukti dari eksekusi nyata**, bukan dugaan.

| Gejala | Penyebab & solusi |
|:--|:--|
| `netsh http add sslcert` → **Error 1312** | ACL `MachineKeys` rusak / profil SYSTEM kosong / PFX gagal di-import. Jalankan ulang `04-setup-iis.ps1` (sudah normalisasi ketiganya). |
| Import sertifikat → *"The specified network password is not correct"* | PFX berformat OpenSSL 3 (PBES2/AES-256) ⇒ ditolak Windows 2012 R2. Ekspor ulang **legacy 3DES/SHA1** (lihat §04). |
| Import sertifikat gagal diam-diam | PowerShell 4.0 tidak mendukung `-KeyStorageLocation`. Hapus parameter itu. |
| HTTP 500 + `<handler> scriptProcessor could not be found` | Handler FastCGI belum punya atribut `scriptProcessor`. Jalankan ulang `04-setup-iis.ps1`. |
| HTTP 500 + *"Cannot read configuration file"* (2307) | ACL `C:\inetpub\temp\apppools\TicketingAppPool` belum diberikan ke app pool identity. `04-setup-iis.ps1` sudah memperbaiki. |
| Situs tidak start (`0x80070057`) + W3SVC **1172** | `bindingInformation` salah format (harus `ip:port:host`, tanpa IP di field hostname). `04-setup-iis.ps1` sudah menormalkan. |
| `appcmd add site` → *"The identifier is not supported"* | `add site` menuntut nama **posisional**: `appcmd add site "Ticketing" /bindings:... /physicalPath:...`. Pakai saja `04-setup-iis.ps1` (bukan `appcmd`) supaya idempoten. |
| `php.ini` → `syntax error` | Komentar `#` berisi `(`, `=` atau `"` tidak diterima parser PHP. Pakai `;` dan file ASCII-only. |
| `0xC0000135 STATUS_DLL_NOT_FOUND` saat `php`/`initdb` | UCRT belum app-local. `02` & `03` sudah mengekstrak dari `.msu`. |
| `0xC0000139 STATUS_ENTRYPOINT_NOT_FOUND` | Hanya `apifwd` yang disalin; harus seluruh `amd64*` (termasuk `ucrtbase.dll`). |
| `initdb: password prompt and password file cannot be specified together` | Jangan pakai `-W` bersamaan `--pwfile`. |
| `pg_ctl -S automatic` ditolak | Gunakan `-S auto`. |
| `Could not create SSL/TLS secure channel` | TLS 1.2 belum aktif → jalankan `01-install-prereq.ps1`. |
| 403 "Lisensi belum diaktivasi" | belum redeem → `06-license-activate.ps1 -CodeFile ...` |
| 403 "Lisensi kedaluwarsa" | periode habis → terbitkan kode baru dari vendor |
| Tablet tidak bisa konek HTTPS | CA belum di-install di tablet (lihat §4) |
| `php artisan` "could not find driver" | `pdo_pgsql` belum aktif → cek `php -m` |

Log:

```powershell
Get-Content D:\Aplikasi\Ticketing\logs\php-error.log -Tail 50
Get-Content D:\Aplikasi\Ticketing\app\storage\logs\laravel.log -Tail 50
Get-Content D:\Aplikasi\Ticketing\logs\schedule.log -Tail 20
```

## 7. Yang TIDAK ada di server (batasan sengaja)

- ⛔ **Private key penerbit lisensi** — hanya di mesin vendor. Server klien
  tidak bisa menerbitkan kode sendiri.
- ⛔ **`.env` asli** di paket — dibuat di server saat deploy.
- ⛔ **`server.pfx` di paket** — sertifikat & password-nya diserahkan
  terpisah (out-of-band), seperti kode aktivasi lisensi. `04-setup-iis.ps1`
  membacanya dari `config\db-secret.txt`.
- ⛔ **Data transaksi** — paket kosong, database baru dibuat dari migrasi.
- ⛔ **Sertifikat milik klien sendiri** — untuk produksi, ganti dengan
  sertifikat CA publik milik klien (bukan CA internal pilot ini).
