# =============================================================================
# 04-setup-iis.ps1 - IIS 8.5 + PHP-CGI/FastCGI + HTTPS (Windows Server 2012 R2)
# =============================================================================
# Semua temuan dari eksekusi nyata sudah diterapkan:
#  - handler FastCGI WAJIB punya atribut 'scriptProcessor' (IIS 8.5). Tanpa itu
#    FastCgiModule tidak menemukan aplikasi -> HTTP 500 win32-status 1413
#    "<handler> scriptProcessor could not be found in <fastCGI> application
#    configuration".
#  - bindingInformation harus 3 bagian: 'ip:port:host' (contoh *:8080:).
#    IP di field hostname (mis. *:443:192.168.2.8) membuat W3SVC event 1172
#    "did not construct valid URLs for virtual site" -> situs dihentikan.
#  - <site> TIDAK menerima atribut 'serverName' di build ini.
#  - <fastCgi> di level apphost memakai elemen <application fullPath=...>
#    (bukan <add>).
#  - ACL C:\inetpub\temp\apppools\<Pool> WAJIB dibaca IIS AppPool\<Pool>,
#    kalau tidak worker process: "Cannot read configuration file" (2307).
#  - Import-PfxCertificate di PowerShell 4.0 TIDAK punya -KeyStorageLocation.
#  - PFX dari OpenSSL 3 (PBES2/AES-256) DITOLAK Windows 2012 R2 -> harus
#    diekspor legacy: -keypbe PBE-SHA1-3DES -certpbe PBE-SHA1-3DES -macalg sha1
#  - netsh http add sslcert butuh ACL MachineKeys yang benar + profil SYSTEM.
#  - section 'system.webServer/security/ssl' TIDAK ada di build IIS ini,
#    jadi sertifikat WAJIB di-bind lewat http.sys (netsh).
# =============================================================================

param(
  [string]$SiteName      = "Ticketing",
  [string]$PoolName      = "TicketingAppPool",
  [string]$Root          = "D:\Aplikasi\Ticketing",
  [string]$AppPublicPath = "D:\Aplikasi\Ticketing\app\public",
  [string]$PhpCgi        = "D:\Aplikasi\Ticketing\php\php-cgi.exe",
  [string]$HttpPort      = "8080",
  [string]$HttpsPort     = "443",
  [string]$BindIp        = "",
  [string]$PfxPath       = "D:\Aplikasi\Ticketing\assets\server.pfx",
  [string]$CaPath        = "D:\Aplikasi\Ticketing\assets\ca.crt",
  [string]$SecretFile    = "D:\Aplikasi\Ticketing\config\db-secret.txt"
)

$ErrorActionPreference = "Continue"
$AppCmd = "$env:windir\System32\inetsrv\appcmd.exe"
$ah = "$env:windir\System32\inetsrv\config\applicationHost.config"

function Ok($m)  { Write-Host ("  [OK] " + $m) -ForegroundColor Green }
function Info($m) { Write-Host ("  [i] " + $m) -ForegroundColor DarkGray }
function Warn($m) { Write-Host ("  [!] " + $m) -ForegroundColor Yellow }
function Die($m)  { Write-Host ("  [X] " + $m) -ForegroundColor Red; exit 1 }

Write-Host "=== 04. Setup IIS + FastCGI + HTTPS ===" -ForegroundColor Cyan

# --- 0. Prasyarat ---
if (-not (Test-Path $PhpCgi))    { Die "php-cgi.exe belum ada. Jalankan 02-install-php.ps1 dulu." }
if (-not (Test-Path $ah))         { Die "applicationHost.config tidak ditemukan." }
$feats = Get-WindowsFeature | Where-Object { $_.InstallState -eq "Installed" -and $_.Name -like "Web-*" }
if ($feats.Count -lt 5) { Die "Fitur IIS belum terpasang. Jalankan 01-install-prereq.ps1 dulu." }
Ok "Prasyarat terpenuhi ($($feats.Count) fitur IIS terpasang)"

