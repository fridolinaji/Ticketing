<#
  10-patch-backend-gate.ps1 - Terapkan patch backend (Gate key ceremony) ke
  aplikasi yang SUBERHENTI di server klien.

  Pola: verify -> backup -> change -> audit -> verify
  (shared-hosting-ops). Kalau verifikasi gagal => ROLLBACK otomatis.

  Dijalankan DI SERVER (lewat SSH), bukan dari WSL.

  Parameter:
    -PatchZip   Path ke zip berisi file-file yang akan ditimpa.
                Struktur di dalam zip: patch/<path relatif terhadap app dir>
    -AppDir     Root aplikasi (default D:\Aplikasi\Ticketing\app)
    -Root       Root instalasi
    -PoolName   Nama IIS AppPool
    -SiteUrl    URL untuk verifikasi HTTP
#>
param(
  [Parameter(Mandatory = $true)][string]$PatchZip,
  [string]$Root     = "D:\Aplikasi\Ticketing",
  [string]$AppDir   = "",
  [string]$PoolName = "TicketingAppPool",
  # ⭐ WAJIB `https://localhost`, BUKAN `https://ticketing.onsite.local`.
  # DNS `ticketing.onsite.local` TIDAK resolve dari dalam server (hanya dari
  # luar lewat Tailscale) ⇒ `Invoke-WebRequest` di langkah verifikasi GAGAL
  # ⇒ skrip think "verifikasi gagal" ⇒ ROLLBACK PADAHAL patch-nya benar.
  # Site "Ticketing" punya binding `https/*:443:` (tanpa host) ⇒ localhost aman.
  [string]$SiteUrl  = "https://localhost"
)

$ErrorActionPreference = "Continue"
$ProgressPreference    = "SilentlyContinue"

if (-not $AppDir) { $AppDir = Join-Path $Root "app" }
$Php     = Join-Path $Root "php\php.exe"
$ConfDir = Join-Path $Root "config"
$Secret  = Join-Path $ConfDir "db-secret.txt"
$PgBin   = Join-Path $Root "pgsql\bin"
$Stamp   = Get-Date -Format "yyyyMMdd-HHmmss"
$Backup  = Join-Path $Root ("backup\backend-patch-" + $Stamp)

function Step($m) { Write-Host ""; Write-Host "=== $m ===" -ForegroundColor Cyan }
function Ok($m)   { Write-Host "  [OK] $m" -ForegroundColor Green }
function Info($m) { Write-Host "  [i] $m" -ForegroundColor Gray }
function Warn($m) { Write-Host "  [!] $m" -ForegroundColor Yellow }
function Die($m)  { Write-Host "  [X] $m" -ForegroundColor Red; exit 1 }

# ── 0. PRE-FLIGHT ────────────────────────────────────────────────────────
Step "0. Pre-flight"
if (-not (Test-Path $AppDir)) { Die "AppDir tidak ada: $AppDir" }
if (-not (Test-Path $PatchZip)) { Die "Patch zip tidak ada: $PatchZip" }
if (-not (Test-Path $Php)) { Die "PHP tidak ada: $Php" }
Ok "AppDir  : $AppDir"
Ok "PHP     : $Php"

$sec = @{}
if (Test-Path $Secret) {
  foreach ($line in Get-Content $Secret) {
    if ($line -match "^([^=]+)=(.*)$") { $sec[$matches[1].Trim()] = $matches[2].Trim() }
  }
}
$dbPass = $sec["DB_PASS"]; $dbName = $sec["DB_NAME"]; $dbUser = $sec["DB_USER"]; $dbPort = $sec["DB_PORT"]
if (-not $dbName) { Die "db-secret.txt tidak punya DB_NAME" }
Ok "DB      : $dbName (port $dbPort, user $dbUser)"

# Daftar file yang akan ditimpa (path relatif terhadap AppDir)
$Targets = @(
  "app\Http\Controllers\Api\Gate\GateController.php",
  "app\Http\Middleware\AuthenticateDevice.php",
  "app\Models\DeviceCredential.php",
  "app\Services\Device\DevicePairingService.php",
  "app\Services\Gate\DeviceKeyService.php"
)
foreach ($t in $Targets) {
  if (-not (Test-Path (Join-Path $AppDir $t))) { Die "File target tidak ada (deploy tidak sinkron): $t" }
}
Ok "Semua $($Targets.Count) file target ada"

