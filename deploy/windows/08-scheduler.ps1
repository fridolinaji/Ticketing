# =============================================================================
# 08-scheduler.ps1 - Task Scheduler untuk artisan schedule:run & queue:work
# =============================================================================
# Windows tidak punya systemd timer. Job berulang harus didaftarkan ke Task
# Scheduler. Dua task dibuat:
#   Ticketing-Schedule : schedule:run setiap menit
#   Ticketing-Queue    : queue:work berjalan terus (start saat boot)
#
# Catatan PS 4.0: New-ScheduledTask* tidak tersedia (modul PSDesiredState
# tidak ada di Server 2012 R2), jadi task dibuat lewat schtasks.exe.
# =============================================================================

param(
  [string]$Root    = "D:\Aplikasi\Ticketing",
  [string]$Php     = "D:\Aplikasi\Ticketing\php\php.exe",
  [string]$AppDir  = "D:\Aplikasi\Ticketing\app"
)

$ErrorActionPreference = "Continue"
function Ok($m)  { Write-Host ("  [OK] " + $m) -ForegroundColor Green }
function Info($m) { Write-Host ("  [i] " + $m) -ForegroundColor DarkGray }
function Die($m)  { Write-Host ("  [X] " + $m) -ForegroundColor Red; exit 1 }

Write-Host "=== 08. Registrasi Task Scheduler ===" -ForegroundColor Cyan
if (-not (Test-Path $Php)) { Die "php.exe tidak ditemukan: $Php" }

$phpFull = '"' + $Php + '"'
$batDir  = "$Root\bat"
if (-not (Test-Path $batDir)) { New-Item -ItemType Directory -Path $batDir -Force | Out-Null }

# --- wrapper .cmd supaya quoting & working directory benar ---
$batSchedule = @"
@echo off
cd /d "$AppDir"
$phpFull artisan schedule:run >> "$Root\logs\schedule.log" 2>&1
"@
$batQueue = @"
@echo off
cd /d "$AppDir"
$phpFull artisan queue:work --tries=3 --max-time=3600 --sleep=3 >> "$Root\logs\queue.log" 2>&1
"@
$enc = New-Object System.Text.ASCIIEncoding
[System.IO.File]::WriteAllText("$batDir\run-schedule.cmd", ($batSchedule -replace "`r?`n","`r`n"), $enc)
[System.IO.File]::WriteAllText("$batDir\run-queue.cmd",    ($batQueue    -replace "`r?`n","`r`n"), $enc)
Ok "Wrapper .cmd dibuat di $batDir"

# --- Task: schedule:run tiap menit ---
& schtasks.exe /delete /tn "Ticketing-Schedule" /f 2>&1 | Out-Null
$out = (& schtasks.exe /create /tn "Ticketing-Schedule" /tr "`"$batDir\run-schedule.cmd`"" /sc minute /mo 1 /ru SYSTEM /rl HIGHEST /f 2>&1 | Out-String)
if ($out -match "SUCCESS|TASK") { Ok "Task 'Ticketing-Schedule' dibuat (setiap menit)" }
else { Die ("Gagal membuat task schedule: " + ($out -replace "`r?`n"," | ")) }

# --- Task: queue:work, jalan saat boot, berulang tiap 5 menit ---
& schtasks.exe /delete /tn "Ticketing-Queue" /f 2>&1 | Out-Null
$out2 = (& schtasks.exe /create /tn "Ticketing-Queue" /tr "`"$batDir\run-queue.cmd`"" /sc minute /mo 5 /ru SYSTEM /rl HIGHEST /f 2>&1 | Out-String)
if ($out2 -match "SUCCESS|TASK") { Ok "Task 'Ticketing-Queue' dibuat (queue:work, tiap 5 menit)" }
else { Die ("Gagal membuat task queue: " + ($out2 -replace "`r?`n"," | ")) }

# --- juga jalankan sekali sekarang untuk memastikan tidak error ---
Write-Host "  -- uji manual --" -ForegroundColor Cyan
Push-Location $AppDir
$probe = (& $Php artisan schedule:list --no-ansi 2>&1 | Out-String)
Pop-Location
$err = $probe -match "Fatal error|Exception|not defined"
if ($err) { Write-Host ("  [!] schedule:list bermasalah: " + (($probe -split "`r?`n" | Select-Object -First 2) -join " | ")) -ForegroundColor Yellow }
else { Ok "artisan schedule:list berjalan normal" }

Write-Host ""
Write-Host "  Daftar task Ticketing:" -ForegroundColor Cyan
$list = (& schtasks.exe /query /fo LIST /v 2>&1 | Out-String)
$blocks = $list -split "`r?`n`r?`n"
foreach ($b in $blocks) {
  if ($b -match "Ticketing-(Schedule|Queue)") {
    $n = ([regex]::Match($b, "TaskName:\s*(\S+)")).Groups[1].Value
    $st = ([regex]::Match($b, "Status:\s*(.+)")).Groups[1].Value.Trim()
    $nx = ([regex]::Match($b, "Next Run Time:\s*(.+)")).Groups[1].Value.Trim()
    Write-Host ("    " + $n + " | status=" + $st + " | next=" + $nx) -ForegroundColor DarkGray
  }
}
Write-Host ""
Write-Host "=== 08 selesai ===" -ForegroundColor Cyan
