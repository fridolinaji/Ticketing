#!/usr/bin/env bash
# ⭐⭐⭐ Runner PROBE KUNCI SEKTOR KARTU STOCK (15 Des 2026)
#
# Menjalankan StockKeyProbe di tablet dan merangkum hasilnya.
# Kartu stock harus ada di reader USB-A tablet.
set -uo pipefail

ADB="/mnt/c/bstools/platform-tools/adb.exe -s 192.168.1.22:5555"
ACTION="id.mdd.ticketing.cardreadervendor.STOCK_KEY_PROBE"
PKG="id.mdd.ticketing.loket.debug"

echo "== ensure tablet alive =="
$ADB get-state 2>&1 | tr -d '\r'

echo "== clear log =="
$ADB logcat -c 2>&1 | tr -d '\r'

echo "== start app (supaya package bukan state stopped) =="
$ADB shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 2

echo "== broadcast $ACTION =="
$ADB shell am broadcast --include-stopped-packages -a $ACTION 2>&1 | tr -d '\r'

echo "== tunggu probe (16 sektor x 3 kandidat, power-cycle tiap) =="
for i in $(seq 1 40); do
  sleep 15
  N=$($ADB logcat -d -s StockKeyProbe 2>&1 | tr -d '\r' | grep -c "probe:" || true)
  echo "  [${i}] baris log=$N"
  if $ADB logcat -d -s StockKeyProbe 2>&1 | tr -d '\r' | grep -q "probe: selesai"; then
    echo "== probe selesai =="
    break
  fi
done

echo
echo "===================== HASIL PROBE ====================="
$ADB logcat -d -s StockKeyProbe 2>&1 | tr -d '\r' | grep "probe:"
echo "======================================================"
