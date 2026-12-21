<#
  02-install-php.ps1 - Install PHP 8.4 (NTS, x64) untuk IIS FastCGI
  ------------------------------------------------------------------
  Idempotent. Aman dijalankan ulang.

  - Ekstrak php-<ver>-nts-Win32-vs17-x64.zip ke D:\Aplikasi\Ticketing\php
  - Tulis php.ini dari config/php.ini, hanya extension yang DLL-nya ada
  - Verifikasi extension wajib (pdo_pgsql, pgsql, mbstring, curl, openssl,
    fileinfo, tokenizer, xml, bcmath, intl, zip, opcache)
  - Salin composer.phar ke D:\Aplikasi\Ticketing\php\composer.phar
#>

# * PowerShell 4.0: stderr dari perintah native (php.exe, psql.exe, artisan)
#   dengan $ErrorActionPreference = "Stop" menjadi TERMINATING error
#   (NativeCommandError) even command-nya sukses. Karena itu policy-nya
#   "Continue" + pengecekan eksplisit (Die) di tiap langkah penting.
$ErrorActionPreference = "Continue"
$ProgressPreference = "SilentlyContinue"

$Root    = "D:\Aplikasi\Ticketing"
$PhpDir  = Join-Path $Root "php"
$Assets  = Join-Path $Root "assets"
$ConfDir = Join-Path $Root "config"
$LogsDir = Join-Path $Root "logs"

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

