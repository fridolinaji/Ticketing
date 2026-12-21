<#
  01-install-prereq.ps1 - Prasyarat Windows untuk Ticketing Wahana
  ------------------------------------------------------------------
  Idempotent. Aman dijalankan ulang.

  Yang dilakukan:
    1. Membuat struktur folder di D:\Aplikasi\Ticketing
    2. Install VC++ 2015-2022 x64 (wajib untuk PHP 8.4 / PostgreSQL 16)
    3. Install modul IIS URL Rewrite 2.1 (wajib untuk routing Laravel)
    4. Mengaktifkan TLS 1.2 di registry .NET (PowerShell 4.0 default-nya
       hanya TLS 1.0 => Invoke-WebRequest ke HTTPS gagal)

  Cara pakai:
    powershell -NoProfile -ExecutionPolicy Bypass -File 01-install-prereq.ps1
#>

$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

$Root      = "D:\Aplikasi\Ticketing"
$AssetsDir = Join-Path $Root "assets"
$LogsDir   = Join-Path $Root "logs"

function Step($m) { Write-Host ""; Write-Host "=== $m ===" -ForegroundColor Cyan }
function Ok($m)   { Write-Host "  [OK] $m" -ForegroundColor Green }
function Info($m) { Write-Host "  [i] $m" -ForegroundColor Gray }
function Warn($m) { Write-Host "  [!] $m" -ForegroundColor Yellow }
function Die($m)  { Write-Host "  [X] $m" -ForegroundColor Red; exit 1 }

# -- 0. Butuh admin ----------------------------------------------------------
$id = [Security.Principal.WindowsIdentity]::GetCurrent()
$pr = New-Object Security.Principal.WindowsPrincipal($id)
if (-not $pr.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
  Die "Harus dijalankan sebagai Administrator"
}
Ok "Hak Administrator OK (user $($id.Name))"

# -- 1. Struktur folder ------------------------------------------------------
Step "1. Struktur folder"
foreach ($d in @($Root, $AssetsDir, $LogsDir,
                 (Join-Path $Root "app"),
                 (Join-Path $Root "php"),
                 (Join-Path $Root "pgsql"),
                 (Join-Path $Root "license"),
                 (Join-Path $Root "scripts"),
                 (Join-Path $Root "config"),
                 (Join-Path $Root "php\tmp"))) {
  if (-not (Test-Path $d)) { New-Item -ItemType Directory -Path $d -Force | Out-Null }
  Info $d
}
Ok "Struktur folder siap"

# -- 2. TLS 1.2 di registry .NET --------------------------------------------
Step "2. Aktifkan TLS 1.2 (.NET / PowerShell 4.0)"
$tlsClient = "HKLM:\SYSTEM\CurrentControlSet\Control\SecurityProviders\SCHANNEL\Protocols\TLS 1.2\Client"
$sysTls    = "HKLM:\SOFTWARE\Wow6432Node\Microsoft\NET Framework\v4.0.30319\SystemDefaultTlsVersions"
foreach ($p in @($tlsClient, $sysTls)) { if (-not (Test-Path $p)) { New-Item -Path $p -Force | Out-Null } }
Set-ItemProperty -Path $tlsClient -Name "Enabled" -Value 1 -Type DWord
Set-ItemProperty -Path $tlsClient -Name "DisabledByDefault" -Value 0 -Type DWord
Set-ItemProperty -Path $sysTls -Name "SystemDefaultTlsVersions" -Value 0x20000 -Type DWord
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
Ok "TLS 1.2 aktif (registry permanen)"

# -- 3. VC++ 2015-2022 x64 ---------------------------------------------------
Step "3. VC++ 2015-2022 x64 Redistributable"
$vc = Join-Path $AssetsDir "vc_redist.x64.exe"
if (-not (Test-Path $vc)) { Die "File tidak ditemukan: $vc  (harus di-upload lebih dulu)" }

