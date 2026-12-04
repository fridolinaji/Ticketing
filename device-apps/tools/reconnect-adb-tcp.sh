#!/bin/bash
# ⭐⭐⭐ Sambung ADB over WiFi ke tablet SUNMI (D2 Mini) — pola proven 3 Des 2026.
#
# Akar masalah "unauthorized" di ROM ini: daemon adbd yang baru boot belum
# memuat daftar kunci user (/data/misc/adb/adb_keys) => sesi TCP pertama
# ditolak. Solusi proven: `tcpip 5555` dipanggil SEKALI LAGI => daemon
# restart => kunci ter-load => sesi TCP authorized.
ADB='/mnt/c/bstools/platform-tools/adb.exe'
S="${1:-TN03201E40006}"
IP="${2:-192.168.1.27}"
PORT="${3:-5555}"

echo "=== 1. session USB (sumber kunci device) ==="
timeout 30 "$ADB" devices | tail -3 | sed 's/^/  /'

echo "=== 2. tcpip 5555 (pertama) ==="
timeout 40 "$ADB" -s "$S" tcpip "$PORT" 2>&1 | tail -1 | sed 's/^/  /'
sleep 4

echo "=== 3. connect percobaan 1 ==="
timeout 40 "$ADB" connect "$IP:$PORT" 2>&1 | tail -1 | sed 's/^/  /'
sleep 3

echo "=== 4. tcpip 5555 (KEDUA => daemon restart => kunci ter-load) ==="
timeout 40 "$ADB" -s "$S" tcpip "$PORT" 2>&1 | tail -1 | sed 's/^/  /'
sleep 4

echo "=== 5. connect percobaan 2 ==="
timeout 40 "$ADB" connect "$IP:$PORT" 2>&1 | tail -1 | sed 's/^/  /'
sleep 3
timeout 30 "$ADB" devices | tail -4 | sed 's/^/  /'

echo "=== 6. shell via TCP? ==="
timeout 25 "$ADB" -s "$IP:$PORT" shell "echo ALIVE_VIA_TCP; getprop ro.product.model" 2>&1 | tail -3 | cut -c1-80 | sed 's/^/  /'
