# =============================================================================
# 07-verify.ps1 - Verifikasi akhir deployment Ticketing Wahana (Windows Server)
# =============================================================================
# Semua cek memakai bukti nyata (output perintah), bukan asumsi.
#_errorAction dimatikan agar pesan stderr tidak menjadi terminating error
# (PowerShell 4.0 + perintah native).
# =============================================================================

param(
  [string]$Root       = "D:\Aplikasi\Ticketing",
  [string]$SiteName   = "Ticketing",
  [string]$PoolName   = "TicketingAppPool",
  [string]$HttpPort   = "8080",
  [string]$HttpsPort  = "443",
  [string]$ServerIp   = "192.168.2.8",
  [string]$DbPort     = "5433"
)

$ErrorActionPreference = "Continue"
$AppCmd = "$env:windir\System32\inetsrv\appcmd.exe"
$Php    = "$Root\php\php.exe"
$script:pass = 0
$script:fail = 0
$script:warn = 0

function Pass($m) { $script:pass++; Write-Host ("  [PASS] " + $m) -ForegroundColor Green }
function Fail($m) { $script:fail++; Write-Host ("  [FAIL] " + $m) -ForegroundColor Red }
function Warn($m) { $script:warn++; Write-Host ("  [WARN] " + $m) -ForegroundColor Yellow }
function Head($m) { Write-Host ("== " + $m + " ==") -ForegroundColor Cyan }

Write-Host "=================================================================" -ForegroundColor Cyan
Write-Host " VERIFIKASI DEPLOYMENT TICKETING WAHANA (Windows Server)" -ForegroundColor Cyan
Write-Host (" Server : " + $env:COMPUTERNAME + "   " + (Get-Date -Format "yyyy-MM-dd HH:mm:ss")) -ForegroundColor Cyan
Write-Host "=================================================================" -ForegroundColor Cyan

# ---------- 1. Service PostgreSQL ----------
Head "1. PostgreSQL"
$pg = Get-Service TicketingPG -ErrorAction SilentlyContinue
if ($pg -and $pg.Status -eq "Running") { Pass "Service TicketingPG Running" } else { Fail "Service TicketingPG: " + $(if ($pg) { $pg.Status } else { "tidak ada" }) }
$net = (& netstat -ano 2>&1 | Out-String)
$pgListen = ($net -split "`r?`n") | Where-Object { $_ -match ":$DbPort\s" -and $_ -match "LISTENING" }
if ($pgListen) {
  $isLocal = @($pgListen | Where-Object { $_ -match "127\.0\.0\.1|\[::1\]" }).Count -eq $pgListen.Count
  if ($isLocal) { Pass "PostgreSQL hanya listen di loopback (port $DbPort)" } else { Warn "PostgreSQL listen di luar loopback" }
} else { Fail "PostgreSQL tidak listen di port $DbPort" }

# ---------- 2. PHP ----------
Head "2. PHP"
if (Test-Path $Php) {
  $raw = (& $Php -v 2>&1 | Out-String)
  if ($raw -match "PHP (\d+\.\d+\.\d+)\s+\(([^)]+)\)") {
    Pass ("PHP " + $matches[1] + " (" + $matches[2] + ")")
  } else { Fail ("PHP tidak merespons: " + (($raw -split "`r?`n" | Select-Object -First 1))) }
  # warning startup PHP (mis. "Invalid library ... Zend Extension") hanya muncul
  # di stderr; harus dicek karena tidak selalu menggagalkan request.
  if ($raw -match "Warning|Invalid library|Deprecated:|Fatal error") {
    $bad = ($raw -split "`r?`n" | Where-Object { $_ -match "Warning|Invalid library|Deprecated:|Fatal error" })
    Fail ("php -v menghasilkan warning/error: " + (($bad | Select-Object -First 2) -join " | "))
  } else { Pass "php -v bersih (tanpa warning startup)" }
  $check = (& $Php -m 2>&1 | Out-String)
  if ($check -match "syntax error") { Fail "php.ini punya syntax error" } else { Pass "php.ini valid (tanpa syntax error)" }
  if ($check -match "Warning|Invalid library") {
    Fail ("extension memunculkan warning: " + (($check -split "`r?`n" | Where-Object { $_ -match "Warning|Invalid library" } | Select-Object -First 1)))
  } else { Pass "php -m bebas warning (tidak ada 'Invalid library')" }
  $loaded = $check -split "`r?`n"
  $missing = @()
  foreach ($e in @("pdo_pgsql","pgsql","mbstring","openssl","curl","fileinfo","tokenizer","json","ctype","bcmath")) {
    if (-not ($loaded -contains $e)) { $missing += $e }
  }
  if ($missing.Count -eq 0) { Pass "Semua extension wajib termuat" } else { Fail ("Extension belum termuat: " + ($missing -join ", ")) }
} else { Fail "php.exe tidak ada: $Php" }