# --- 1. Perbaikan crypto OS (wajib untuk import sertifikat + netsh) ---
Write-Host "  -- [1] Perbaikan crypto OS --" -ForegroundColor Cyan
$mk = "$env:ProgramData\Microsoft\Crypto\RSA\MachineKeys"
if (Test-Path $mk) {
  & icacls $mk /grant:r "NT AUTHORITY\SYSTEM:(OI)(CI)(F)" "BUILTIN\Administrators:(OI)(CI)(F)" "CREATOR OWNER:(OI)(CI)(F)" "Everyone:(OI)(CI)(RX)" 2>&1 | Out-Null
  Ok "ACL MachineKeys dinormalisasi"
}
foreach ($d in @("$env:windir\System32\config\systemprofile",
                 "$env:windir\System32\config\systemprofile\Desktop",
                 "$env:windir\System32\config\systemprofile\AppData\Roaming\Microsoft\Crypto\RSA",
                 "$env:windir\System32\config\systemprofile\AppData\Local\Microsoft\Crypto\RSA")) {
  if (-not (Test-Path $d)) { New-Item -ItemType Directory -Path $d -Force | Out-Null }
}
Ok "Profil SYSTEM & folder crypto disiapkan"

# --- 2. App pool ---
Write-Host "  -- [2] Application pool --" -ForegroundColor Cyan
$poolList = (& $AppCmd list apppool 2>&1 | Out-String)
if ($poolList -notmatch [regex]::Escape($PoolName)) {
  & $AppCmd add apppool /name:$PoolName /managedRuntimeVersion:v4.0 /managedPipelineMode:Integrated 2>&1 | Out-Null
  Ok "App pool $PoolName dibuat"
} else { Ok "App pool $PoolName sudah ada" }
& $AppCmd set config "-section:applicationPools" "/+[name='$PoolName'].processModel.idleTimeout='00:30:00'" 2>&1 | Out-Null
& $AppCmd set config "-section:applicationPools" "/+[name='$PoolName'].processModel.maxProcesses=10" 2>&1 | Out-Null
& $AppCmd start apppool /apppool.name:$PoolName 2>&1 | Out-Null
$poolState = (& $AppCmd list apppool $PoolName /text:state 2>&1 | Out-String).Trim()
if ($poolState -ne "Started") { Die "App pool tidak start (state=$poolState)" }
Ok "App pool $PoolName = $poolState"

# --- 3. ACL temp app pool (worker harus bisa baca file config) ---
Write-Host "  -- [3] ACL folder temp app pool --" -ForegroundColor Cyan
$poolTemp = "C:\inetpub\temp\apppools\$PoolName"
foreach ($d in @("C:\inetpub\temp", "C:\inetpub\temp\apppools", $poolTemp)) {
  if (-not (Test-Path $d)) { New-Item -ItemType Directory -Path $d -Force | Out-Null }
  & icacls $d /grant:r "IIS AppPool\${PoolName}:(OI)(CI)(RX)" 2>&1 | Out-Null
}
& icacls $poolTemp /grant:r "IIS AppPool\${PoolName}:(OI)(CI)(F)" "NT AUTHORITY\SYSTEM:(OI)(CI)(F)" "BUILTIN\Administrators:(OI)(CI)(F)" 2>&1 | Out-Null
Ok "ACL C:\inetpub\temp\apppools\$PoolName diberikan ke IIS AppPool\$PoolName"