# ── 1. BACKUP ────────────────────────────────────────────────────────────
Step "1. Backup"
New-Item -ItemType Directory -Force -Path $Backup | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $Backup "files") | Out-Null

# 1a. Backup file yang akan ditimpa
foreach ($t in $Targets) {
  $dest = Join-Path (Join-Path $Backup "files") $t
  New-Item -ItemType Directory -Force -Path (Split-Path $dest) | Out-Null
  Copy-Item (Join-Path $AppDir $t) $dest -Force
}
Ok "Backup file -> $Backup\files"

# 1b. Backup database
$pgDump = Join-Path $PgBin "pg_dump.exe"
$dumpFile = Join-Path $Backup ("db-" + $dbName + "-" + $Stamp + ".sql")
$env:PGPASSWORD = $dbPass
$dumpOk = $false
if (Test-Path $pgDump) {
  & $pgDump -h 127.0.0.1 -p $dbPort -U $dbUser -d $dbName -F p -f $dumpFile 2>&1 | Out-String | Write-Host
  if ($LASTEXITCODE -eq 0 -and (Test-Path $dumpFile) -and ((Get-Item $dumpFile).Length -gt 0)) {
    $dumpOk = $true
  }
} else {
  Warn "pg_dump.exe tidak ditemukan di $PgBin"
}
if (-not $dumpOk) { Die "Backup DB GAGAL -> jangan lanjut (Hard Rule 12)" }
Ok ("Backup DB -> {0} ({1:N0} byte)" -f $dumpFile, (Get-Item $dumpFile).Length)

# ── 2. CHANGE ────────────────────────────────────────────────────────────
Step "2. Terapkan patch"
$extractDir = Join-Path $Backup "extract"
New-Item -ItemType Directory -Force -Path $extractDir | Out-Null
Add-Type -AssemblyName System.IO.Compression.FileSystem
[System.IO.Compression.ZipFile]::ExtractToDirectory($PatchZip, $extractDir)
Ok "Patch diekstrak"

$srcRoot = Join-Path $extractDir "patch"
if (-not (Test-Path $srcRoot)) { $srcRoot = $extractDir }   # fallback: tanpa folder patch/

$applied = 0
foreach ($t in $Targets) {
  $src = Join-Path $srcRoot $t
  if (-not (Test-Path $src)) { Die "File patch tidak ada di zip: $t" }

  # 2a. syntax check SEBELUM menimpa (php -l) => file rusak tidak pernah sampai produksi
  $lint = (& $Php -l $src 2>&1 | Out-String).Trim()
  if ($LASTEXITCODE -ne 0) { Die "Syntax error di $t =>$lint" }

  Copy-Item $src (Join-Path $AppDir $t) -Force
  $applied++
}
Ok "$applied file ditimpa"

# ── 3. CACHE + APPPOOL ───────────────────────────────────────────────────
Step "3. Clear cache + restart AppPool"
Push-Location $AppDir
foreach ($cmd in @("cache:clear", "config:clear", "route:clear", "view:clear")) {
  $out = (& $Php "artisan" $cmd 2>&1 | Out-String).Trim()
  if ($LASTEXITCODE -ne 0) { Warn "artisan ${cmd}: $out" } else { Ok "artisan $cmd" }
}
Pop-Location

# opcache.validate_timestamps=0 => WAJIB recycle AppPool supaya opcode lama hilang
$appcmd = Join-Path $env:windir "system32\inetsrv\appcmd.exe"
if (Test-Path $appcmd) {
  & $appcmd recycle apppool /apppool.name:$PoolName 2>&1 | Out-String | Write-Host
  Start-Sleep -Seconds 3
  $state = (& $appcmd list apppool $PoolName /text:state 2>&1 | Out-String).Trim()
  if ($state -eq "Started") { Ok "AppPool $PoolName recycled, state=$state" }
  else { Die "AppPool $PoolName state=$state" }
} else {
  Warn "appcmd.exe tidak ditemukan - AppPool tidak di-recycle (opcache mungkin masih pakai kode lama)"
}

