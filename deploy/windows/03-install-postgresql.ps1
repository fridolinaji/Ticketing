<#
  03-install-postgresql.ps1 - Install PostgreSQL 16 (Windows binaries, tanpa installer EDB)
  -----------------------------------------------------------------------------------
  Idempotent. Aman dijalankan ulang.

  - Ekstrak postgresql-<ver>-windows-x64-binaries.zip ke D:\Aplikasi\Ticketing\pgsql
  - initdb dengan UTF8 + scram-sha-256, password superuser dari pwfile
  - postgresql.conf: port 5433, listen_addresses='localhost'
  - pg_hba.conf: hanya 127.0.0.1 + ::1 (TIDAK dibuka ke jaringan)
  - Daftarkan Windows service "TicketingPG" (startup automatic)
  - Buat database + user aplikasi (ticketing), password acak disimpan di file rahasia

  Catatan: password TIDAK ditulis di skrip ini. Dibuat acak di server.
#>

# * PowerShell 4.0: stderr dari perintah native (php.exe, psql.exe, artisan)
#   dengan $ErrorActionPreference = "Stop" menjadi TERMINATING error
#   (NativeCommandError) even command-nya sukses. Karena itu policy-nya
#   "Continue" + pengecekan eksplisit (Die) di tiap langkah penting.
$ErrorActionPreference = "Continue"
$ProgressPreference = "SilentlyContinue"

$Root    = "D:\Aplikasi\Ticketing"
$PgDir   = Join-Path $Root "pgsql"
$PgBin   = Join-Path $PgDir "bin"
$DataDir = Join-Path $PgDir "data"
$Assets  = Join-Path $Root "assets"
$ConfDir = Join-Path $Root "config"
$LogsDir = Join-Path $Root "logs"
$Secret  = Join-Path $ConfDir "db-secret.txt"

$Port       = 5433
$DbName     = "ticketing"
$DbUser     = "ticketing"
$ServiceName = "TicketingPG"

function Step($m) { Write-Host ""; Write-Host "=== $m ===" -ForegroundColor Cyan }
function Ok($m)   { Write-Host "  [OK] $m" -ForegroundColor Green }
function Info($m) { Write-Host "  [i] $m" -ForegroundColor Gray }
function Die($m)  { Write-Host "  [X] $m" -ForegroundColor Red; exit 1 }

function WriteFileNoBom([string]$Path, [string]$Content) {
  # * PowerShell 4.0 tidak punya Set-Content -NoNewline (baru PS 5.0).
  # Pakai .NET langsung: tanpa BOM & tanpa newline tambahan.
  $enc = New-Object System.Text.UTF8Encoding($false)
  [System.IO.File]::WriteAllText($Path, $Content, $enc)
}

if (-not (Test-Path $Root)) { Die "Root $Root belum ada. Jalankan 01-install-prereq.ps1 dulu." }

# -- 1. Ekstrak --------------------------------------------------------------
Step "1. Ekstrak PostgreSQL"
$pgctl = Join-Path $PgBin "pg_ctl.exe"
if (Test-Path $pgctl) {
  Ok "PostgreSQL sudah terpasang (skip ekstrak)"
} else {
  $zip = Get-ChildItem $Assets -Filter "postgresql-*.zip" | Select-Object -First 1
  if (-not $zip) { Die "File postgresql-*.zip tidak ditemukan di $Assets" }
  Info "Sumber: $($zip.Name) ($([math]::Round($zip.Length/1MB,1)) MB)"
  Info "Mengekstrak (bisa makan waktu 1-3 menit)..."
  $tmp = Join-Path $env:TEMP "pg_extract"
  if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }
  New-Item -ItemType Directory -Path $tmp -Force | Out-Null
  Add-Type -AssemblyName System.IO.Compression.FileSystem
  [System.IO.Compression.ZipFile]::ExtractToDirectory($zip.FullName, $tmp)
  # zip berisi folder pgsql/ di dalamnya
  $inner = Join-Path $tmp "pgsql"
  if (-not (Test-Path $inner)) { $inner = $tmp }
  if (Test-Path $PgDir) { Remove-Item $PgDir -Recurse -Force }
  Move-Item $inner $PgDir
  Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue
  if (-not (Test-Path $pgctl)) { Die "pg_ctl.exe tidak ditemukan setelah ekstrak" }
  Ok "Ekstrak selesai -> $PgDir"
}

$pgVer = (& $pgctl --version) 2>&1
Ok $pgVer

