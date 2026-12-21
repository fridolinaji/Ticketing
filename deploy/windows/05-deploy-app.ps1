<#
  05-deploy-app.ps1 - Deploy aplikasi Laravel ke D:\Aplikasi\Ticketing\app
  ----------------------------------------------------------------------
  Idempotent. Aman dijalankan ulang.

  - Ekstrak app.zip (source + vendor/ + public/build) ke D:\Aplikasi\Ticketing\app
  - Susun .env dari .env.example (DB, APP_URL, license path)
  - php artisan key:generate
  - php artisan migrate --force
  - php artisan db:seed (ReferenceDataSeeder)
  - cache config/route/view
  - Salin web.config (routing Laravel di IIS)
  - ACL: storage\, bootstrap\cache\, license\ (Administrators + SYSTEM + IIS AppPool)

  Parameter:
    -AppZip     path app.zip di server
    -SiteUrl    base URL aplikasi (https://IP)
#>

param(
  [string]$AppZip  = "D:\Aplikasi\Ticketing\assets\app.zip",
  [string]$SiteUrl = "https://192.168.2.8",
  [string]$LicenseCode = ""
)

# * PowerShell 4.0: stderr dari perintah native (php.exe, psql.exe, artisan)
#   dengan $ErrorActionPreference = "Stop" menjadi TERMINATING error
#   (NativeCommandError) even command-nya sukses. Karena itu policy-nya
#   "Continue" + pengecekan eksplisit (Die) di tiap langkah penting.
$ErrorActionPreference = "Continue"
$ProgressPreference = "SilentlyContinue"

$Root     = "D:\Aplikasi\Ticketing"
$AppDir   = Join-Path $Root "app"
$Php      = Join-Path $Root "php\php.exe"
$ConfDir  = Join-Path $Root "config"
$LicenseDir = Join-Path $Root "license"
$Secret   = Join-Path $ConfDir "db-secret.txt"
$LogsDir  = Join-Path $Root "logs"

function Step($m) { Write-Host ""; Write-Host "=== $m ===" -ForegroundColor Cyan }
function Ok($m)   { Write-Host "  [OK] $m" -ForegroundColor Green }
function Info($m) { Write-Host "  [i] $m" -ForegroundColor Gray }
function Warn($m) { Write-Host "  [!] $m" -ForegroundColor Yellow }
function Die($m)  { Write-Host "  [X] $m" -ForegroundColor Red; exit 1 }

function WriteFileNoBom([string]$Path, [string]$Content) {
  # * PowerShell 4.0 tidak punya Set-Content -NoNewline (baru PS 5.0).
  # Pakai .NET langsung: tanpa BOM & tanpa newline tambahan.
  $enc = New-Object System.Text.UTF8Encoding($false)
  [System.IO.File]::WriteAllText($Path, $Content, $enc)
}

function New-RandomHex([int]$bytes = 32) {
  $b = New-Object byte[] $bytes
  [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b)
  return (([System.BitConverter]::ToString($b)) -replace "-", "").ToLower()
}
function New-AppKey([int]$bytes = 32) {
  $b = New-Object byte[] $bytes
  [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b)
  return "base64:" + [System.Convert]::ToBase64String($b)
}

if (-not (Test-Path $Php)) { Die "php.exe belum ada. Jalankan 02-install-php.ps1 dulu." }
if (-not (Test-Path $Secret)) { Die "File rahasia DB belum ada. Jalankan 03-install-postgresql.ps1 dulu." }

# -- 1. Ekstrak app ----------------------------------------------------------
Step "1. Ekstrak aplikasi"
if (-not (Test-Path $AppZip)) { Die "App zip tidak ditemukan: $AppZip" }
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
# Backup .env lama bila ada
if (Test-Path (Join-Path $AppDir ".env")) {
  Copy-Item (Join-Path $AppDir ".env") (Join-Path $ConfDir ".env.backup-$stamp") -Force
  Info ".env lama dicadangkan"
}
if (Test-Path $AppDir) { Remove-Item $AppDir -Recurse -Force }
New-Item -ItemType Directory -Path $AppDir -Force | Out-Null
Info "Mengekstrak $AppZip (bisa makan waktu)..."
Add-Type -AssemblyName System.IO.Compression.FileSystem
[System.IO.Compression.ZipFile]::ExtractToDirectory($AppZip, $AppDir)
Ok "Ekstrak selesai"

if (-not (Test-Path (Join-Path $AppDir "artisan"))) { Die "artisan tidak ditemukan di $AppDir - struktur zip salah?" }
if (-not (Test-Path (Join-Path $AppDir "vendor\autoload.php"))) {
  Warn "vendor/ tidak ada - composer install akan dijalankan (butuh internet)"
} else {
  Ok "vendor/ ikut dalam paket (deploy offline)"
}
foreach ($sf in @("storage\framework\cache", "storage\framework\sessions",
                 "storage\framework\views", "storage\logs", "storage\app\public",
                 "bootstrap\cache", "license")) {
  $p = Join-Path $AppDir $sf
  if (-not (Test-Path $p)) { New-Item -ItemType Directory -Path $p -Force | Out-Null }
}
Ok "Folder runtime (storage/framework, bootstrap/cache) siap"

if (-not (Test-Path (Join-Path $AppDir "public\build"))) {
  Warn "public/build tidak ada - UI mungkin kosong"
} else {
  Ok "public/build ada"
}

# -- 2. Susun .env -----------------------------------------------------------
Step "2. Menyusun .env"
$envExample = Join-Path $AppDir ".env.example"
$envFile    = Join-Path $AppDir ".env"
if (-not (Test-Path $envExample)) { Die ".env.example tidak ada di paket" }

$sec = @{}
foreach ($line in (Get-Content $Secret)) {
  if ($line -match "^\s*#") { continue }
  if ($line -match "^([^=]+)=(.*)$") { $sec[$matches[1].Trim()] = $matches[2].Trim() }
}
$dbPass = $sec["DB_PASS"]; $dbName = $sec["DB_NAME"]; $dbUser = $sec["DB_USER"]; $dbPort = $sec["DB_PORT"]
if (-not $dbPass) { Die "DB_PASS tidak ditemukan di $Secret" }

# * Secret produksi yang DIBUTUHKAN production-guard (AppServiceProvider):
#   APP_KEY, INTERNAL_SERVICE_TOKEN (bridge/crypto-service), BRIDGE_TOKEN.
#   Dibuat sekali lalu disimpan di file rahasia server (tidak di-hardcode,
#   tidak di-commit). If missing -> di-generate acak & disimpan.
$needSecret = @{}
if (-not $sec["APP_KEY"])              { $needSecret["APP_KEY"] = New-AppKey }
if (-not $sec["INTERNAL_SERVICE_TOKEN"]) { $needSecret["INTERNAL_SERVICE_TOKEN"] = New-RandomHex 32 }
if (-not $sec["BRIDGE_TOKEN"])           { $needSecret["BRIDGE_TOKEN"] = New-RandomHex 24 }
if ($needSecret.Count -gt 0) {
  $lines2 = @()
  foreach ($l in ([System.IO.File]::ReadAllLines($Secret))) {
    if ($l -match "^\s*#" -or $l.Trim() -eq "") { $lines2 += $l; continue }
    $k = ($l -split "=", 2)[0].Trim()
    if ($needSecret.ContainsKey($k)) {
      $lines2 += ($k + "=" + $needSecret[$k]); $needSecret.Remove($k)
    } else { $lines2 += $l }
  }
  foreach ($k in $needSecret.Keys) { $lines2 += ($k + "=" + $needSecret[$k]) }
  $enc2 = New-Object System.Text.UTF8Encoding($false)
  [System.IO.File]::WriteAllLines($Secret, $lines2, $enc2)
  $acl2 = Get-Acl $Secret
  $acl2.SetAccessRuleProtection($true, $false)
  foreach ($who in @("BUILTIN\Administrators", "NT AUTHORITY\SYSTEM")) {
    [void]$acl2.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule($who, "FullControl", "Allow")))
  }
  Set-Acl -Path $Secret -AclObject $acl2
  # muat ulang ke $sec
  $sec = @{}
  foreach ($line in ([System.IO.File]::ReadAllLines($Secret))) {
    if ($line -match "^\s*#") { continue }
    if ($line -match "^([^=]+)=(.*)$") { $sec[$matches[1].Trim()] = $matches[2].Trim() }
  }
  Ok ("Secret produksi dibuat & disimpan di file rahasia: " + ($needSecret.Keys -join ", "))
} else {
  Ok "Semua secret produksi sudah ada di file rahasia"
}

