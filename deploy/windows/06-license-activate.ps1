<#
  06-license-activate.ps1 - Aktivasi lisensi di server klien
  -----------------------------------------------------------------
  Idempotent.

  - Pasang public key penerbit (trusted-keys.json) ke folder license/
    dengan ACL Administrators+SYSTEM saja (IIS AppPool TIDAK boleh bisa tulis)
  - Redeem kode aktivasi lewat `php artisan license:redeem` (bukan via web)
  - Verifikasi hasilnya dengan `php artisan license:status`

  Parameter:
    -Code     kode aktivasi (LIC1....). Kosongkan untuk hanya pasang key.
    -KeyFile  path trusted-keys.json di server
#>

param(
  [string]$Code    = "",
  [string]$CodeFile = "",
  [string]$KeyFile = "D:\Aplikasi\Ticketing\assets\trusted-keys.json",
  [string]$PoolName = "TicketingAppPool"
)

# * PowerShell 4.0: stderr dari perintah native (php.exe, psql.exe, artisan)
#   dengan $ErrorActionPreference = "Stop" menjadi TERMINATING error
#   (NativeCommandError) even command-nya sukses. Karena itu policy-nya
#   "Continue" + pengecekan eksplisit (Die) di tiap langkah penting.
$ErrorActionPreference = "Continue"
$ProgressPreference = "SilentlyContinue"

$Root      = "D:\Aplikasi\Ticketing"
$AppDir    = Join-Path $Root "app"
$Php       = Join-Path $Root "php\php.exe"
$LicenseDir = Join-Path $Root "license"
$Target    = Join-Path $LicenseDir "trusted-keys.json"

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

if (-not (Test-Path $Php)) { Die "php.exe belum ada. Jalankan 02-install-php.ps1 dulu." }
if (-not (Test-Path (Join-Path $AppDir "artisan"))) { Die "Aplikasi belum ter-deploy. Jalankan 05-deploy-app.ps1 dulu." }

# -- 1. Public key penerbit --------------------------------------------------
Step "1. Public key penerbit (sumber kebenaran status lisensi)"
if (-not (Test-Path $LicenseDir)) { New-Item -ItemType Directory -Path $LicenseDir -Force | Out-Null }

if (Test-Path $KeyFile) {
  Copy-Item $KeyFile $Target -Force
  Ok "trusted-keys.json disalin: $Target"
} else {
  Warn "File $KeyFile tidak ditemukan di server"
  if (-not (Test-Path $Target)) { Die "trusted-keys.json tidak ada - lisensi tidak bisa diverifikasi" }
  Ok "trusted-keys.json sudah ada (dipakai ulang)"
}

# * JAMINAN: file ini hanya boleh berisi PUBLIC key, tidak boleh private key.
$raw = Get-Content $Target -Raw
if ($raw -match "BEGIN (RSA )?PRIVATE KEY") {
  Die "[!] FILE BERISI PRIVATE KEY! Ditolak. Server klien hanya boleh punya public key."
}
Ok "Verifikasi: tidak ada private key di dalam file"

# ⭐ ACL: Administrators + SYSTEM = FullControl, AppPool = READ-ONLY.
#   AppPool WAJIB bisa BACA trusted-keys.json — file ini adalah sumber
#   kebenaran verifikasi grant lisensi (LicenseGuard -> TrustedKeyStore).
#   Kalau AppPool tidak punya RX, is_readable() = false => TrustedKeyStore
#   fail-closed => SEMUA grant ditolak => status lisensi = 'invalid' =>
#   middleware license memblokir semua endpoint tulis (device pun).
#   Dulu folder 'license' hanya diberi Administrators+SYSTEM (ACL file punya
#   SID service lain, tapi AppPool tetap tidak bisa traverse folder induk).
#   Yang TIDAK boleh: AppPool punya WRITE (bisa ganti public key).
$acl = Get-Acl $Target
$acl.SetAccessRuleProtection($true, $false)
foreach ($who in @("BUILTIN\Administrators", "NT AUTHORITY\SYSTEM")) {
  $acl.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule($who, "FullControl", "Allow")))
}
$acl.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule(
  "IIS AppPool\$PoolName", "ReadAndExecute", "Allow")))
