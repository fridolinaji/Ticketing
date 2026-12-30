@echo off
REM =============================================================================
REM  gate-remote-fix.bat  —  Gate Decard P18Q
REM  Tahap 1: nyalakan ADB over TCP (5555) tanpa reboot
REM  Tahap 2: tes palang yang menentukan (semua port UART + respons mentah)
REM
REM  CARA PAKAI:
REM    1. Colok kabel USB ke PC.
REM    2. Klik dua kali file ini.
REM    3. Tunggu sampai selesai (1-2 menit).
REM
REM  ⭐ Script ini TIDAK mengubah sys.usb.* dan TIDAK melakukan reboot.
REM  ⭐ File hasil tes ditarik otomatis ke folder Desktop\Gate-P18Q-Result
REM =============================================================================
setlocal EnableDelayedExpansion
chcp 65001 >nul 2>&1
cd /d "%~dp0"
title Gate P18Q - ADB TCP + Tes Palang

echo ==============================================================================
echo  GATE P18Q - ADB TCP (FASE A) + TES PALANG MENENTUKAN
echo ==============================================================================
echo.

set "ADB="
where adb >nul 2>&1 && set "ADB=adb"
if not defined ADB if exist "C:\bstools\platform-tools\adb.exe" set "ADB=C:\bstools\platform-tools\adb.exe"
if not defined ADB if exist "%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe" set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
if not defined ADB (
  echo [ERROR] adb.exe tidak ditemukan. Taruh adb.exe di folder yang sama dengan file .bat ini.
  pause & exit /b 1
)
echo [INFO] ADB : %ADB%
%ADB% start-server >nul 2>&1

echo.
echo [1/7] Mengecek device via USB...
%ADB% devices
echo.

echo [2/7] Menyalakan ADB over TCP (tanpa reboot)...
if not exist "enable-adb-tcp.sh" (
  echo [ERROR] enable-adb-tcp.sh tidak ditemukan di folder ini.
  pause & exit /b 1
)
%ADB% push "enable-adb-tcp.sh" /sdcard/enable-adb-tcp.sh
%ADB% shell sh /sdcard/enable-adb-tcp.sh
echo.

echo [3/7] Mendeteksi IP Gate...
set "GATEIP="
for /f "tokens=*" %%i in ('%ADB% shell "ip -f inet addr show wlan0 2>/dev/null ^| grep -o ''inet [0-9.]*'' ^| cut -d'' '' -f2"') do (
  if not defined GATEIP set "GATEIP=%%i"
)
if not defined GATEIP (
  for /f "tokens=*" %%i in ('%ADB% shell getprop dhcp.wlan0.ipaddress') do (
    if not defined GATEIP set "GATEIP=%%i"
  )
)
if not defined GATEIP set "GATEIP=192.168.2.166"
echo  IP Gate : %GATEIP%
echo.

echo [4/7] Menghubungkan ADB over WiFi ke %GATEIP%:5555 ...
set "OK="
for %%n in (1 2 3 4 5 6) do (
  if not defined OK (
    %ADB% connect %GATEIP%:5555 >nul 2>&1
    timeout /t 4 /nobreak >nul
    %ADB% devices | find "%GATEIP%:5555" | find "device" >nul 2>&1 && set "OK=1"
  )
)
if not defined OK (
  echo.
  echo [WARN] Gagal konek ke %GATEIP%:5555 lewat WiFi.
  echo        Mencoba kembali lewat kabel USB...
  %ADB% devices
  echo        Log di device: adb shell cat /sdcard/adb-tcp-enable.log
  echo.
  echo        PENTING: kalau script "stop adbd / start adbd" memutus sesi USB,
  echo        jalankan file ini LAGI dengan kabel terpasang (TCP menyala setelahnya).
  pause & exit /b 2
)
echo  [OK] Terhubung via WiFi.
echo.

echo [5/7] Memasang APK Gate terbaru (bila ada di folder ini)...
if exist "gate-release.apk" (
  echo  gate-release.apk ditemukan -> dipasang...
  %ADB% -s %GATEIP%:5555 install -r --abi armeabi-v7a "gate-release.apk"
) else (
  echo  [SKIP] gate-release.apk tidak ada di folder ini.
)
echo.

echo [6/7] Menjalankan TES PALANG di device (semua port UART + sweep channel)...
%ADB% -s %GATEIP%:5555 push "gate-barrier-test.sh" /sdcard/gate-barrier-test.sh
%ADB% -s %GATEIP%:5555 shell sh /sdcard/gate-barrier-test.sh
echo.

echo [7/7] Menarik hasil tes ke PC...
set "RES=%USERPROFILE%\Desktop\Gate-P18Q-Result"
if not exist "%RES%" mkdir "%RES%"
%ADB% -s %GATEIP%:5555 pull /sdcard/gate-barrier-diag.txt "%RES%\gate-barrier-diag.txt"
%ADB% -s %GATEIP%:5555 pull /sdcard/adb-tcp-enable.log "%RES%\adb-tcp-enable.log"

echo.
echo ==============================================================================
echo  SELESAI.
echo  Hasil tes  : %RES%\gate-barrier-diag.txt
echo  ADB WiFi   : %GATEIP%:5555  (kabel USB boleh dicabut)
echo ==============================================================================
echo  Bibit "Balasan gerbang" dari app akan dikirim juga ke logcat.
echo.
pause
endlocal