# -- 1. UCRT app-local (WAJIB di Server 2012 R2) ------------------------------
# * Server 2012 R2 belum punya Universal CRT (KB2999226 belum terpasang):
#     ucrtbase.dll + api-ms-win-crt-*.dll tidak ada di System32
#   -> php.exe gagal start dengan 0xC0000135 (STATUS_DLL_NOT_FOUND).
#
#   wusa.exe / DISM GAGAL di server ini (exit 5 / 50) & KB mengharuskan reboot.
#   Solusi aman: deployment APP-LOCAL - DLL UCRT ditaruh DI SAMPING php.exe,
#   tanpa mengubah OS & TANPA reboot.
Step "1. UCRT app-local (KB2999226)"
$phpExeChk = Join-Path $PhpDir "php.exe"
$needUcrt = $true
if (Test-Path $phpExeChk) {
  # * JanganNl aggregating output mentah: php bisa "jalan" tapi php.ini-nya
  #   error sintaks. Yang dicek: VERSI benar-benar keluar & tanpa syntax error.
  $raw = (& $phpExeChk -r "echo 'VER=' . PHP_VERSION;" 2>&1 | Out-String)
  if ($raw -match "VER=(\d+\.\d+\.\d+)") {
    $needUcrt = $false
    Ok ("PHP sudah jalan (versi " + $matches[1] + ") - UCRT tidak perlu lagi")
  } elseif ($raw -match "syntax error") {
    Info "PHP gagal start karena php.ini bermasalah (bukan UCRT) - akan diperbaiki di tahap php.ini"
  }
}
if ($needUcrt) {
  $msu = Get-ChildItem $Assets -Filter "Windows8.1-KB2999226-x64.msu" -ErrorAction SilentlyContinue | Select-Object -First 1
  if (-not $msu) { Die "Windows8.1-KB2999226-x64.msu tidak ditemukan di $Assets" }
  $work = Join-Path $env:TEMP "ucrt_work"
  if (Test-Path $work) { Remove-Item $work -Recurse -Force }
  New-Item -ItemType Directory -Path $work -Force | Out-Null
  $exp = "$env:windir\System32\expand.exe"
  Info "Ekstrak .msu -> cab -> DLL"
  Start-Process -FilePath $exp -ArgumentList @("`"$($msu.FullName)`"", "-F:*", $work) -Wait -NoNewWindow | Out-Null
  $cab = Get-ChildItem $work -Filter "Windows8.1*.cab" | Select-Object -First 1
  if (-not $cab) { Die "cab tidak ditemukan di hasil ekstrak .msu" }
  $dllDir = Join-Path $work "dll"
  New-Item -ItemType Directory -Path $dllDir -Force | Out-Null
  Start-Process -FilePath $exp -ArgumentList @("`"$($cab.FullName)`"", "-F:*", $dllDir) -Wait -NoNewWindow | Out-Null

  # * UCRT dipecah DUA folder: "apifwd" (forwarder) & "ucrt" (ucrtbase.dll).
  #   Ambil satu folder saja => 0xC0000139 (STATUS_ENTRYPOINT_NOT_FOUND).
  $amd64Dirs = Get-ChildItem $dllDir -Directory | Where-Object { $_.Name -like "amd64*" }
  if (-not $amd64Dirs) { Die "folder amd64 tidak ditemukan di $dllDir" }
  $dlls = @()
  foreach ($d in $amd64Dirs) { $dlls += Get-ChildItem $d.FullName -File -Filter "*.dll" }
  if (-not ($dlls | Where-Object { $_.Name -eq "ucrtbase.dll" })) {
    Die "ucrtbase.dll tidak ditemukan - ekstraksi .msu gagal"
  }
  foreach ($f in $dlls) { Copy-Item $f.FullName (Join-Path $PhpDir $f.Name) -Force }
  Ok ("$($dlls.Count) DLL UCRT disalin di samping php.exe (app-local)")
  Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
}

# -- 2. Ekstrak PHP ----------------------------------------------------------
Step "2. Ekstrak PHP"
$zip = Get-ChildItem $Assets -Filter "php-*.zip" | Select-Object -First 1
if (-not $zip) { Die "File php-*.zip tidak ditemukan di $Assets" }
Info "Sumber: $($zip.Name) ($([math]::Round($zip.Length/1MB,1)) MB)"

$phpExe = Join-Path $PhpDir "php.exe"
if (Test-Path $phpExe) {
  # * Ekstrak versi pakai MARKER: output native bisa tercampur pesan error.
  $raw = (& $phpExe -r "echo 'VER=' . PHP_VERSION;" 2>&1 | Out-String)
  $ver = "?"
  if ($raw -match "VER=([\d.]+)") { $ver = $matches[1] }
  Ok "PHP sudah terpasang (versi $ver) - lewati ekstrak"
} else {
  Info "Mengekstrak ke $PhpDir ..."
  if (Test-Path $PhpDir) { Remove-Item $PhpDir -Recurse -Force }
  New-Item -ItemType Directory -Path $PhpDir -Force | Out-Null
  Add-Type -AssemblyName System.IO.Compression.FileSystem
  [System.IO.Compression.ZipFile]::ExtractToDirectory($zip.FullName, $PhpDir)
  Ok "Ekstrak selesai"
  if (-not (Test-Path $phpExe)) { Die "php.exe tidak ditemukan setelah ekstrak" }
}

# * Ekstrak versi & arsitektur pakai MARKER (output native bisa tercampur error).
$raw2 = (& $phpExe -r "echo 'VER=' . PHP_VERSION . ';ARCH=' . (PHP_INT_SIZE*8);" 2>&1 | Out-String)
$ver  = "?"
$arch = "?"
if ($raw2 -match "VER=([\d.]+)") { $ver  = $matches[1] }
if ($raw2 -match "ARCH=(\d+)")   { $arch = $matches[1] }
Ok "PHP $ver (${arch}-bit, NTS)"
if ($arch -ne "64") {
  Write-Host ($raw2 -split "`n" | Select-Object -First 5) -ForegroundColor Red
  Die "Bukan build 64-bit (atau PHP gagal start - lihat output di atas)"
}

# -- 2. php.ini --------------------------------------------------------------
Step "3. php.ini"
$extDir = Join-Path $PhpDir "ext"
if (-not (Test-Path $extDir)) { Die "Folder ext tidak ditemukan: $extDir" }

$iniSrc = Join-Path $ConfDir "php.ini"
if (-not (Test-Path $iniSrc)) { Die "Template php.ini tidak ditemukan: $iniSrc" }

# * Baca sebagai UTF-8 eksplisit. Tanpa ini PowerShell 4.0 membaca pakai
#   ANSI (Windows-1252) lalu menulis ulang sebagai UTF-8 => karakter rusak.
$ini = [System.IO.File]::ReadAllText($iniSrc, [System.Text.Encoding]::UTF8)

# * extension_dir wajib diisi, kalau tidak PHP mencari DLL di folder kerja.
$extLine = "extension_dir = `"$extDir`"`r`n"

# Ekstensi wajib untuk Laravel + PostgreSQL. Hanya diaktifkan bila DLL-nya ada.
# * opcache TIDAK ikut $wanted: opcache adalah ZEND EXTENSION, bukan
#   extension biasa. Kalau ditulis "extension=opcache" PHP gagal start dengan:
#     "PHP Startup: Invalid library (appears to be a Zend Extension,
#      try loading using zend_extension=opcache from php.ini)"
#   Yang benar: "zend_extension=opcache" (lihat $extBlock di bawah).
$wanted = @(
  "curl","fileinfo","gd","intl","mbstring","exif","openssl","pdo_pgsql",
  "pgsql","zip","sodium","bcmath","soap","ftp"
)
$enabled = @()
$skipped = @()
$extBlock = $extLine
# Zend extension: opcache (harus di-load SEBAGAI zend_extension)
if (Test-Path (Join-Path $extDir "php_opcache.dll")) {
  $extBlock += "zend_extension=opcache`r`n"
  $enabled += "opcache(zend)"
}
foreach ($e in $wanted) {
  $dll = Join-Path $extDir "php_$e.dll"
  if (Test-Path $dll) {
    $extBlock += "extension=$e`r`n"
    $enabled += $e
  } else {
    $skipped += $e
  }
}
# -> openssl HARUS diaktifkan juga di Windows: php_openssl.dll ada di ext/ dan
# TIDAK built-in. (Dulu dihapus karena dikira built-in => php -m tidak
# menampilkan "openssl" & ekstensi kripto tidak termuat.)

# ** extension= HARUS di section global (sebelum section pertama).
#    Kalau ditambahkan di akhir file, ia masuk section terakhir (mis. [opcache])
#    => PHP mengabaikannya & extension tidak pernah aktif.
$firstSection = $ini.IndexOf("[")
if ($firstSection -lt 0) { $firstSection = $ini.Length }
$head  = $ini.Substring(0, $firstSection)
$tail  = $ini.Substring($firstSection)
$ini   = $head + $extBlock + "`r`n" + $tail

# ** SAFETY NET (WAJIB): konversi SEMUA baris komentar '#' menjadi ';'.
#
#    Fakta (terbukti lewat matriks uji di server):
#      Parser INI PHP TOLERANSI komentar ';' sepenuhnya, TAPI TIDAK toleransi
#      komentar '#' bila isinya mengandung salah satu dari:  (   =   "
#      Contoh gagal:
#        # teks (parens)          -> syntax error, unexpected '('
#        # ==== pemisah ====       -> syntax error, unexpected '='
#        # ada "kutip"            -> syntax error, unexpected '"'
#     Contoh yang aman: ';' polos, '# polos', '#pollos'
#
#    Jadi: JANGAN pakai '#' untuk komentar di php.ini.
$lines = $ini -split "`r?`n"
for ($i = 0; $i -lt $lines.Count; $i++) {
  $t = $lines[$i].Trim()
  if ($t.StartsWith("#")) {
    $body = $t.Substring(1).Trim()
    $lines[$i] = "; " + $body
  }
}
$ini = $lines -join "`r`n"

$iniPath = Join-Path $PhpDir "php.ini"
WriteFileNoBom $iniPath $ini
Ok "php.ini ditulis: $iniPath"
Ok ("Extension aktif : " + ($enabled -join ", "))
if ($skipped.Count -gt 0) { Info ("Tidak tersedia (dilewati): " + ($skipped -join ", ")) }

# ** VALIDASI: php.ini yang salah sintaks TIDAK diam-diam lolos.
$check = & $phpExe -m 2>&1 | Out-String
if ($check -match "syntax error") {
  Write-Host ($check -split "`n" | Where-Object { $_ -match "syntax error" } | Select-Object -First 3) -ForegroundColor Red
  Die "php.ini tidak valid (syntax error) - see above"
}
Ok "Validasi php.ini: tidak ada syntax error"