# --- 4. fastCgi + handler (scriptProcessor WAJIB) ---
Write-Host "  -- [4] Konfigurasi FastCGI --" -ForegroundColor Cyan
Copy-Item $ah ("$ah.bak-" + (Get-Date -Format "yyyyMMdd-HHmmss")) -Force
[xml]$x = Get-Content $ah -Raw
$sw = $x.SelectSingleNode("/configuration/system.webServer")
$fcgi = $sw.SelectSingleNode("fastCgi")
if (-not $fcgi) { $fcgi = $x.CreateElement("fastCgi"); [void]$sw.AppendChild($fcgi) }
foreach ($o in @($fcgi.SelectNodes("application"))) { [void]$fcgi.RemoveChild($o) }
foreach ($o in @($fcgi.SelectNodes("add")))       { [void]$fcgi.RemoveChild($o) }
$app = $x.CreateElement("application")
$app.SetAttribute("fullPath", $PhpCgi)
$app.SetAttribute("stderrMode", "ReturnStdErrIn500")
$app.SetAttribute("maxInstances", "10")
$app.SetAttribute("idleTimeout", "1800")
$app.SetAttribute("activityTimeout", "70")
$app.SetAttribute("requestTimeout", "90")
$app.SetAttribute("instanceMaxRequests", "1000")
# environmentVariables: PHPRC (= folder php) membuat php-cgi SELALU menemukan
# php.ini walau working directory berbeda. Tanpa ini php-cgi bisa gagal start
# -> seluruh request HTTP 500 tanpa jejak di event log IIS.
$envVars = $x.CreateElement("environmentVariables")
foreach ($kv in @(@("PHP_FCGI_MAX_REQUESTS", "1000"), @("PHPRC", (Split-Path -Parent $PhpCgi)))) {
  $ev = $x.CreateElement("environmentVariable")
  $ev.SetAttribute("name", $kv[0])
  $ev.SetAttribute("value", $kv[1])
  [void]$envVars.AppendChild($ev)
}
[void]$app.AppendChild($envVars)
[void]$fcgi.AppendChild($app)
$x.Save($ah)
Ok "fastCgi ditulis: <application fullPath=php-cgi.exe>"

# handler: WAJIB scriptProcessor
& $AppCmd set config "-section:system.webServer/handlers" "/-[name='PHP_via_FastCGI',path='*.php',verb='GET,POST',resourceType='File',requireAccess='Script',modules='FastCgiModule']" 2>&1 | Out-Null
$h = "/+[name='PHP_via_FastCGI',path='*.php',verb='GET,POST',resourceType='File',requireAccess='Script',modules='FastCgiModule',scriptProcessor='$PhpCgi']"
& $AppCmd set config "-section:system.webServer/handlers" $h 2>&1 | Out-Null
$handlerLine = ((& $AppCmd list config "-section:system.webServer/handlers" 2>&1 | Out-String) -split "`r?`n" | Where-Object { $_ -match "PHP_via_FastCGI" })
if ($handlerLine -notmatch "scriptProcessor") { Die "Handler FastCGI tanpa scriptProcessor (gagal ditambahkan)." }
Ok "Handler PHP_via_FastCGI dengan scriptProcessor terpasang"

# hapus SimpleHandler *.php supaya source PHP tidak bisa diunduh
& $AppCmd set config "-section:system.webServer/handlers" "/-[name='SimpleHandler',path='*.php',verb='*',resourceType='Unspecified',requireAccess='Read']" 2>&1 | Out-Null
Ok "SimpleHandler *.php dihapus (anti unduh source)"

# default document index.php
[xml]$y = Get-Content $ah -Raw
$dd = $y.SelectSingleNode("/configuration/system.webServer/defaultDocument/files")
if ($dd) {
  $has = $false
  foreach ($f in @($dd.SelectNodes("add"))) { if ($f.GetAttribute("value") -eq "index.php") { $has = $true } }
  if (-not $has) {
    $n = $y.CreateElement("add"); $n.SetAttribute("value", "index.php")
    [void]$dd.AppendChild($n); $y.Save($ah)
    Ok "defaultDocument index.php ditambahkan"
  } else { Ok "defaultDocument index.php sudah ada" }
}