if (Test-Path "$Root\php\php-cgi.exe") { Pass "php-cgi.exe ada (dipakai IIS FastCGI)" } else { Fail "php-cgi.exe tidak ada" }

# ---------- 3. Database & migrasi ----------
Head "3. Database & Migrasi"
Push-Location "$Root\app"
$mig = (& $Php artisan migrate:status --no-ansi 2>&1 | Out-String)
$pending = ($mig -split "`r?`n" | Where-Object { $_ -match "\|\s*Pending\s*\|" })
if ($mig -match "Migration table not found") { Fail "Tabel migrasi belum dibuat" }
elseif ($pending.Count -eq 0) { Pass "Tidak ada migrasi pending" } else { Warn ("Migrasi pending: " + $pending.Count) }
Pop-Location

# ---------- 4. Lisensi ----------
Head "4. Lisensi Anti-Tamper"
Push-Location "$Root\app"
$lic = (& $Php artisan license:status --merchant=1 --no-ansi 2>&1 | Out-String)
Pop-Location
if ($lic -match "status\s*:\s*active") { Pass "Lisensi merchant #1: active" }
elseif ($lic -match "status\s*:\s*(\S+)") { Fail ("Lisensi merchant #1: " + $matches[1]) }
else { Fail "Status lisensi tidak terbaca" }
if ($lic -match "boleh tulis\s*:\s*ya") { Pass "Lisensi mengizinkan operasi tulis" } else { Fail "Lisensi tidak mengizinkan operasi tulis" }
if ($lic -match "grant\s*:\s*terverifikasi") { Pass "Grant terverifikasi dari public key" } else { Warn "Grant belum terverifikasi dari public key" }

