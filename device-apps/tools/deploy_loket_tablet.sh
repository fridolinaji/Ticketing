#!/usr/bin/env bash
# ⭐⭐⭐ Deploy APK LOKET ke tablet + verifikasi (T3.5 / 14 Des 2026).
#
#rottling Pakai:
#   bash device-apps/tools/deploy_loket_tablet.sh
#
# Kontrak:
#   - ADB: Windows adb.exe (ADB-over-TCP ke tablet 192.168.1.22:5555)
#   - ⚠️ Micro-USB HARUS DICABUT (kalau nancok ⇒ USB host mati ⇒ reader
#     DECARD tidak pernah enumerate; lihat Laporan Sesi K §3.6)
#   - APK: device-apps/loket/build/outputs/apk/debug/loket-debug.apk
set -euo pipefail

ADB="${ADB:-/mnt/c/bstools/platform-tools/adb.exe}"
SERIAL="${SERIAL:-192.168.1.22:5555}"
PKG="id.mdd.ticketing.loket.debug"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
APK="${APK:-$ROOT/device-apps/loket/build/outputs/apk/debug/loket-debug.apk}"

log() { printf '\n=== %s ===\n' "$1"; }

log "1. Cek koneksi ADB"
if ! "$ADB" -s "$SERIAL" get-state 2>/dev/null | grep -q device; then
  echo "  ❌ tablet tidak 'device' di $SERIAL"
  echo "     - pastikan tablet hidup & WiFi di 192.168.1.22"
  echo "     - jalankan device-apps/tools/reconnect-adb-tcp.sh kalau perlu"
  exit 1
fi
"$ADB" -s "$SERIAL" shell 'echo ALIVE' | tr -d '\r'

log "2. Cek APK"
if [ ! -f "$APK" ]; then
  echo "  ❌ APK tidak ada: $APK"
  echo "     build dulu: cd device-apps && gradle :loket:assembleDebug"
  exit 1
fi
ls -la "$APK"

log "3. Install APK (reinstall, data app dipertahankan)"
"$ADB" -s "$SERIAL" install -r "$APK" 2>&1 | tr -d '\r'

log "4. Force-stop + launch ulang (engine native mengunci reader saat aktif)"
"$ADB" -s "$SERIAL" shell "am force-stop $PKG" >/dev/null 2>&1
sleep 2
"$ADB" -s "$SERIAL" shell "monkey -p $PKG -c android.intent.category.LAUNCHER 1" >/dev/null 2>&1
sleep 12

log "5. Verifikasi versi terpasang"
"$ADB" -s "$SERIAL" shell "dumpsys package $PKG" 2>&1 | tr -d '\r' \
  | grep -E "versionCode|lastUpdateTime" | head -3

log "6. Cek log error fatal setelah launch"
"$ADB" -s "$SERIAL" logcat -d 2>&1 | tr -d '\r' \
  | grep -iE "FATAL EXCEPTION|AndroidRuntime.*$PKG" | tail -5 || true
echo "  (kosong = tidak ada crash)"

log "Selesai"