# --- 5. Site ---
Write-Host "  -- [5] Site & binding --" -ForegroundColor Cyan
Copy-Item $ah ("$ah.bak-" + (Get-Date -Format "yyyyMMdd-HHmmss")) -Force
[xml]$z = Get-Content $ah -Raw
$sites = $z.SelectSingleNode("/configuration/system.applicationHost/sites")
$site = $z.SelectSingleNode("//site[@name='$SiteName']")
if (-not $site) {
  $site = $z.CreateElement("site")
  $site.SetAttribute("name", $SiteName)
  $site.SetAttribute("id", "2")
  # urutan: <bindings> lalu <application>
  $bnd = $z.CreateElement("bindings")
  $b1 = $z.CreateElement("binding"); $b1.SetAttribute("protocol", "http");  $b1.SetAttribute("bindingInformation", "*:${HttpPort}:")
  $b2 = $z.CreateElement("binding"); $b2.SetAttribute("protocol", "https"); $b2.SetAttribute("bindingInformation", "*:${HttpsPort}:")
  [void]$bnd.AppendChild($b1); [void]$bnd.AppendChild($b2)
  [void]$site.AppendChild($bnd)
  $appn = $z.CreateElement("application"); $appn.SetAttribute("path", "/"); $appn.SetAttribute("applicationPool", $PoolName)
  $vd = $z.CreateElement("virtualDirectory"); $vd.SetAttribute("path", "/"); $vd.SetAttribute("physicalPath", $AppPublicPath)
  [void]$appn.AppendChild($vd)
  [void]$site.AppendChild($appn)
  [void]$sites.AppendChild($site)
  Ok "Site $SiteName dibuat (id=2)"
} else {
  Ok "Site $SiteName sudah ada"
  # pastikan binding benar (3 bagian, tanpa IP di hostname)
  $tb = $site.SelectSingleNode("bindings")
  if (-not $tb) { $tb = $z.CreateElement("bindings"); [void]$site.AppendChild($tb) }
  foreach ($b in @($tb.SelectNodes("binding"))) { [void]$tb.RemoveChild($b) }
  $b1 = $z.CreateElement("binding"); $b1.SetAttribute("protocol", "http");  $b1.SetAttribute("bindingInformation", "*:${HttpPort}:")
  $b2 = $z.CreateElement("binding"); $b2.SetAttribute("protocol", "https"); $b2.SetAttribute("bindingInformation", "*:${HttpsPort}:")
  [void]$tb.AppendChild($b1); [void]$tb.AppendChild($b2)
  # pastikan application + pool benar
  $appn = $site.SelectSingleNode("application")
  if (-not $appn) {
    $appn = $z.CreateElement("application"); $appn.SetAttribute("path", "/"); $appn.SetAttribute("applicationPool", $PoolName)
    $vd = $z.CreateElement("virtualDirectory"); $vd.SetAttribute("path", "/"); $vd.SetAttribute("physicalPath", $AppPublicPath)
    [void]$appn.AppendChild($vd); [void]$site.AppendChild($appn)
  } else {
    $appn.SetAttribute("applicationPool", $PoolName)
    $vd = $appn.SelectSingleNode("virtualDirectory")
    if ($vd) { $vd.SetAttribute("physicalPath", $AppPublicPath) }
  }
  Ok "Binding & application pool diselaraskan"
}
$z.Save($ah)
Start-Sleep -Seconds 2

# --- 6. Akses file untuk app pool identity ---
Write-Host "  -- [6] Akses file untuk app pool identity --" -ForegroundColor Cyan
# ⭐ `license\` WAJIB di sini: folder ini berisi trusted-keys.json (public key
#   penerbit) = sumber kebenaran verifikasi grant lisensi. Kalau AppPool tidak
#   bisa MEN-TRAVERSE folder ini, is_readable() = false ⇒ TrustedKeyStore
#   fail-closed ⇒ SEMUA kode aktivasi ditolak ("tanda tangan tidak cocok") dan
#   status lisensi jadi 'invalid' ⇒ SEMUA endpoint tulis diblokir.
#   Verifikasi CLI (`php artisan license:status`) TIDAK membuktikan ini —
#   CLI jalan sebagai Administrator, web jalan sebagai AppPool.
foreach ($d in @("D:\Aplikasi\Ticketing\php", "D:\Aplikasi\Ticketing\php\ext", "D:\Aplikasi\Ticketing\app", $AppPublicPath, "D:\Aplikasi\Ticketing\license")) {
  if (Test-Path $d) { & icacls $d /grant:r "IIS AppPool\${PoolName}:(RX)" 2>&1 | Out-Null }
}
foreach ($d in @("D:\Aplikasi\Ticketing\logs", "D:\Aplikasi\Ticketing\php\tmp", "D:\Aplikasi\Ticketing\app\storage", "D:\Aplikasi\Ticketing\app\bootstrap\cache")) {
  if (-not (Test-Path $d)) { New-Item -ItemType Directory -Path $d -Force | Out-Null }
  & icacls $d /grant:r "IIS AppPool\${PoolName}:(M)" 2>&1 | Out-Null
}
Ok "ACL folder aplikasi diberikan"

