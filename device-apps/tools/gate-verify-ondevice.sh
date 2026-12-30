#!/bin/bash
# ⭐⭐⭐ VERIFIKASI PALANG **ON-DEVICE** (Gate asli Decard P18Q).
#
# 30 Des 2026 — dipakai setelah build v0.4.0 (fix format respons + baud stty).
#
# Cara pakai (WSL):
#   ADB=/mnt/c/bstools/platform-tools/adb.exe
#   $ADB connect 192.168.2.166:5555
#   sh device-apps/tools/gate-verify-ondevice.sh \
#       /home/hype_amd/workspace/ticketing-wahana/device-apps/gate/build/outputs/apk/release/gate-release.apk
#
# Yang dilakukan:
#   1. install APK ke Gate
#   2. jalankan app
#   3. bersihkan logcat
#   4. picu tombol "Tes Palang" di UI (lewat uiautomator)
#   5. tampilkan log GateSerial + GateBarrier (respons mentah!)
#   6. tampilkan audit terbaru di server (opsional)
set -u

ADB="${ADB:-/mnt/c/bstools/platform-tools/adb.exe}"
APK="${1:-}"
SERIAL="${SERIAL:-192.168.2.166:5555}"
PKG="id.mdd.ticketing.gate"
D="$ADB -s $SERIAL"

say() { echo; echo "════ $* ════"; }

say "0. koneksi"
timeout 20 $ADB connect "$SERIAL" 2>&1 | sed 's/^/  /'
timeout 15 $ADB devices | sed 's/^/  /'

if [ -n "$APK" ]; then
  say "1. install APK"
  timeout 240 $D install -r -d "$APK" 2>&1 | tail -5 | sed 's/^/  /'
fi

say "2. bersihkan logcat & jalankan app"
timeout 30 $D logcat -c 2>&1 | sed 's/^/  /'
timeout 40 $D shell "am force-stop $PKG" 2>&1 | sed 's/^/  /'
timeout 40 $D shell "am start -n $PKG/.MainActivity" 2>&1 | tail -3 | sed 's/^/  /'
sleep 12

say "3. cari tombol palang di UI"
timeout 60 $D shell "uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml" > /tmp/gate_ui.xml 2>&1
grep -oE 'text="[^"]+"[^>]*bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' /tmp/gate_ui.xml \
  | grep -iE 'palang|tes|manual|diagnosa|adb' | head -12 | sed 's/^/  /'

say "4. picu 'Tes Palang'"
# ambil koordinat tengah node yang teksnya mengandung "Tes Palang"
BOUNDS=$(grep -oE 'text="[^"]*[Tt]es [Pp]alang[^"]*"[^>]*bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' /tmp/gate_ui.xml | head -1 | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"')
if [ -z "$BOUNDS" ]; then
  echo "  ⚠️  tombol 'Tes Palang' tidak ketemu di dump UI"
  echo "  → buka app manual di layar Gate, lalu tekan 'Tes Palang'"
else
  X=$(echo "$BOUNDS" | sed -E 's/.*\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\].*/\1 \2 \3 \4/' | awk '{print int(($1+$3)/2)}')
  Y=$(echo "$BOUNDS" | sed -E 's/.*\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\].*/\1 \2 \3 \4/' | awk '{print int(($2+$4)/2)}')
  echo "  tap $X $Y  (bounds: $BOUNDS)"
  timeout 40 $D shell "input tap $X $Y" 2>&1 | sed 's/^/  /'
  sleep 10
fi

say "5. LOG — GateSerial (port/baud/mekanisme/respons mentah)"
timeout 60 $D logcat -d -v time 2>/dev/null | grep -E "GateSerial" | tail -25 | sed 's/^/  /'

say "6. LOG — GateBarrier (hasil palang)"
timeout 60 $D logcat -d -v time 2>/dev/null | grep -E "GateBarrier" | tail -25 | sed 's/^/  /'

say "7. LOG — error/denial terkait"
timeout 60 $D logcat -d -v time 2>/dev/null | grep -E "gate-barrier-io|avc: denied" | tail -12 | sed 's/^/  /'

say "8. app masih hidup?"
timeout 40 $D shell "pidof $PKG; dumpsys window | grep -E 'mCurrentFocus|mFocusedApp' | head -2" 2>&1 | sed 's/^/  /'

say "SELESAI"