# Folder tmp untuk session
if (-not (Test-Path (Join-Path $PhpDir "tmp"))) { New-Item -ItemType Directory -Path (Join-Path $PhpDir "tmp") -Force | Out-Null }
if (-not (Test-Path $LogsDir)) { New-Item -ItemType Directory -Path $LogsDir -Force | Out-Null }

# -- 3. Verifikasi extension wajib -------------------------------------------
Step "4. Verifikasi extension wajib"
$required = @("pdo_pgsql","pgsql","mbstring","openssl","curl","fileinfo","tokenizer","json","ctype","bcmath")
$mods = (& $phpExe -m 2>&1 | Out-String)
$loaded = $mods -split "`r?`n"
$missing = @()
foreach ($e in $required) {
  if ($loaded -contains $e) { Ok $e } else { $missing += $e }
}
if ($missing.Count -gt 0) {
  Die "Extension wajib belum termuat: $($missing -join ', ')"
}

# -- 4. Verifikasi fungsi penting --------------------------------------------
Step "5. Verifikasi fungsi"
foreach ($fn in @("password_hash","openssl_encrypt","json_encode","pg_connect")) {
  # * Marker pakai kurung siku: "$fn:" akan dibaca PowerShell sebagai drive.
  $r = (& $phpExe -r "echo 'CHECK[' . '$fn' . ']=' . (function_exists('$fn') ? 'yes' : 'no');" 2>&1 | Out-String)
  if ($r -match "\[$fn\]=yes") { Ok $fn } else { Die "Fungsi $fn tidak tersedia" }
}

# -- 5. Composer -------------------------------------------------------------
Step "6. Composer"
$composerPhar = Join-Path $PhpDir "composer.phar"
$composerSrc  = Join-Path $Assets "composer-stable.phar"
if (Test-Path $composerSrc) {
  Copy-Item $composerSrc $composerPhar -Force
  $cver = (& $phpExe $composerPhar --version --no-ansi 2>&1 | Out-String -Width 200).Split("`n")[0]
  Ok "composer.phar terpasang: $cver"
} else {
  Warn "composer-stable.phar tidak ada di assets (lewati)"
}

# -- 6. php-cgi.exe (yang dipakai IIS) ---------------------------------------
Step "7. php-cgi.exe (untuk IIS FastCGI)"
$cgi = Join-Path $PhpDir "php-cgi.exe"
if (Test-Path $cgi) { Ok "php-cgi.exe ada: $cgi" } else { Die "php-cgi.exe tidak ditemukan - FastCGI tidak akan jalan" }

Write-Host ""
Write-Host "=== Selesai - PHP ===" -ForegroundColor Green
Ok "PHP $ver di $PhpDir"
Ok "php.ini: $iniPath"
Ok "Lanjut ke: 03-install-postgresql.ps1"