# --- 7. Start site ---
& "$env:windir\System32\iisreset.exe" /noforce 2>&1 | Out-Null
Start-Sleep -Seconds 6
& $AppCmd start site /site.name:$SiteName 2>&1 | Out-Null
Start-Sleep -Seconds 3
$siteState = (& $AppCmd list site $SiteName /text:state 2>&1 | Out-String).Trim()
if ($siteState -ne "Started") {
  Warn "Situs belum Started (state=$siteState). Lihat event W3SVC 1172 (binding tidak valid)."
} else { Ok "Situs $SiteName = Started" }

# --- 8. Sertifikat & HTTPS ---
Write-Host "  -- [8] Sertifikat & binding HTTPS --" -ForegroundColor Cyan
$pw = $null
if (Test-Path $SecretFile) {
  foreach ($l in ([System.IO.File]::ReadAllLines($SecretFile))) {
    if ($l -match "^PFX_PASSWORD=(.*)$") { $pw = $matches[1].Trim() }
  }
}
if (-not $pw) { Warn "PFX_PASSWORD tidak ditemukan di $SecretFile - lewati import sertifikat" }
elseif (-not (Test-Path $PfxPath)) { Warn "PFX tidak ditemukan: $PfxPath - lewati import sertifikat" }
else {
  Get-ChildItem "Cert:\LocalMachine\My" -ErrorAction SilentlyContinue | Where-Object { $_.Subject -like "*ticketing*" } | ForEach-Object {
    Remove-Item $_.PSPath -Force -ErrorAction SilentlyContinue
  }
  try {
    # CATATAN: PowerShell 4.0 tidak punya -KeyStorageLocation
    $ss = ConvertTo-SecureString $pw -AsPlainText -Force
    $null = Import-PfxCertificate -FilePath $PfxPath -CertStoreLocation "Cert:\LocalMachine\My" -Password $ss -Exportable -ErrorAction Stop
    $cert = Get-ChildItem "Cert:\LocalMachine\My" | Where-Object { $_.Subject -like "*ticketing*" } | Select-Object -First 1
    if (-not $cert) { Warn "Sertifikat tidak muncul setelah import" }
    else {
      Ok ("Sertifikat diimport: " + $cert.Thumbprint)
      # bind ke http.sys (WAJIB: section security/ssl tidak ada di build ini)
      #
      # PENTING (hasil troubleshoot nyata):
      #  - JANGAN hapus binding lama lalu add ulang: `netsh http delete sslcert`
      #    bisa meninggalkan http.sys dalam keadaan yang membuat add berikutnya
      #    GAGAL ("The parameter is incorrect").
      #  - netsh MENOLAK dua entri sslcert dengan appid YANG SAMA untuk ipport
      #    berbeda. Jadi tiap ipport WAJIB memakai appid sendiri.
      #  - Strategi aman: cek dulu, kalau sudah ter-bind tinggal dilewati.
      $existingSsl = (& netsh http show sslcert 2>&1 | Out-String)
      $appIdFor = @{
        "0.0.0.0"   = "{7A3F2C11-9B4D-4E8A-A6C3-5D2E1F0B9C88}"
        "127.0.0.1" = "{2C4E8A19-7A3F-4B4D-9C3D-5D2E1F0B9C88}"
        "localhost" = "{9D5E7B2C-3A48-4F1B-8C6D-2E4A9B7C1D35}"
      }
      $targets = @("0.0.0.0", "127.0.0.1")
      if ($BindIp -ne "" -and $targets -notcontains $BindIp) { $targets += $BindIp }
      foreach ($ip in $targets) {
        if ($existingSsl -match ("IP:port\s*:\s*" + [regex]::Escape($ip) + ":" + $HttpsPort)) {
          Ok ("http.sys: sslcert " + $ip + ":" + $HttpsPort + " sudah ter-bind (dilewati)")
          continue
        }
        $appid = $appIdFor[$ip]
        if (-not $appid) { $appid = "{4F8C1D92-6B3E-4A57-8D0F-1E2C3B4A5968}" }
        $o = (& netsh http add sslcert ipport=${ip}:${HttpsPort} certhash=$($cert.Thumbprint) certstorename=MY appid=$appid 2>&1 | Out-String).Trim()
        if ($o -match "successfully added") {
          Ok ("http.sys: sslcert ter-bind ke " + $ip + ":" + $HttpsPort)
        } else {
          Warn ("netsh add sslcert " + $ip + ":" + $HttpsPort + " -> " + (($o -split "`r?`n" | Select-Object -First 1)))
        }
      }
    }
  } catch {
    Warn ("Import sertifikat gagal: " + $_.Exception.Message)
    Warn "PFX harus format LEGACY (OpenSSL: -keypbe PBE-SHA1-3DES -certpbe PBE-SHA1-3DES -macalg sha1)."
  }
}
# CA internal ke Trusted Root (agar klien Windows di LAN bisa mempercayai)
if (Test-Path $CaPath) {
  try {
    $null = Import-Certificate -FilePath $CaPath -CertStoreLocation "Cert:\LocalMachine\Root" -ErrorAction Stop
    Ok "CA internal dipasang ke Trusted Root (LocalMachine)"
  } catch { Warn ("Gagal pasang CA ke Trusted Root: " + $_.Exception.Message) }
}