$envText = Get-Content $envExample -Raw
function SetEnv($text, $key, $value) {
  # * Pakai evaluator: -replace memperlakukan '$' pada nilai sebagai
  #   group reference, sehingga password berisi '$' bisa rusak.
  $pattern = "(?m)^" + [regex]::Escape($key) + "=.*$"
  $repl    = { param($m) $key + "=" + $value }
  if ($text -match $pattern) {
    return [regex]::Replace($text, $pattern, $repl)
  }
  return $text + "`r`n" + $key + "=" + $value + "`r`n"
}
$envText = SetEnv $envText "APP_ENV" "production"
$envText = SetEnv $envText "APP_DEBUG" "false"
$envText = SetEnv $envText "APP_URL" $SiteUrl
$envText = SetEnv $envText "APP_TIMEZONE" "Asia/Jakarta"
$envText = SetEnv $envText "DB_CONNECTION" "pgsql"
$envText = SetEnv $envText "DB_HOST" "127.0.0.1"
$envText = SetEnv $envText "DB_PORT" $dbPort
$envText = SetEnv $envText "DB_DATABASE" $dbName
$envText = SetEnv $envText "DB_USERNAME" $dbUser
$envText = SetEnv $envText "DB_PASSWORD" $dbPass
$envText = SetEnv $envText "SESSION_SECURE_COOKIE" "true"
$envText = SetEnv $envText "QUEUE_CONNECTION" "database"
$envText = SetEnv $envText "CACHE_STORE" "database"
$envText = SetEnv $envText "LICENSE_TRUSTED_KEYS_PATH" "$LicenseDir\trusted-keys.json"
$envText = SetEnv $envText "LICENSE_ISSUER_KEY_ID" "k202601"
$envText = SetEnv $envText "LICENSE_ISSUER_PRIVATE_KEY_PATH" ""
$envText = SetEnv $envText "LICENSE_REQUIRE_SIGNED_GRANT" "true"
$envText = SetEnv $envText "APP_KEY" $sec["APP_KEY"]
$envText = SetEnv $envText "INTERNAL_SERVICE_TOKEN" $sec["INTERNAL_SERVICE_TOKEN"]
$envText = SetEnv $envText "BRIDGE_TOKEN" $sec["BRIDGE_TOKEN"]
$envText = SetEnv $envText "BRIDGE_URL" "http://127.0.0.1:8143"
$envText = SetEnv $envText "GATE_REQUIRE_DEVICE_TOKEN" "true"
$envText = SetEnv $envText "TLS_ENABLED" "true"
WriteFileNoBom $envFile $envText
# Batasi akses .env
$acl = Get-Acl $envFile
$acl.SetAccessRuleProtection($true, $false)
foreach ($who in @("BUILTIN\Administrators", "NT AUTHORITY\SYSTEM")) {
  $acl.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule($who, "FullControl", "Allow")))
}
Set-Acl -Path $envFile -AclObject $acl
Ok ".env dibuat (ACL Administrators+SYSTEM)"