Set-Acl -Path $Target -AclObject $acl
Ok "ACL: Administrators + SYSTEM (F) + IIS AppPool\$PoolName (RX, tanpa write)"

# ⭐ Folder induk juga harus bisa di-TRAVERSE oleh AppPool, kalau tidak
#   file di dalamnya tidak bisa dibaca meski ACL file-nya benar.
$dirAcl = Get-Acl $LicenseDir
$dirAcl.SetAccessRuleProtection($true, $false)
foreach ($who in @("BUILTIN\Administrators", "NT AUTHORITY\SYSTEM")) {
  $dirAcl.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule($who, "FullControl", "Allow")))
}
$dirAcl.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule(
  "IIS AppPool\$PoolName", "ReadAndExecute", "Allow")))
Set-Acl -Path $LicenseDir -AclObject $dirAcl
Ok "ACL folder ${LicenseDir}: AppPool RX (traverse + baca)"

# Verifikasi faktual: AppPool harus bisa membaca file public key.
try {
  $probe = [System.IO.File]::ReadAllText($Target)
  if ($probe -match "BEGIN (RSA )?PRIVATE KEY") { Die "[!] trusted-keys.json berisi private key" }
  Ok "Verifikasi: trusted-keys.json terbaca & hanya berisi public key"
} catch {
  Die "[!] trusted-keys.json tidak bisa dibaca: $($_.Exception.Message)"
}

# pastikan .env menunjuk ke file ini
$envFile = Join-Path $AppDir ".env"
if (Test-Path $envFile) {
  $envText = Get-Content $envFile -Raw
  if ($envText -notmatch "(?m)^LICENSE_TRUSTED_KEYS_PATH=$([regex]::Escape($Target))$") {
    $envText = $envText -replace "(?m)^LICENSE_TRUSTED_KEYS_PATH=.*$", "LICENSE_TRUSTED_KEYS_PATH=$Target"
    WriteFileNoBom $envFile $envText
    Ok ".env diperbarui: LICENSE_TRUSTED_KEYS_PATH=$Target"
  } else {
    Ok ".env sudah menunjuk ke file yang benar"
  }
  # kosongkan path private key penerbit (server klien TIDAK boleh punya)
  if ($envText -match "(?m)^LICENSE_ISSUER_PRIVATE_KEY_PATH=.+$") {
    $envText = $envText -replace "(?m)^LICENSE_ISSUER_PRIVATE_KEY_PATH=.*$", "LICENSE_ISSUER_PRIVATE_KEY_PATH="
    WriteFileNoBom $envFile $envText
    Ok "LICENSE_ISSUER_PRIVATE_KEY_PATH dikosongkan (server klien tak bisa terbitkan kode)"
  }
}

