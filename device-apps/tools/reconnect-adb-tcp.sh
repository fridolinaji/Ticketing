#!/bin/bash
# ⭐⭐⭐ Sambung ADB over WiFi ke tablet SUNMI (D2 Mini) — pola proven 3 Des 2026.
#
# Akar masalah "unauthorized" di ROM ini: daemon adbd yang baru boot belum
# memuat daftar kunci user (/data/misc/adb/adb_keys) => sesi TCP pertama
# ditolak. Solusi proven: `tcpip 5555` dipanggil SEKALI LAGI => daemon
# restart => kunci ter-load => sesi TCP authorized.
#
# 4 Des 2026 (sesi C 2C): tambahan untuk tablet yang SUDAH restart:
#  - IP tablet DHCP berubah (.27 -> .13) => dideteksi otomatis, argumen IP opsional.
#  - Entry USB bisa berstatus "unauthorized" (key store di-reset tiap boot)
#    => `tcpip` dipanggil lewat sesi TCP yang SUDAH authorized, bukan USB.
#  - "adb server version mismatch": server adb Linux v36 vs Windows v37 saling
#    mematikan => dipakai HANYA adb.exe Windows (v41).
ADB='/mnt/c/bstools/platform-tools/adb.exe'
S="${1:-TN03201E40006}"
IP_ARG="${2:-}"
PORT="${3:-5555}"

echo "=== 1. session USB (sumber kunci device) ==="
timeout 30 "$ADB" devices | tail -3 | sed 's/^/  /'

# Deteksi IP tablet. Urutan sumber:
#  (a) argumen IP dari pemanggil
#  (b) entry TCP yang sudah aktif di adb server (deteksi lokal, tanpa USB)
#  (c) wlan0 di device (butuh USB authorized)
if [ -z "$IP_ARG" ]; then
  IP=$(timeout 25 "$ADB" devices 2>/dev/null | tr -d '\r' | grep -oE "^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+:$PORT" | head -1 | cut -d: -f1)
fi
if [ -z "$IP" ]; then
  IP=$(timeout 25 "$ADB" -s "$S" shell 'ip addr show wlan0 2>/dev/null | grep -oE "inet [0-9]+\.[0-9]+\.[0-9]+\.[0-9]+" | head -1 | cut -d" " -f2' 2>/dev/null | tr -d '\r\n')
fi
if [ -z "$IP" ]; then
  echo "  ERROR: tidak bisa deteksi IP tablet. Sambung Micro-USB dulu lalu ulangi." >&2
  exit 1
fi
echo "  IP tablet: $IP"

# Target untuk perintah `tcpip`: pakai USB kalau authorized, kalau tidak pakai
# sesi TCP yang sudah jalan (daemon restart akan memutus sesi itu sebentar).
TCP_TARGET="$S"
USB_STATE=$(timeout 20 "$ADB" devices 2>/dev/null | tr -d '\r' | grep -E "^$S[[:space:]]+device$" | head -1)
if [ -z "$USB_STATE" ]; then
  if timeout 20 "$ADB" -s "$IP:$PORT" shell 'echo tcp_ok' 2>/dev/null | tr -d '\r' | grep -q tcp_ok; then
    TCP_TARGET="$IP:$PORT"
    echo "  USB tidak authorized; pakai sesi TCP existing untuk tcpip"
  else
    echo "  ERROR: tidak ada jalur authorized (USB maupun TCP). Sambung Micro-USB lalu ulangi." >&2
    exit 1
  fi
fi

echo "=== 2. tcpip $PORT (pertama) ==="
timeout 40 "$ADB" -s "$TCP_TARGET" tcpip "$PORT" 2>&1 | tail -1 | sed 's/^/  /'
sleep 4

echo "=== 3. connect percobaan 1 ==="
timeout 40 "$ADB" connect "$IP:$PORT" 2>&1 | tail -1 | sed 's/^/  /'
sleep 3

# Sesi TCP pertama biasanya ditolak; daemon perlu restart sekali lagi agar
# kunci ter-load => sesi kedua authorized.
#
# ⭐⭐⭐ 7 Des 2026 — TEMUAN PENTING (lihat Laporan-Status-2026-12-07-Sesi-C-2H.md
# §5.3): `tcpip` ke-2 **HARUS lewat USB** (sesi yang authorized). Dulu script
# ini menjalankannya lewat sesi TCP yang justru sedang unauthorized, sehingga
# perintah ditolak ("check for a confirmation dialog") dan TCP tidak pernah
# authorized. Urutan yang terbukti berhasil:
#     adb -s <USB> tcpip 5555   # restart daemon => kunci ter-load
#     adb connect <IP>:5555     # sekarang authorized
# Fallback ke TCP hanya dipakai bila sesi USB sudah tidak authorized.
if timeout 20 "$ADB" devices 2>/dev/null | tr -d '\r' | grep -qE "^$S[[:space:]]+device$"; then
    SECOND_TARGET="$S"
    echo "  (lewat USB — sesi authorized)"
else
    SECOND_TARGET="$IP:$PORT"
    echo "  (lewat TCP — USB tidak authorized)"
fi
echo "=== 4. tcpip $PORT (KEDUA => daemon restart => kunci ter-load) ==="
timeout 40 "$ADB" -s "$SECOND_TARGET" tcpip "$PORT" 2>&1 | tail -1 | sed 's/^/  /'
sleep 5

echo "=== 5. connect percobaan 2 ==="
timeout 40 "$ADB" connect "$IP:$PORT" 2>&1 | tail -1 | sed 's/^/  /'
sleep 3
timeout 30 "$ADB" devices | tail -4 | sed 's/^/  /'

echo "=== 6. shell via TCP? ==="
timeout 25 "$ADB" -s "$IP:$PORT" shell "echo ALIVE_VIA_TCP; getprop ro.product.model" 2>&1 | tail -3 | cut -c1-80 | sed 's/^/  /'

# Cetak IP final supaya pemanggil bisa pakai tanpa menebak.
echo "=== 7. RINGKASAN ==="
echo "  ADB_TCP_TARGET=$IP:$PORT"