# -- 3. APP_KEY --------------------------------------------------------------
Step "3. APP_KEY"
# * APP_KEY sudah dibuat di langkah 2 (disimpan di file rahasia), jadi
#   production-guard tidak lagi menolak. artisan key:generate TIDAK dipakai
#   karena ia akan menimpa APP_KEY tanpa izin & butuh guard lolos dulu.
Push-Location $AppDir
$keyCheck = (& $Php artisan tinker --execute="echo config('app.key') ? 'OK' : 'EMPTY';" 2>&1 | Out-String)
Pop-Location
if ($keyCheck -match "OK") { Ok "APP_KEY terbaca oleh Laravel" }
else { Warn ("APP_KEY belum terbaca: " + (($keyCheck -split "`r?`n" | Select-Object -First 3) -join " | ")) }

# -- 4. Migrasi --------------------------------------------------------------
Step "4. Migrasi database"
Push-Location $AppDir
& $Php artisan migrate --force --no-ansi
if ($LASTEXITCODE -ne 0) { Pop-Location; Die "migrate gagal" }
Pop-Location
Ok "Migrasi selesai"

# -- 5. Seeder ---------------------------------------------------------------
Step "5. Seeder data referensi"
Push-Location $AppDir
& $Php artisan db:seed --class=ReferenceDataSeeder --force --no-ansi
$seedRc = $LASTEXITCODE
Pop-Location
if ($seedRc -eq 0) { Ok "ReferenceDataSeeder selesai" }
else { Warn "Seeder keluar dengan kode $seedRc (lanjutkan, cek log)" }