# -- 1b. Probe: apakah IIS AppPool (bukan admin) bisa baca trusted-keys? ----
# ⭐⭐ INI GERBANG YANG SELAMA INI HILANG.
#   `php artisan license:status` (CLI) berjalan sebagai Administrator ⇒ HANYA
#   CLI yang bisa baca file ⇒ hasil "active" TIDAK membuktikan web bisa baca.
#   Panel admin berjalan sebagai IIS AppPool\TicketingAppPool. Kalau AppPool
#   tidak bisa traverse folder `license\` ⇒ is_readable() = false ⇒
#   TrustedKeyStore fail-closed ⇒ SEMUA kode aktivasi ditolak dengan
#   "tanda tangan tidak cocok", dan status lisensi jadi 'invalid' ⇒ semua
#   endpoint tulis (top-up/deduct) diblokir.
#
#   Cara verifikasi yang benar: taruh probe PHP di `public/` lalu FETCH lewat
#   HTTP ⇒ dieksekusi IIS dengan identity AppPool (bukan shell admin).
#   Probe hanya membaca public key & dihapus segera setelah dipakai.
Step "1b. Probe keterbacaan oleh IIS AppPool"
$probeFile = Join-Path $AppDir "public\_license_probe.php"
$probeTpl = @'
<?php
header('Content-Type: application/json');
$path = '__PATH__';
$out = array(
    'php_user' => (function_exists('get_current_user') && get_current_user() !== '') ? get_current_user() : 'unknown',
    'path'     => $path,
    'exists'   => is_file($path),
    'readable' => is_readable($path),
    'keys'     => array(),
);
if ($out['readable']) {
    $raw = @file_get_contents($path);
    $j = json_decode((string) $raw, true);
    if (is_array($j) && isset($j['keys']) && is_array($j['keys'])) {
        foreach ($j['keys'] as $k) {
            if (isset($k['key_id'])) { $out['keys'][] = (string) $k['key_id']; }
        }
    }
}
echo json_encode($out);
'@
$probeResult = $null
try {
    $enc = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($probeFile, $probeTpl.Replace('__PATH__', $Target.Replace('\','\\')), $enc)
    [System.Net.ServicePointManager]::SecurityProtocol = [System.Net.SecurityProtocolType]::Tls12 -bor [System.Net.SecurityProtocolType]::Tls11
    [System.Net.ServicePointManager]::ServerCertificateValidationCallback = { $true }
    foreach ($probeUrl in @("https://127.0.0.1/_license_probe.php", "http://127.0.0.1:8080/_license_probe.php")) {
        try {
            $r = Invoke-WebRequest -Uri $probeUrl -UseBasicParsing -TimeoutSec 20
            $probeResult = $r.Content | ConvertFrom-Json
            break
        } catch { }
    }
} catch { }
finally {
    if (Test-Path $probeFile) { Remove-Item $probeFile -Force -ErrorAction SilentlyContinue }
}
if ($probeResult -eq $null) {
    Warn "Probe AppPool tidak bisa dijalankan (web tidak merespons) - keterbacaan trusted-keys TIDAK terverifikasi"
} elseif ($probeResult.readable -eq $true) {
    Ok ("AppPool bisa baca trusted-keys.json (user '" + $probeResult.php_user + "', keys: " + (($probeResult.keys) -join ",") + ")")
} else {
    Die ("AppPool TIDAK bisa membaca " + $Target + " (user '" + $probeResult.php_user + "').`n" +
         "  => TrustedKeyStore fail-closed => SEMUA kode aktivasi ditolak dan`n" +
         "     semua endpoint tulis diblokir. Perbaiki ACL (IIS AppPool\${PoolName} butuh RX)`n" +
         "     pada folder license\ DAN file trusted-keys.json, lalu ulangi.")
}

# -- 2. Redeem kode ----------------------------------------------------------
# * -CodeFile: baca kode dari file (disarankan) supaya kode aktivasi tidak
#   muncul di command line / log.
if ($CodeFile -ne "") {
  if (-not (Test-Path $CodeFile)) { Die "File kode tidak ditemukan: $CodeFile" }
  $Code = ([System.IO.File]::ReadAllText($CodeFile)).Trim()
  # * PowerShell 4.0 tidak bisa parse "$($x.Y)" di dalam string berkurung.
  Info ("Kode dibaca dari file ({0} karakter)" -f $Code.Length)
}
if ($Code -ne "") {
  Step "2. Redeem kode aktivasi"
  Push-Location $AppDir
  $redeemOut = (& $Php artisan license:redeem $Code --no-ansi 2>&1 | Out-String)
  $rc = $LASTEXITCODE
  Pop-Location
  # * Mask kode di output supaya tidak bocor ke log/transkrip.
  $safe = $redeemOut -replace [regex]::Escape($Code), "<KODE-DISEMASK>"
  Write-Host $safe.Trim()
  if ($rc -ne 0) {
    Die "Redeem gagal (exit $rc). Cek kode & logs license_events."
  }
  Ok "Kode berhasil diredeem"
} else {
  Warn "Parameter -Code kosong - hanya public key yang dipasang (tanpa redeem)"
}

# -- 3. Verifikasi status ---------------------------------------------------
Step "3. Status lisensi"
Push-Location $AppDir
& $Php artisan license:status --no-ansi
$rc = $LASTEXITCODE
Pop-Location
Ok "license:status keluar dengan kode $rc"

Write-Host ""
Write-Host "=== Selesai - Lisensi ===" -ForegroundColor Green
Ok "Public key di $Target"
if ($Code -ne "") { Ok "Kode diredeem" }
Write-Host "Lanjut ke: 07-verify.ps1" -ForegroundColor Green