# ── 4. VERIFY ────────────────────────────────────────────────────────────
Step "4. Verifikasi"
$fail = $false

# 4a. sintaks file di server
foreach ($t in $Targets) {
  $lint = (& $Php -l (Join-Path $AppDir $t) 2>&1 | Out-String).Trim()
  if ($LASTEXITCODE -ne 0) { $fail = $true; Write-Host "  [X] $t => $lint" -ForegroundColor Red }
  else { Ok "php -l $t" }
}

# 4b. halaman web hidup
try {
  $r = Invoke-WebRequest -Uri "$SiteUrl/login" -UseBasicParsing -TimeoutSec 20
  if ($r.StatusCode -eq 200) { Ok "GET /login => 200" } else { $fail = $true; Warn "GET /login => $($r.StatusCode)" }
} catch {
  $fail = $true; Write-Host "  [X] GET /login gagal: $($_.Exception.Message)" -ForegroundColor Red
}

# 4c. device.auth masih hidup: tanpa token => 401 (bukan 500)
try {
  $r = Invoke-WebRequest -Uri "$SiteUrl/dolan/v1/gate/sync" -Method POST `
       -ContentType "application/json" -Body "{}" -UseBasicParsing -TimeoutSec 20
  if ($r.StatusCode -eq 401) { Ok "POST /gate/sync tanpa token => 401 (device.auth hidup)" }
  else { $fail = $true; Warn "POST /gate/sync tanpa token => $($r.StatusCode) (harus 401)" }
} catch {
  $code = $_.Exception.Response.StatusCode.value__
  if ($code -eq 401) { Ok "POST /gate/sync tanpa token => 401 (device.auth hidup)" }
  else { $fail = $true; Write-Host "  [X] device.auth => $code" -ForegroundColor Red }
}

# 4d. token SALAH => 401 (perilaku fail-closed BARU). Dulu bisa lolos 200.
try {
  $r = Invoke-WebRequest -Uri "$SiteUrl/dolan/v1/gate/sync" -Method POST `
       -ContentType "application/json" -Body '{"sn":"PROBE-SN-TIDAK-ADA","debug_token":"token-salah-total"}' `
       -UseBasicParsing -TimeoutSec 20
  if ($r.StatusCode -eq 200) {
    $fail = $true
    Write-Host "  [X] token salah => 200 (fail-closed BARU belum aktif!)" -ForegroundColor Red
  } else {
    Ok "token salah => $($r.StatusCode) (fail-closed aktif)"
  }
} catch {
  $code = $_.Exception.Response.StatusCode.value__
  if ($code -eq 401) { Ok "token salah => 401 (fail-closed aktif)" }
  elseif ($code -eq 200) { $fail = $true; Write-Host "  [X] token salah => 200 (fail-closed belum aktif!)" -ForegroundColor Red }
  else { $fail = $true; Write-Host "  [X] token salah => $code" -ForegroundColor Red }
}

# ── 5. ROLLBACK / LAPORAN ────────────────────────────────────────────────
if ($fail) {
  Step "5. ROLLBACK (verifikasi gagal)"
  foreach ($t in $Targets) {
    $src = Join-Path (Join-Path $Backup "files") $t
    if (Test-Path $src) { Copy-Item $src (Join-Path $AppDir $t) -Force }
  }
  Push-Location $AppDir
  & $Php "artisan" "cache:clear" 2>&1 | Out-Null
  Pop-Location
  if (Test-Path $appcmd) { & $appcmd recycle apppool /apppool.name:$PoolName 2>&1 | Out-Null }
  Write-Host ""
  Write-Host "ROLLBACK SELESAI. File dikembalikan dari $Backup" -ForegroundColor Yellow
  Write-Host "Backup DB tetap ada di: $dumpFile" -ForegroundColor Gray
  exit 2
}

Step "5. Berhasil"
Ok "Backup  : $Backup"
Ok "Dump DB : $dumpFile"
Ok "Deploy patch Gate key ceremony SELESAI"
exit 0