# -- 6. Cache & routing -----------------------------------------------------
Step "6. Cache konfigurasi"
Push-Location $AppDir
& $Php artisan config:clear  --no-ansi | Out-Null
& $Php artisan cache:clear  --no-ansi | Out-Null
& $Php artisan view:clear   --no-ansi | Out-Null
& $Php artisan route:clear  --no-ansi | Out-Null
& $Php artisan config:cache --no-ansi
$cfgRc = $LASTEXITCODE
if ($cfgRc -eq 0) {
  & $Php artisan route:cache --no-ansi
  & $Php artisan view:cache  --no-ansi
}
Pop-Location
if ($cfgRc -eq 0) { Ok "config/route/view di-cache" } else { Warn "config:cache gagal (exit $cfgRc) - app tetap jalan tanpa cache" }

# -- 7. web.config untuk IIS ------------------------------------------------
Step "7. web.config (routing Laravel di IIS)"
$webCfg = Join-Path $Root "config\web.config"
$webDst = Join-Path $AppDir "public\web.config"
if (Test-Path $webCfg) {
  Copy-Item $webCfg $webDst -Force
  Ok "web.config disalin ke public/"
} else {
  Warn "config/web.config tidak ditemukan - rule rewrite mungkin tidak ada"
}

# -- 8. Folder yang perlu writable ------------------------------------------
Step "8. Hak akses folder"
$writable = @(
  (Join-Path $AppDir "storage"),
  (Join-Path $AppDir "bootstrap\cache"),
  $LogsDir,
  (Join-Path $Root "php\tmp")
)
foreach ($w in $writable) {
  if (-not (Test-Path $w)) { New-Item -ItemType Directory -Path $w -Force | Out-Null }
  $a = Get-Acl $w
  $a.SetAccessRuleProtection($false, $true)
  foreach ($who in @("BUILTIN\Administrators", "NT AUTHORITY\SYSTEM",
                     "IIS APPPOOL\TicketingAppPool")) {
    $a.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule($who, "Modify", "Allow")))
  }
  Set-Acl -Path $w -AclObject $a
  Info "Modify: $w"
}
Ok "Hak tulisStorage/bootstrap-cache/logs/php-tmp"

# folder license: HANYA Administrators + SYSTEM (bukan IIS AppPool!)
if (-not (Test-Path $LicenseDir)) { New-Item -ItemType Directory -Path $LicenseDir -Force | Out-Null }
$a = Get-Acl $LicenseDir
$a.SetAccessRuleProtection($true, $false)
foreach ($who in @("BUILTIN\Administrators", "NT AUTHORITY\SYSTEM")) {
  $a.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule($who, "FullControl", "Allow")))
}
Set-Acl -Path $LicenseDir -AclObject $a
Ok "Folder license dikunci (Administrators+SYSTEM saja)"

# -- 9. Ringkasan ------------------------------------------------------------
Write-Host ""
Write-Host "=== Selesai - Deploy App ===" -ForegroundColor Green
Ok "App di $AppDir"
Ok "APP_URL = $SiteUrl"
Ok "DB = $dbName@127.0.0.1:$dbPort"
Ok "Lanjut ke: 06-license-activate.ps1"
