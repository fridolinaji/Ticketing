#!/usr/bin/env bash
# =============================================================================
# Eksekusi aktivasi kartu 54082C39 di tablet (Fase 2 + Fase 3)
# =============================================================================
# Prasyarat: ADB over TCP ke tablet sudah `device` (T2mini).
# Pakai:  bash vendor/mdd/tools/run_activation_54082C39.sh
#
# Script ini:
#   1. Cek ADB + reader DECARD
#   2. Backup dump (opsional, reader di PC)
#   3. Re-persona native (WRITE) via POST_PERSONO_PROBE
#   4. Verifikasi lewat logcat + CARD_FULL_DUMP
#   5. Registrasi ke backend via LOKET UI (manual oleh Aji) atau API
#
# ⛔ TIDAK menyentuh GATE/deduct. ⛔ TIDAK menulis kartu venue CB77F59F.
# =============================================================================
set -uo pipefail

ADB="/mnt/c/bstools/platform-tools/adb.exe"
S="${ANDROID_SERIAL:-192.168.1.22:5555}"
PKG="id.mdd.ticketing.loket.debug"
PROBE_PKG="id.mdd.ticketing.cardreadervendor"
DUMP_DIR="/home/hype_amd/workspace/ticketing-wahana/vendor/mdd/dumps"

say() { printf '\n=== %s ===\n' "$*"; }
ads() { "$ADB" -s "$S" "$@"; }

# ── 1. Cek koneksi ADB ───────────────────────────────────────────────────────
say "1. Cek ADB"
if ! ads shell 'echo ALIVE_TCP' 2>/dev/null | tr -d '\r' | grep -q ALIVE_TCP; then
  echo "GAGAL: ADB tidak hidup di $S."
  echo "  Jalankan runbook: https://panduan-obsidian/Panduan-Connect-Hardware.md §0e"
  echo "  (colok Micro-USB ke PC -> adb tcpip 5555 -> cabut lagi)"
  exit 2
fi
ads shell 'echo ALIVE_TCP; getprop ro.product.model; getprop ro.build.version.release' | tr -d '\r'

# ── 2. Cek reader DECARD ────────────────────────────────────────────────────
say "2. Cek reader DECARD (USB host di tablet)"
ads shell 'logcat -d -t 300 | grep -iE "UsbAttach|Added device|vid=9595|DC.Ltd" | tail -5' | tr -d '\r'
echo "--- cek via vendor probe (CARD_FULL_DUMP akan gagal kalau reader mati) ---"

# ── 3. Stop LOKET (engine native mengunci reader) ───────────────────────────
say "3. Stop LOKET & bersihkan logcat"
ads shell "am force-stop $PKG" | tr -d '\r'
sleep 2
# ⛔ PENTING: `force-stop` membuat package berstatus "stopped" ⇒ broadcast TIDAK
#    sampai ke receiver (dibuktikan 14 Des: probe diam tanpa error).
#    Solusi: launch app sekali via monkey agar state stopped dibongkar.
ads shell "monkey -p $PKG -c android.intent.category.LAUNCHER 1" >/dev/null 2>&1
sleep 6
ads logcat -c 2>/dev/null
echo "LOKET di-force-stop, di-launch sekali (buka state stopped), logcat dibersihkan."

# ── 3b. Tunggu reader DECARD ter-enumerate ──────────────────────────────────
say "3b. Tunggu reader DECARD (USB host tablet)"
for i in $(seq 1 12); do
  n=$(ads shell 'ls /sys/bus/usb/devices/ | wc -l' 2>/dev/null | tr -d '\r\n ')
  ports=$(ads shell 'dumpsys usb | grep -A1 "USB Port State" | tail -1' 2>/dev/null | tr -d '\r\n ')
  echo "  t=$((i*5))s devices=$n portstate='$ports'"
  if [ "${n:-0}" -gt 0 ] 2>/dev/null; then
    echo "  ✅ reader ter-enumerate ($n device USB)"
    break
  fi
  sleep 5
done

# ── 4. Re-persona native (WRITE) ────────────────────────────────────────────
# ── 3c. Pre-flight: pastikan kartu target terdeteksi ────────────────────────
say "3c. Pre-flight: deteksi kartu (harus UID 54082C39)"
ads shell "am broadcast -a ${PROBE_PKG}.PROBE -p $PKG" >/dev/null 2>&1
sleep 14
ads logcat -d 2>&1 | tr -d '\r' | grep -E "CardProbe: (KARTU TERDETEKSI|UID_CARD =|dc_open)" | tail -4

say "4. Re-persona native (WRITE ke kartu 54082C39)"
echo "Menjalankan POST_PERSONO_PROBE (delta default 31536000 dtk = 365 hari)..."
ads shell "am broadcast -a ${PROBE_PKG}.POST_PERSONO_PROBE -p $PKG" | tr -d '\r'
echo "Menunggu probe selesai (maks 150 detik)..."
sleep 90

say "5. Log probe (VendorPostPerso)"
ads logcat -d -s VendorPostPerso:V MddNativeEngine:V MddNativeActivationPort:V BasicOper:V 2>/dev/null | tr -d '\r' | tail -60

say "6. Log errors (jika ada)"
ads logcat -d 2>/dev/null | tr -d '\r' | grep -iE "VendorPostPerso.*(GAGAL|error|0x[0-9a-f]{4})" | tail -20

# ── 7. Dump semua blok dari tablet ──────────────────────────────────────────
say "7. Dump 64 blok dari tablet (CARD_FULL_DUMP — TAG=VendorCardDump)"
ads shell "am broadcast -a ${PROBE_PKG}.CARD_FULL_DUMP -p $PKG" | tr -d '\r'
sleep 45
ads logcat -d -s VendorCardDump:V 2>/dev/null | tr -d '\r' | tail -80

# ── 8. Ringkasan ─────────────────────────────────────────────────────────────
say "8. Ringkasan & langkah berikutnya"
echo "Cek manual:"
echo "  * expiry persona baru harus >= $(date -d '+364 days' +%Y-%m-%d 2>/dev/null || echo '2027-12-14')"
echo "  * regDb harus BEDA dari 1764110978000000"
echo "  * tipe kartu = 3"
echo ""
echo "Dump PC baseline : ${DUMP_DIR}/pre-54082C39.txt"
echo "Dump tablet      : logcat VendorCardFullDump (bandingkan manual)"
echo ""
echo "Langkah manual berikutnya (Aji):"
echo "  1. Buka LOKET di tablet -> tap kartu -> 'Daftarkan kartu ini'"
echo "  2. Verifikasi DB: cd backend && php artisan tinker --execute='...'"
echo "  3. Top Up -> buktikan saldo_fisik == saldo_server"

say "SELESAI (parsing log di atas)"