# ⭐⭐ GERBANG KRITIS: verifikasi di atas jalan sebagai Administrator (CLI).
#   Panel admin & seluruh request web jalan sebagai IIS AppPool\TicketingAppPool.
#   Kalau AppPool tidak bisa baca D:\Aplikasi\Ticketing\license\trusted-keys.json
#   ⇒ is_readable() = false ⇒ TrustedKeyStore fail-closed ⇒ SEMUA kode aktivasi
#   ditolak ("tanda tangan tidak cocok") dan status lisensi jadi 'invalid'
#   ⇒ semua endpoint tulis (top-up/deduct) diblokir — padahal CLI bilang "active".
#   Verifikasi nyata: probe PHP di public/ lalu FETCH via HTTP ⇒ dieksekusi IIS
#   dengan identity AppPool. Probe dihapus immediately setelah dipakai.
$probeFile = "$Root\app\public\_license_probe.php"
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
$tkAbs = "$Root\license\trusted-keys.json"
$probeResult = $null
try {
    $enc = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($probeFile, $probeTpl.Replace('__PATH__', $tkAbs.Replace('\','\\')), $enc)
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
    Warn "Probe AppPool tidak jalan (web tidak merespons) - keterbacaan trusted-keys tidak terverifikasi"
} elseif ($probeResult.readable -eq $true) {
    Pass ("IIS AppPool bisa baca trusted-keys.json (user '" + $probeResult.php_user + "', keys: " + (($probeResult.keys) -join ",") + ")")
} else {
    Fail ("IIS AppPool TIDAK bisa baca " + $tkAbs + " (user '" + $probeResult.php_user + "') => redeem kode akan selalu GAGAL (tanda tangan tidak cocok). Perbaiki ACL: IIS AppPool\${PoolName} butuh RX pada folder license\ DAN file trusted-keys.json")
}

# ---------- 5. IIS ----------
Head "5. IIS"
$siteState = (& $AppCmd list site $SiteName /text:state 2>&1 | Out-String).Trim()
if ($siteState -eq "Started") { Pass "Situs $SiteName Started" } else { Fail "Situs ${SiteName}: $siteState" }
$poolState = (& $AppCmd list apppool $PoolName /text:state 2>&1 | Out-String).Trim()
if ($poolState -eq "Started") { Pass "App pool $PoolName Started" } else { Fail "App pool ${PoolName}: $poolState" }
$bind = (& $AppCmd list site $SiteName /text:bindings 2>&1 | Out-String).Trim()
if ($bind -match "http/\*:${HttpPort}:") { Pass "Binding HTTP $HttpPort" } else { Fail "Binding HTTP $HttpPort tidak ada: $bind" }
if ($bind -match "https/\*:${HttpsPort}:") { Pass "Binding HTTPS $HttpsPort" } else { Fail "Binding HTTPS $HttpsPort tidak ada: $bind" }
$handlerLine = ((& $AppCmd list config "-section:system.webServer/handlers" 2>&1 | Out-String) -split "`r?`n" | Where-Object { $_ -match "PHP_via_FastCGI" })
if ($handlerLine -match "scriptProcessor") { Pass "Handler FastCGI punya scriptProcessor" } else { Fail "Handler FastCGI tanpa scriptProcessor (-> HTTP 500)" }
$fast = (& $AppCmd list config "-section:system.webServer/fastCgi" 2>&1 | Out-String)
if ($fast -match "php-cgi\.exe") { Pass "fastCgi menunjuk ke php-cgi.exe" } else { Fail "fastCgi tidak menunjuk php-cgi.exe" }
# environmentVariables fastCgi WAJIB ada: PHPRC (=folder php) membuat php-cgi
# menemukan php.ini. Tanpa itu FastCGI gagal start -> semua request HTTP 500
# dan TIDAK ada proses php-cgi yang muncul saat request.
if ($fast -match "PHPRC") { Pass "fastCgi punya environmentVariable PHPRC" }
else { Fail "fastCgi TANPA environmentVariable PHPRC (php-cgi bisa gagal start -> 500)" }
if ($fast -match "PHP_FCGI_MAX_REQUESTS") { Pass "fastCgi punya PHP_FCGI_MAX_REQUESTS" }
else { Warn "fastCgi tanpa PHP_FCGI_MAX_REQUESTS" }
$simple = ((& $AppCmd list config "-section:system.webServer/handlers" 2>&1 | Out-String) -split "`r?`n" | Where-Object { $_ -match "SimpleHandler" -and $_ -match "\.php" })
if (-not $simple) { Pass "SimpleHandler *.php dihapus (source PHP tidak bisa diunduh)" } else { Fail "SimpleHandler *.php masih ada" }

# ---------- 5b. Integritas config apphost ----------
Head "5b. Integritas config apphost"
$ah = "$env:windir\System32\inetsrv\config\applicationHost.config"
$rewriteSection = Select-String -Path $ah -Pattern '<section name="rewrite"' -SimpleMatch -ErrorAction SilentlyContinue
if (@($rewriteSection).Count -eq 0) { Pass "Tidak ada section rewrite manual di apphost (pakai sectionGroup bawaan)" }
else { Fail ("Ada section rewrite manual yang BERKONFLIK dengan sectionGroup bawaan (" + @($rewriteSection).Count + " kemunculan) -> hapus dari applicationHost.config") }
$cfgOk = (Select-String -Path $ah -Pattern "<configSections" -SimpleMatch -ErrorAction SilentlyContinue)
if ($cfgOk) { Pass "configSections apphost utuh" } else { Fail "configSections apphost hilang" }

# ---------- 6. HTTP ----------
Head "6. HTTP"
[System.Net.ServicePointManager]::SecurityProtocol = [System.Net.SecurityProtocolType]::Tls12
try {
  $r = Invoke-WebRequest -Uri "http://127.0.0.1:${HttpPort}/api/health" -UseBasicParsing -TimeoutSec 30 -ErrorAction Stop
  if ($r.StatusCode -eq 200 -and $r.Content -match '"status"\s*:\s*"ok"') { Pass "GET /api/health -> 200 {status:ok}" }
  else { Fail "GET /api/health -> " + $r.StatusCode }
} catch { Fail ("GET /api/health gagal: " + $_.Exception.Message) }
try {
  $r = Invoke-WebRequest -Uri "http://127.0.0.1:${HttpPort}/login" -UseBasicParsing -TimeoutSec 30 -ErrorAction Stop
  if ($r.StatusCode -eq 200) { Pass "GET /login -> 200 (front controller jalan)" } else { Fail "GET /login -> " + $r.StatusCode }
} catch {
  $resp = $_.Exception.Response
  if ($resp) { Fail ("GET /login -> HTTP " + [int]$resp.StatusCode) } else { Fail ("GET /login gagal: " + $_.Exception.Message) }
}

# ---------- 7. HTTPS ----------
Head "7. HTTPS"
$ssl = (& netsh http show sslcert 2>&1 | Out-String)
if ($ssl -match "IP:port\s*:\s*0\.0\.0\.0:${HttpsPort}") { Pass "http.sys punya sslcert di 0.0.0.0:$HttpsPort" } else { Fail "sslcert http.sys tidak ada di 0.0.0.0:$HttpsPort" }
$cert = Get-ChildItem "Cert:\LocalMachine\My" -ErrorAction SilentlyContinue | Where-Object { $_.Subject -like "*ticketing*" } | Select-Object -First 1
if ($cert) {
  Pass ("Sertifikat di store: " + $cert.Thumbprint)
  if ($cert.HasPrivateKey) { Pass "Sertifikat punya private key" } else { Fail "Sertifikat tidak punya private key" }
  $days = ($cert.NotAfter - (Get-Date)).Days
  if ($days -gt 30) { Pass ("Sertifikat valid " + $days + " hari lagi") } else { Warn ("Sertifikat tinggal " + $days + " hari") }
} else { Fail "Sertifikat tidak ada di Cert:\LocalMachine\My" }
$rootCa = Get-ChildItem "Cert:\LocalMachine\Root" -ErrorAction SilentlyContinue | Where-Object { $_.Subject -like "*Ticketing Wahana Local CA*" } | Select-Object -First 1
if ($rootCa) { Pass "CA internal terpasang di Trusted Root" } else { Warn "CA internal belum ada di Trusted Root LocalMachine" }
# Cek TLS dengan verifikasi rantai + nama (PHP/OpenSSL) - representasi klien Android
$phpProbe = @'
<?php
$ctx = stream_context_create(['ssl'=>[
 'cafile'=>'{CA}','verify_peer'=>true,'verify_peer_name'=>true,
 'peer_name'=>'{IP}','SNI_enabled'=>true]]);
$b = @file_get_contents('https://{IP}/api/health', false, $ctx);
echo ($b === false) ? 'GAGAL' : ('OK ' . $b);
'@
$phpProbe = $phpProbe.Replace('{CA}', ("$Root\assets\ca.crt")).Replace('{IP}', $ServerIp)
$probeFile = "$env:TEMP\tlsprobe07.php"
[System.IO.File]::WriteAllText($probeFile, $phpProbe, (New-Object System.Text.ASCIIEncoding))
$pres = (& $Php $probeFile 2>&1 | Out-String).Trim()
if ($pres -match "OK \{") { Pass ("HTTPS + verifikasi CA/nama via OpenSSL: " + $pres.Substring(3)) }
else { Fail ("HTTPS dengan verifikasi CA/nama gagal: " + ($pres -replace "`r?`n"," | ")) }
Remove-Item $probeFile -Force -ErrorAction SilentlyContinue

try {
  $c = New-Object System.Net.Sockets.TcpClient($ServerIp, [int]$HttpsPort)
  $cb = [System.Net.Security.RemoteCertificateValidationCallback]{ param($s,$c2,$ch,$e) $true }
  $st = New-Object System.Net.Security.SslStream($c.GetStream(), $false, $cb)
  $st.AuthenticateAsClient($ServerIp)
  $remote = $st.RemoteCertificate
  Pass ("TLS handshake ke ${ServerIp}:${HttpsPort} berhasil (" + $remote.Subject + ")")
  $st.Close(); $c.Close()
} catch { Fail ("TLS handshake gagal: " + $_.Exception.Message) }

# ---------- 8. Keamanan ----------
Head "8. Keamanan & Kebersihan"
# private key hanya boleh dicek di folder yang relevan (license/, config/, raiz app)
$scanDirs = @("$Root\license", "$Root\config", "$Root\app\bootstrap", "$Root\app\config")
$leaks = @()
foreach ($d in $scanDirs) {
  if (Test-Path $d) {
    foreach ($f in (Get-ChildItem $d -Recurse -File -Include "*.pem","*.key","*.pfx","*.p12" -ErrorAction SilentlyContinue)) {
      $head = ""
      try { $head = (Get-Content $f.FullName -TotalCount 1 -ErrorAction SilentlyContinue) } catch {}
      if ($head -match "PRIVATE KEY") { $leaks += $f.FullName }
    }
  }
}
if ($leaks.Count -eq 0) { Pass "Tidak ada private key di folder license/config/bootstrap" } else { Fail ("Private key ditemukan: " + ($leaks -join ", ")) }

$tk = "$Root\license\trusted-keys.json"
if (Test-Path $tk) {
  $txt = [System.IO.File]::ReadAllText($tk)
  if ($txt -match "PRIVATE KEY") { Fail "trusted-keys.json memuat private key" }
  else { Pass "trusted-keys.json public-key-only" }
} else { Fail "trusted-keys.json tidak ada" }

# .env tidak boleh berada di folder yang bisa dilayani web (public/)
if (Test-Path "$Root\app\public\.env") { Fail ".env berada di folder public (bisa diunduh)" } else { Pass ".env tidak berada di folder public" }

# ACL file rahasia
foreach ($f in @("$Root\config\db-secret.txt", "$Root\app\.env")) {
  if (Test-Path $f) {
    $acl = Get-Acl $f
    $bad = @()
    foreach ($a in $acl.Access) {
      $id = $a.IdentityReference.Value
      if ($a.AccessControlType -eq "Allow" -and $id -match "Everyone|Users|BUILTIN\\Users" -and ($a.FileSystemRights -band "Write")) { $bad += $id }
    }
    if ($bad.Count -eq 0) { Pass ("ACL file rahasia OK: " + (Split-Path $f -Leaf)) }
    else { Fail ("File rahasia writable oleh umum: " + $f + " -> " + ($bad -join ", ")) }
  } else { Warn ("File rahasia tidak ada: " + $f) }
}

# TLS 1.2 di registry
$tls = (Get-ItemProperty "HKLM:\SYSTEM\CurrentControlSet\Control\SecurityProviders\SCHANNEL\Protocols\TLS 1.2\Client" -ErrorAction SilentlyContinue).Enabled
if ($tls -eq 1) { Pass "TLS 1.2 Client diaktifkan" } else { Warn "TLS 1.2 Client tidak diaktifkan (default: aktif di Server 2012 R2 via TLS 1.0 update)" }

# ---------- 8c. Kebersihan folder public ----------
Head "8c. Kebersihan folder public"
$pubDir = "$Root\app\public"
$allowed = @("index.php", "web.config", "favicon.ico", ".htaccess", "robots.txt", "sw.js", "manifest.webmanifest")
$stray = @()
if (Test-Path $pubDir) {
  foreach ($f in (Get-ChildItem $pubDir -File -ErrorAction SilentlyContinue)) {
    if ($allowed -notcontains $f.Name) { $stray += $f.Name }
  }
}
if ($stray.Count -eq 0) { Pass "Folder public/ bersih (tidak ada file uji/stray)" }
else { Fail ("File tak terduga di public/: " + ($stray -join ", ")) }

# ---------- 8b. Task Scheduler ----------
Head "8b. Task Scheduler"
$tasks = (& schtasks.exe /query /fo LIST 2>&1 | Out-String)
if ($tasks -match "Ticketing-Schedule") { Pass "Task Ticketing-Schedule terdaftar" } else { Fail "Task Ticketing-Schedule tidak terdaftar" }
if ($tasks -match "Ticketing-Queue") { Pass "Task Ticketing-Queue terdaftar" } else { Fail "Task Ticketing-Queue tidak terdaftar" }
# Task terdaftar saja BELUM cukup: pastikan hasil run terakhir sukses.
# Last Result 0x800710E0 (-2147020576) = "request refused": instance sebelumnya
# masih jalan (queue:work --max-time=3600) -> itu NORMAL, bukan kegagalan.
$qproc = (& wmic.exe process where "name='php.exe'" get CommandLine /value 2>&1 | Out-String)
$queueRunning = ($qproc -match "queue:work")
foreach ($tn in @("Ticketing-Schedule","Ticketing-Queue")) {
  $q = (& schtasks.exe /query /tn $tn /fo LIST /v 2>&1 | Out-String)
  if ($q -match "Last Result:\s*(-?\d+)") {
    $lr = [int]$Matches[1]
    if ($lr -eq 0) { Pass ("Task " + $tn + " last result 0 (berhasil jalan)") }
    elseif ($lr -eq -2147020576) {
      if ($queueRunning) { Pass ("Task " + $tn + " refused karena instance lama masih jalan (normal)") }
      else { Warn ("Task " + $tn + " refused tapi tidak ada worker aktif") }
    }
    else { Fail ("Task " + $tn + " last result " + $lr + " (gagal)") }
  } else { Warn ("Tidak bisa baca Last Result untuk " + $tn) }
}
#
# Apakah ada scheduled command yang nyata? schedule:run tanpa task = no-op.
# Catatan: artisan harus dijalankan dengan CWD = folder aplikasi.
$sched = ""
Push-Location "$Root\app"
try { $sched = (& $Php artisan schedule:list 2>&1 | Out-String) } catch { $sched = "" }
Pop-Location
if ($sched -match "No scheduled tasks have been defined") {
  Warn "Laravel scheduler kosong (belum ada scheduled command) - schedule:run jadi no-op"
} elseif ($sched -match "Next Due At") {
  Pass "Laravel scheduler punya scheduled command"
} else {
  Warn ("Tidak bisa memastikan isi scheduler (php/folder app tidak terbaca?)")
}

# ---------- 9. Ringkasan ----------
Write-Host ""
Write-Host "=================================================================" -ForegroundColor Cyan
Write-Host (" RINGKASAN: PASS=" + $script:pass + "  FAIL=" + $script:fail + "  WARN=" + $script:warn) -ForegroundColor Cyan
Write-Host "=================================================================" -ForegroundColor Cyan
if ($script:fail -gt 0) { exit 1 }
exit 0