# -- 2. initdb ---------------------------------------------------------------
Step "1b. UCRT app-local untuk PostgreSQL (WAJIB di Server 2012 R2)"
# * PostgreSQL 16 juga butuh Universal CRT (api-ms-win-crt-* + ucrtbase.dll).
#   Server 2012 R2 belum punya KB2999226 => initdb gagal dengan
#   exit -1073741515 (0xC0000135 STATUS_DLL_NOT_FOUND).
#   Solusi sama seperti PHP: taruh DLL UCRT app-local di pgsql\bin.
$phpUcrtDir = Join-Path $Root "php"
$pgBin      = Join-Path $Root "pgsql\bin"
$ucrtFiles  = @()
if (Test-Path $phpUcrtDir) {
  $ucrtFiles = Get-ChildItem -Path $phpUcrtDir -Filter "*.dll" | Where-Object {
    $_.Name -eq "ucrtbase.dll" -or $_.Name -like "api-ms-win-crt-*.dll"
  }
}
if ($ucrtFiles.Count -gt 0) {
  foreach ($d in $ucrtFiles) { Copy-Item $d.FullName (Join-Path $pgBin $d.Name) -Force }
  Ok ("$($ucrtFiles.Count) DLL UCRT disalin app-local ke pgsql\bin")
} else {
  Info "DLL UCRT tidak ditemukan di folder php - lewati (mungkin sudah ada di System32)"
}
$initdbChk = Join-Path $pgBin "initdb.exe"
if (Test-Path $initdbChk) {
  $iv = (& $initdbChk --version 2>&1 | Out-String).Trim()
  if ($iv -match "initdb \(PostgreSQL\) (\d+\.\d+)") {
    Ok ("initdb jalan: PostgreSQL " + $matches[1])
  } else {
    Write-Host ("   output: " + $iv) -ForegroundColor Yellow
    Die "initdb masih tidak jalan (DLL_NOT_FOUND?) - periksa UCRT app-local"
  }
}

Step "2. initdb"
if (Test-Path (Join-Path $DataDir "PG_VERSION")) {
  Ok "Cluster sudah ada (skip initdb)"
} else {
  # Password superuser: acak, disimpan di file rahasia
  if (-not (Test-Path $Secret)) {
    $pgPass = "pg" + [guid]::NewGuid().ToString("N").Substring(0,20)
    $dbPass = "db" + [guid]::NewGuid().ToString("N").Substring(0,24)
    $content = @"
# Rahasia database Ticketing Wahana
# Dibuat otomatis oleh 03-install-postgresql.ps1
# Jangan diedit manual. Jangan pernah masuk ke git.
PG_SUPERUSER=postgres
PG_SUPERPASS=$pgPass
DB_NAME=$DbName
DB_USER=$DbUser
DB_PASS=$dbPass
DB_PORT=$Port
"@
    Set-Content -Path $Secret -Value $content -Encoding UTF8
    # Batasi akses: Administrators + SYSTEM saja
    $acl = Get-Acl $Secret
    $acl.SetAccessRuleProtection($true, $false)
    foreach ($who in @("BUILTIN\Administrators", "NT AUTHORITY\SYSTEM")) {
      $rule = New-Object Security.AccessControl.FileSystemAccessRule(
        $who, "FullControl", "Allow")
      $acl.AddAccessRule($rule)
    }
    Set-Acl -Path $Secret -AclObject $acl
    Ok "File rahasia dibuat: $Secret (ACL Administrators+SYSTEM)"
  } else {
    Ok "File rahasia sudah ada (dipakai ulang)"
  }
}

# baca rahasia
$sec = @{}
foreach ($line in (Get-Content $Secret)) {
  if ($line -match "^\s*#") { continue }
  if ($line -match "^([^=]+)=(.*)$") { $sec[$matches[1].Trim()] = $matches[2].Trim() }
}
foreach ($k in @("PG_SUPERPASS","DB_NAME","DB_USER","DB_PASS","DB_PORT")) {
  if (-not $sec.ContainsKey($k)) { Die "Kunci '$k' tidak ada di $Secret" }
}
$pgPass = $sec["PG_SUPERPASS"]
$dbPass = $sec["DB_PASS"]
$env:PGPASSWORD = $pgPass