# --- 9. Verifikasi ---
Write-Host "  -- [9] Verifikasi --" -ForegroundColor Cyan
& "$env:windir\System32\iisreset.exe" /noforce 2>&1 | Out-Null
Start-Sleep -Seconds 7
[System.Net.ServicePointManager]::SecurityProtocol = [System.Net.SecurityProtocolType]::Tls12
$okHttp = $false
try {
  $r = Invoke-WebRequest -Uri "http://127.0.0.1:${HttpPort}/api/health" -UseBasicParsing -TimeoutSec 30 -ErrorAction Stop
  Ok ("HTTP ${HttpPort} /api/health -> " + $r.StatusCode)
  $okHttp = $true
} catch {
  $resp = $_.Exception.Response
  if ($resp) { Warn ("HTTP ${HttpPort} /api/health -> HTTP " + [int]$resp.StatusCode) } else { Warn ("HTTP ${HttpPort} gagal: " + $_.Exception.Message) }
}
try {
  $r2 = Invoke-WebRequest -Uri "https://127.0.0.1:${HttpsPort}/api/health" -UseBasicParsing -TimeoutSec 30 -ErrorAction Stop
  Ok ("HTTPS ${HttpsPort} /api/health -> " + $r2.StatusCode)
} catch {
  $resp2 = $_.Exception.Response
  if ($resp2) { Warn ("HTTPS ${HttpsPort} /api/health -> HTTP " + [int]$resp2.StatusCode) }
  else { Warn ("HTTPS ${HttpsPort}: " + $_.Exception.Message + " (normal bila CA belum dipercaya klien)") }
}

Write-Host ""
Write-Host "=== Ringkasan 04 ===" -ForegroundColor Cyan
Write-Host ("  site       : " + ((& $AppCmd list site $SiteName /text:state 2>&1 | Out-String).Trim()))
Write-Host ("  binding    : " + ((& $AppCmd list site $SiteName /text:bindings 2>&1 | Out-String).Trim() -replace "`r?`n"," | "))
Write-Host ("  app pool   : " + ((& $AppCmd list apppool $PoolName /text:state 2>&1 | Out-String).Trim()))
Write-Host ("  sslcert    : " + (((& netsh http show sslcert 2>&1 | Out-String) -split "`r?`n" | Where-Object { $_ -match "IP:port|Certificate Hash" }) -join " | "))
if (-not $okHttp) { Write-Host "  [X] Aplikasi belum merespons HTTP - perbaiki sebelum lanjut ke 05" -ForegroundColor Red; exit 1 }
Write-Host "  [OK] Langkah 04 selesai" -ForegroundColor Green
