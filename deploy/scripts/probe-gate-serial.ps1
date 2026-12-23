<#
.SYNOPSIS
    Probe perangkat keras palang gerbang pada tablet Gate (DECARD p18q_dual_extend).

.DESCRIPTION
    Menjawab 4 hal yang belum bisa dipastikan tanpa tablet:
      U1  mode/izin  /dev/ttyS2  (boleh dibuka app non-root atau tidak)
      U2  apakah API platform android.serialport.SerialPort ada di firmware ini
      U3  UART mana yang benar-benar AKTIF (/proc/tty/driver/serial)
      U4  adakah USB-serial adapter terpasang (kalau palang diubah ke USB)

    Keluaran akhir: keputusan A (NDK/JNI), B (UsbSerial), atau E (platform API),
    plusmode/izin port dan daftar UART.

.NOTES
    ⚠️  Jalankan di SISI WINDOWS (PowerShell), bukan WSL.
        Bus USB Windows tidak terlihat dari WSL (lihat Recon-Tablet-Gate-Existing.md §1).

    ⚠️  Script ini BELUM pernah dijalankan (tablet sedang tidak terjangkau).
        Jalankan sekali saat tablet tersambung, lalu laporkan output-nya.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\probe-gate-serial.ps1
    powershell -ExecutionPolicy Bypass -File .\probe-gate-serial.ps1 -Adb "C:\path\to\adb.exe"
#>

[CmdletBinding()]
param(
    [string]$Adb = "",
    [string]$Serial = ""
)

$ErrorActionPreference = "Continue"
$script:foundSerialApi = $false

function Write-Section($t) { Write-Host ""; Write-Host ("=" * 78); Write-Host "  $t"; Write-Host ("=" * 78) }
function Write-Ok($t)    { Write-Host "  [OK]   $t" -ForegroundColor Green }
function Write-Warn($t)  { Write-Host "  [CEK]  $t" -ForegroundColor Yellow }
function Write-Bad($t)   { Write-Host "  [GAGAL] $t" -ForegroundColor Red }
function Write-Info($t)  { Write-Host "  $t" }

# ---------------------------------------------------------------- 1. Cari adb
Write-Section "1. Menemukan adb (harus versi Windows)"

if ([string]::IsNullOrWhiteSpace($Adb)) {
    $candidates = @(
        "C:\Program Files (x86)\Minimal ADB and Fastboot\adb.exe",
        "C:\Program Files\Minimal ADB and Fastboot\adb.exe",
        "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe",
        "$env:ANDROID_HOME\platform-tools\adb.exe",
        "$env:ANDROID_SDK_ROOT\platform-tools\adb.exe"
    )
    $cmd = Get-Command adb.exe -ErrorAction SilentlyContinue
    if ($cmd) { $Adb = $cmd.Source }
    else {
        foreach ($c in $candidates) {
            if ($c -and (Test-Path $c)) { $Adb = $c; break }
        }
    }
}
if ([string]::IsNullOrWhiteSpace($Adb) -or -not (Test-Path $Adb)) {
    Write-Bad "adb.exe tidak ditemukan. Jalankan dengan -Adb <path>\adb.exe"
    exit 1
}
Write-Ok "adb: $Adb"
Write-Info ((& $Adb version) | Select-Object -First 1)

# ---------------------------------------------------------------- 2. Device
Write-Section "2. Status perangkat"

$lines = & $Adb devices
$lines | ForEach-Object { Write-Info $_ }

$target = $null
foreach ($l in $lines) {
    if ($l -match "^(\S+)\s+device$") {
        if ([string]::IsNullOrWhiteSpace($Serial)) { $target = $Matches[1]; break }
        elseif ($Matches[1] -eq $Serial) { $target = $Matches[1]; break }
    }
}
if (-not $target) {
    Write-Bad "Tidak ada perangkat berstatus 'device'. Tablet harus di-approve (RSV 'Always allow')."
    exit 1
}
Write-Ok "target: $target"

function Shell($cmd) {
    $out = & $Adb -s $target shell $cmd 2>&1
    return ($out | Out-String).Trim()
}

# ---------------------------------------------------------------- 3. Identitas
Write-Section "3. Identitas perangkat"

Write-Info ("model      : " + (Shell "getprop ro.product.model"))
Write-Info ("android    : " + (Shell "getprop ro.build.version.release") + " (API " + (Shell "getprop ro.build.version.sdk") + ")")
Write-Info ("abi        : " + ((Shell "getprop ro.product.cpu.abi") -split "`n" | Select-Object -First 1))
Write-Info ("uid shell  : " + (Shell "id"))
Write-Info ("selinux    : " + (Shell "getenforce"))
Write-Info ("ip eth0    : " + (Shell "ip -4 addr show eth0 2>/dev/null | grep inet"))

# ---------------------------------------------------------------- 4. U1 port
Write-Section "4. U1 - port serial /dev/ttyS* (mode & izin)"

$ttyList = Shell "ls -l /dev/ttyS* 2>/dev/null"
if ($ttyList) {
    $ttyList -split "`n" | ForEach-Object { Write-Info $_ }
} else {
    Write-Warn "Tidak ada /dev/ttyS* yang terlihat"
}

$ttyS2 = Shell "ls -l /dev/ttyS2 2>/dev/null"
if (-not $ttyS2) { $ttyS2 = Shell "ls -l /dev/ttyS* 2>/dev/null | head -1" }