if (-not (Test-Path (Join-Path $DataDir "PG_VERSION"))) {
  $pwFile = Join-Path $env:TEMP "pg_pw.txt"
  WriteFileNoBom $pwFile $pgPass
  Info "Menjalankan initdb (UTF8, scram-sha-256)..."
  $initdb = Join-Path $PgBin "initdb.exe"
  # * JANGAN pakai -W / --pwprompt bersamaan --pwfile:
  #   initdb: error: password prompt and password file cannot be specified together
  $p = Start-Process -FilePath $initdb `
        -ArgumentList @("-D", "`"$DataDir`"", "-U", "postgres", "-E", "UTF8",
                        "--locale=C", "-A", "scram-sha-256", "--pwfile=`"$pwFile`"") `
        -Wait -PassThru -NoNewWindow
  Remove-Item $pwFile -Force -ErrorAction SilentlyContinue
  if ($p.ExitCode -ne 0) { Die "initdb gagal, exit $($p.ExitCode)" }
  Ok "initdb selesai"
} else {
  Ok "initdb dilewati (cluster sudah ada)"
}

# -- 3. Konfigurasi ----------------------------------------------------------
Step "3. Konfigurasi postgresql.conf & pg_hba.conf"
$conf = Join-Path $DataDir "postgresql.conf"
$txt = Get-Content $conf -Raw
$txt = $txt -replace "(?m)^#?listen_addresses\s*=.*$", "listen_addresses = 'localhost'"
$txt = $txt -replace "(?m)^#?port\s*=.*$", "port = $Port"
if ($txt -notmatch "(?m)^listen_addresses") { $txt += "`r`nlisten_addresses = 'localhost'`r`n" }
if ($txt -notmatch "(?m)^port = $Port")      { $txt += "`r`nport = $Port`r`n" }
$txt = $txt -replace "(?m)^#?password_encryption\s*=.*$", "password_encryption = scram-sha-256"
$txt = $txt -replace "(?m)^#?log_timezone\s*=.*$", "log_timezone = 'Asia/Jakarta'"
$txt = $txt -replace "(?m)^#?timezone\s*=.*$", "timezone = 'Asia/Jakarta'"
WriteFileNoBom $conf $txt
Ok "postgresql.conf: port=$Port, listen=localhost, timezone=Asia/Jakarta"

$hba = Join-Path $DataDir "pg_hba.conf"
$hbaContent = @"
# TYPE  DATABASE  USER  ADDRESS         METHOD
local   all       all                    scram-sha-256
host    all       all   127.0.0.1/32     scram-sha-256
host    all       all   ::1/128          scram-sha-256
"@
WriteFileNoBom $hba $hbaContent
Ok "pg_hba.conf: hanya loopback (TIDAK dibuka ke jaringan)"

# log
$logDir = Join-Path $LogsDir "postgresql"
if (-not (Test-Path $logDir)) { New-Item -ItemType Directory -Path $logDir -Force | Out-Null }

# -- 4. Daftarkan service Windows --------------------------------------------
Step "4. Windows service"
$svc = Get-Service $ServiceName -ErrorAction SilentlyContinue
if ($svc) {
  Ok "Service '$ServiceName' sudah terdaftar"
} else {
  Info "Mendaftarkan service '$ServiceName' (startup automatic)..."
  # Redirect stdout/stderr ke file agar pesan error pg_ctl selalu terbaca.
  $so = Join-Path $env:TEMP "pgctl_out.txt"
  $se = Join-Path $env:TEMP "pgctl_err.txt"
  $o = Start-Process -FilePath $pgctl `
        -ArgumentList @("register", "-N", "`"$ServiceName`"", "-D", "`"$DataDir`"",
                        "-o", "`"-p $Port`"", "-S", "auto") `
        -Wait -PassThru -NoNewWindow -RedirectStandardOutput $so -RedirectStandardError $se
  if ($o.ExitCode -ne 0) {
    if (Test-Path $so) { Get-Content $so | ForEach-Object { Write-Host ("   " + $_) -ForegroundColor Red } }
    if (Test-Path $se) { Get-Content $se | ForEach-Object { Write-Host ("   " + $_) -ForegroundColor Red } }
    Die "pg_ctl register gagal, exit $($o.ExitCode)"
  }
  Ok "Service terdaftar"
}

if ((Get-Service $ServiceName).Status -ne "Running") {
  Info "Starting service..."
  Start-Service $ServiceName
  Start-Sleep -Seconds 5
}
$st = (Get-Service $ServiceName).Status
if ($st -ne "Running") { Die "Service tidak running (status: $st)" }
Ok "Service '$ServiceName' Running (port $Port)"