# Sudah terinstall? cek versi di registry
$vcInstalled = (Get-ItemProperty "HKLM:\SOFTWARE\Microsoft\VisualStudio\14.0\VC\Runtimes\x64" -ErrorAction SilentlyContinue).Version
if ($vcInstalled) {
  Ok "VC++ x64 sudah terpasang (versi $vcInstalled)"
} else {
  Info "Menginstal (diam, /qn)..."
  $p = Start-Process -FilePath $vc -ArgumentList "/install /quiet /norestart" -Wait -PassThru
  # 0=success, 3010=success reboot required, 1638=already newer
  if ($p.ExitCode -in @(0, 3010, 1638)) {
    Ok "VC++ terpasang (exit $($p.ExitCode))"
  } else {
    Die "Instalasi VC++ gagal, exit code $($p.ExitCode)"
  }
}
$vcAfter = (Get-ItemProperty "HKLM:\SOFTWARE\Microsoft\VisualStudio\14.0\VC\Runtimes\x64" -ErrorAction SilentlyContinue).Version
if (-not $vcAfter) { Die "Verifikasi VC++ gagal: entri registry tidak muncul" }
Ok "Verifikasi registry: VC++ x64 versi $vcAfter"

# -- 4. Fitur IIS (harus SEBELUM URL Rewrite) ---------------------------------
# * URL Rewrite 2.1 punya LaunchCondition:
#     "The IIS 7.0 CoreWebEngine and W3SVC features must be installed"
#   -> kalau IIS belum ada, msiexec keluar 1603.
Step "4. Fitur IIS (CoreWebEngine + W3SVC)"
$feats = @("Web-Server","Web-CGI","Web-Static-Content","Web-Default-Doc",
           "Web-Http-Errors","Web-Net-Ext45")
$need = @()
foreach ($f in $feats) {
  # * Server 2012 R2 tidak punya semua nama feature (mis. Web-Https).
  #   Hanya feature yang BENAR-BENAR ada yang diinstal.
  $wf = Get-WindowsFeature -Name $f -ErrorAction SilentlyContinue
  if (-not $wf) { Warn "Feature '$f' tidak dikenal di OS ini - dilewati"; continue }
  if ($wf.InstallState -ne "Installed") { $need += $f }
}
if ($need.Count -gt 0) {
  Info ("Menginstal: " + ($need -join ", "))
  $r = Install-WindowsFeature -Name $need -IncludeManagementTools -ErrorAction Stop
  if ($r.RestartNeeded -eq "Yes") { Warn "Restart dibutuhkan untuk Apply feature (lanjutkan, restart nanti bila diminta)." }
  Ok "Fitur IIS terpasang"
} else {
  Ok "Semua fitur IIS sudah terpasang"
}
foreach ($f in $feats) {
  if ((Get-WindowsFeature -Name $f).InstallState -ne "Installed") { Die "Fitur $f belum Installed" }
}
Ok "Verifikasi 7 fitur IIS: Installed"

# -- 5. IIS URL Rewrite 2.1 (SETELAH IIS terpasang) --------------------------
Step "5. IIS URL Rewrite 2.1"
$rewriteDll = "$env:windir\System32\inetsrv\rewrite.dll"
if (Test-Path $rewriteDll) {
  Ok "URL Rewrite sudah terpasang ($rewriteDll)"
} else {
  $msi = Join-Path $AssetsDir "rewrite_amd64_en-US.msi"
  if (-not (Test-Path $msi)) { Die "File tidak ditemukan: $msi  (harus di-upload lebih dulu)" }
  Info "Menginstal (diam, /quiet)..."
  $p = Start-Process -FilePath "$env:windir\System32\msiexec.exe" `
        -ArgumentList "/i `"$msi`" /quiet /norestart" -Wait -PassThru
  if ($p.ExitCode -in @(0, 3010, 1638)) {
    Ok "URL Rewrite terpasang (exit $($p.ExitCode))"
  } else {
    Die "Instalasi URL Rewrite gagal, exit code $($p.ExitCode)"
  }
  if (-not (Test-Path $rewriteDll)) { Die "Verifikasi gagal: rewrite.dll tidak ditemukan" }
  Ok "Verifikasi: rewrite.dll ada"
}

# -- Ringkasan ---------------------------------------------------------------
Step "Selesai - prasyarat"
Ok "TLS 1.2 aktif"
Ok "VC++ 2015-2022 x64: $vcAfter"
Ok "URL Rewrite 2.1 terpasang"
Ok "Folder siap di $Root"
Write-Host ""
Write-Host "Lanjut ke: 02-install-php.ps1" -ForegroundColor Green
