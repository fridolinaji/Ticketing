#!/usr/bin/env bash
# ⭐⭐⭐ Runner PROBE WRITE + SW EKSPLISIT (15 Des 2026, Fase 1).
#
# Menjalankan RawApduWriteProbe di tablet dan merangkum hasil per jalur tulis:
#   W1 dc_write_hex blok 4        W4 procommandInt_hex blok 4
#   W2 pro_commandhex PCSC blok 4 W5/W6 trailer (hanya bila W1..W4 gagal)
#   W3 pro_commandhex A2+CRC blok 4
#
# Prasyarat:
#  - Micro-USB DICABUT (USB-A host reader tidak enumerate selama Micro-USB colok)
#  - kartu stock sacrificial CBD9049F di reader USB-A
#
# ⭐ MODE MENETAP: broadcast diulang tiap 15 detik selama MAX_WAIT_MENIT.
#    Begitu kartu stock `CBD9049F` disentuh ke reader, probe langsung jalan
#    tanpa perlu perintah manual lagi.
#
# Jalankan:  bash device-apps/tools/run_raw_apdu_probe.sh [menit]
set -uo pipefail

ADB="/mnt/c/bstools/platform-tools/adb.exe -s 192.168.1.22:5555"
PKG="id.mdd.ticketing.loket.debug"
ACTION="id.mdd.ticketing.cardreadervendor.RAW_APDU_WRITE_PROBE"
TAG="RawApduWrite"
MAX_WAIT_MENIT="${1:-10}"

echo "=== 1. koneksi tablet ==="
timeout 60 /mnt/c/bstools/platform-tools/adb.exe connect 192.168.1.22:5555 2>&1 | tr -d '\r'
timeout 30 /mnt/c/bstools/platform-tools/adb.exe devices -l 2>&1 | tr -d '\r' | grep "192.168.1.22" || {
  echo "GAGAL: tablet tidak connect via TCP"; exit 2; }

echo "=== 2. bersihkan log lama ==="
$ADB logcat -c 2>/dev/null

echo "=== 3. mode menetap — menunggu kartu, probe tiap 15 detik (maks $MAX_WAIT_MENIT menit) ==="
$ADB shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
deadline=$(( $(date +%s) + MAX_WAIT_MENIT * 60 ))
found=0
while [ "$(date +%s)" -lt "$deadline" ]; do
  $ADB shell am broadcast --include-stopped-packages -a "$ACTION" >/dev/null 2>&1
  sleep 15
  if $ADB logcat -d -s "$TAG" 2>/dev/null | grep -qE "uid=[0-9A-F]{8}"; then
    echo "  ✅ KARTU TERDETEKSI — menunggu probe selesai"
    found=1
    break
  fi
  printf "  . masih menunggu kartu (%s)\n" "$(date +%H:%M:%S)"
done

if [ "$found" -eq 0 ]; then
  echo "  ⚠️  kartu tidak terdeteksi dalam $MAX_WAIT_MENIT menit — probe tetap jalan, cek hasil di bawah"
fi

echo "=== 4. tunggu hasil probe ==="
for i in $(seq 1 20); do
  sleep 5
  if $ADB logcat -d -s "$TAG" 2>/dev/null | grep -q "probe: selesai"; then
    echo "  selesai setelah ~$((i * 5)) detik"; break
  fi
done

echo "=== 5. hasil ==="
$ADB logcat -d -s "$TAG" 2>/dev/null | sed 's/^.*RawApduWrite: //' | grep -v "^$"

echo "=== 6. backup file on-device ==="
$ADB shell "run-as $PKG ls -l files/backup/ 2>/dev/null" 2>&1 | tr -d '\r' | grep -v "^$" || true