$othersRW = $false
if ($ttyS2 -match "^([^ ]+)\s+\S+\s+\S+\s+(\S+)\s+.*(/dev/ttyS\d+)$") {
    $perms = $Matches[2]
    Write-Info "izin /dev/ttyS2 = $perms"
    # o+rw (digit terakhir) = world rw  -> app non-root boleh buka
    if ($perms.Length -ge 9 -and $perms[8] -in @('6','7')) { $othersRW = $true }
}

# ---------------------------------------------------------------- 5. U3 UART aktif
Write-Section "5. U3 - UART yang benar-benar aktif"

$uart = Shell "cat /proc/tty/driver/serial 2>/dev/null"
if ($uart) { $uart -split "`n" | ForEach-Object { Write-Info $_ } }
else { Write-Warn "/proc/tty/driver/serial tidak terbaca" }

Write-Info "--- /proc/tty/devices ---"
$devs = Shell "cat /proc/tty/devices 2>/dev/null | grep -i ttyS"
if ($devs) { $devs -split "`n" | ForEach-Object { Write-Info $_ } } else { Write-Warn "ttyS tidak terdaftar di /proc/tty/devices" }

# ---------------------------------------------------------------- 6. U2 platform API
Write-Section "6. U2 - apakah android.serialport.SerialPort ada di firmware"

$fw = Join-Path $env:TEMP "probe-framework.jar"
$haveFw = $false
$fwPath = Shell "ls /system/framework/framework.jar 2>/dev/null | head -1"
if ($fwPath) {
    & $Adb -s $target pull $fwPath $fw 2>&1 | Out-Null
    if (Test-Path $fw) {
        $haveFw = $true
        $bytes = [System.IO.File]::ReadAllBytes($fw)
        $text = [System.Text.Encoding]::ASCII.GetString($bytes)
        if ($text -match "android/serialport/SerialPort") { $script:foundSerialApi = $true; Write-Ok "android.serialport.SerialPort TERDAMADA di framework.jar" }
        else { Write-Warn "android.serialport.SerialPort TIDAK ada di framework.jar" }
        if ($text -match "android/serialport/SerialService") { Write-Info "SerialService juga ada" }
    }
} else {
    Write-Warn "framework.jar tidak ditemukan"
}
if ($haveFw) { Remove-Item $fw -ErrorAction SilentlyContinue }

Write-Info "--- service list (cari 'serial') ---"
$svc = Shell "service list 2>/dev/null | grep -i serial"
if ($svc) { $svc -split "`n" | ForEach-Object { Write-Info $_ } } else { Write-Info "(tidak ada service bernama serial)" }

# ---------------------------------------------------------------- 7. U4 USB
Write-Section "7. U4 - USB device terpasang (cek USB-serial adapter)"

$usb = Shell "lsusb 2>/dev/null"
if (-not $usb) {
    Write-Info "(lsusb tidak tersedia) --- dumpsys usb ---"
    $usb = Shell "dumpsys usb 2>/dev/null | grep -iE 'vendorId|productId|deviceName'"
}
if ($usb) { $usb -split "`n" | Select-Object -First 25 | ForEach-Object { Write-Info $_ } }
else { Write-Warn "tidak bisa membaca daftar USB" }

# ---------------------------------------------------------------- 8. keputusan
Write-Section "8. KEPUTUSAN"

$serialApi = $false
# diset di langkah 6 lewat variabel global
if ($script:foundSerialApi) { $serialApi = $true }

$uartOk = [bool]($uart)
$usbSerial = [bool]($usb -and ($usb -match "1a86|0403|10c4|067b"))

Write-Host ""
if ($othersRW -and $uartOk) {
    Write-Ok "KEPUTUSAN: OPSI A - NDK/JNI + termios (/dev/ttyS2, 9600 8N1)"
    Write-Info "Alasan: izin port terbuka untuk app non-root + UART aktif."
} elseif ($serialApi) {
    Write-Ok "KEPUTUSAN: OPSI E - platform API android.serialport.SerialPort (mekanisme yang sama dengan vendor)"
    Write-Info "Alasan: izin /dev/ttyS2 tidak terbuka untuk app, TETAPI API platform tersedia."
} elseif ($usbSerial) {
    Write-Ok "KEPUTUSAN: OPSI B - felHR85 UsbSerial (USB-serial adapter terpasang)"
    Write-Info "Alasan: ada USB-serial adapter => palang bisa lewat USB, bukan UART."
} else {
    Write-Bad "BELUM ADA KEPUTUSAN - butuh investigasi tambahan"
    Write-Info "Kirim output lengkap ke Aji. Kemungkinan perlu:"
    Write-Info "  (a) chmod pada port di sisi tablet (butuh akses root/engineering), atau"
    Write-Info "  (b) palang disambungkan lewat USB-serial adapter, atau"
    Write-Info "  (c) palang disambungkan ke port UART lain yang aktif."
}
Write-Host ""

Write-Section "Ringkas"
Write-Info ("port serial     : " + ($ttyS2 -split "`n" | Select-Object -First 1))
Write-Info ("UART aktif      : " + $(if ($uartOk) { "YA" } else { "TIDAK TERDETEKSI" }))
Write-Info ("platform API    : " + $(if ($serialApi) { "ADA (Opsi E mungkin dipakai)" } else { "tidak/dideteksi" }))
Write-Info ("USB-serial      : " + $(if ($usbSerial) { "ADA (Opsi B mungkin dipakai)" } else { "tidak" }))
Write-Host ""
Write-Host "  Simpan output ini (Ctrl+C -> 'Select All') lalu kirim ke Aji." -ForegroundColor Cyan
Write-Host ""