# -- 5. Verifikasi koneksi + buat DB/user aplikasi --------------------------
Step "5. Database & user aplikasi"
$psql = Join-Path $PgBin "psql.exe"
$ready = $false
for ($i = 0; $i -lt 20; $i++) {
  & $psql -h 127.0.0.1 -p $Port -U postgres -d postgres -tAc "SELECT 1" 2>&1 | Out-Null
  if ($LASTEXITCODE -eq 0) { $ready = $true; break }
  Start-Sleep -Seconds 2
}
if (-not $ready) { Die "Tidak bisa konek ke PostgreSQL di 127.0.0.1:$Port" }
Ok "Koneksi superuser OK"

$dbExists = & $psql -h 127.0.0.1 -p $Port -U postgres -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='$DbName'"
if ($dbExists -eq "1") {
  Ok "Database '$DbName' sudah ada"
} else {
  & $psql -h 127.0.0.1 -p $Port -U postgres -d postgres -c "CREATE DATABASE $DbName ENCODING 'UTF8' TEMPLATE template0 LC_COLLATE 'C' LC_CTYPE 'C'" 2>&1 | Out-Null
  if ($LASTEXITCODE -ne 0) { Die "Gagal membuat database $DbName" }
  Ok "Database '$DbName' dibuat"
}

$userSql = @"
DO `$`$
BEGIN
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = '$DbUser') THEN
    CREATE ROLE $DbUser LOGIN PASSWORD '$dbPass';
  ELSE
    ALTER ROLE $DbUser WITH LOGIN PASSWORD '$dbPass';
  END IF;
END
`$`$;
"@
$userSql | & $psql -h 127.0.0.1 -p $Port -U postgres -d postgres -q 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) { Die "Gagal membuat/ubah user $DbUser" }
Ok "User '$DbUser' siap (password diset ulang)"

& $psql -h 127.0.0.1 -p $Port -U postgres -d postgres -c "GRANT ALL PRIVILEGES ON DATABASE $DbName TO $DbUser" 2>&1 | Out-Null
Ok "Grant ALL pada database $DbName"

# * PostgreSQL 15+ tidak lagi memberi hak tulis schema 'public' ke PUBLIC.
#   Akibatnya user aplikasi GAGAL saat migrate:
#     SQLSTATE[42501]: Insufficient privilege: permission denied for schema public
#   Fix: cabut hak PUBLIC lalu beri CREATE/USAGE khusus ke user aplikasi.
$grantSql = @"
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO $DbUser;
ALTER SCHEMA public OWNER TO $DbUser;
"@
$grantSql | & $psql -h 127.0.0.1 -p $Port -U postgres -d $DbName -q 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) { Die "Gagal memberi hak CREATE pada schema public ke $DbUser" }
Ok "Hak CREATE schema public diberikan ke $DbUser (PostgreSQL 15+)"

# Uji benar-benar bisa membuat tabel di schema public
$env:PGPASSWORD = $dbPass
$tryCreate = & $psql -h 127.0.0.1 -p $Port -U $DbUser -d $DbName -tAc "CREATE TABLE IF NOT EXISTS _perm_probe(id int); DROP TABLE IF EXISTS _perm_probe; SELECT 'CAN_CREATE';" 2>&1
if ($tryCreate -match "CAN_CREATE") { Ok "Uji CREATE TABLE di schema public: LOLOS" }
else { Die "User $DbUser masih tidak bisa CREATE TABLE: $tryCreate" }

# -- 6. Uji login dengan user aplikasi --------------------------------------
Step "6. Uji login user aplikasi"
$env:PGPASSWORD = $dbPass
$test = & $psql -h 127.0.0.1 -p $Port -U $DbUser -d $DbName -tAc "SELECT current_user, current_database()" 2>&1
if ($LASTEXITCODE -eq 0) {
  Ok "Login '$DbUser' ke '$DbName' OK -> $test"
} else {
  Die "User aplikasi tidak bisa login (password/pg_hba salah)"
}
$env:PGPASSWORD = $null

Write-Host ""
Write-Host "=== Selesai - PostgreSQL ===" -ForegroundColor Green
Ok "$pgVer di $PgDir"
Ok "Port $Port (localhost only)"
Ok "DB '$DbName' / user '$DbUser'"
Ok "Rahasia tersimpan di $Secret"
Write-Host "Lanjut ke: 04-setup-iis.ps1" -ForegroundColor Green
