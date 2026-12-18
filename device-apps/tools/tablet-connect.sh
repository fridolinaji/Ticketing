#!/usr/bin/env bash
# ⭐⭐⭐ HELPER KONEKSI TABLET LOKET — Windows/WSL (18 Des 2026).
#
# Fungsi:
#   1. Temukan adb.exe di Windows (WSL TIDAK bisa akses USB langsung).
#   2. Pilih port server adb yang BEBAS (5037 sering sudah dipakai proses lain).
#   3. Pastikan device terlihat & berstatus `device` (bukan `offline`).
#   4. Pasang tunnel `adb reverse tcp:8010 tcp:8010` ⇒ tablet bisa akses
#      server yang jalan di WSL lewat `http://127.0.0.1:8010/`.
#   5. Verifikasi dari tablet: API harus balas HTTP 401 (device.auth).
#
# ⚠️ KENAPA perlu `adb reverse`?
#   Server Laravel jalan DI DALAM WSL2 (mode NAT). Tablet di LAN tidak bisa
#   menjangkau 192.168.1.24:8010 (dibuktikan: ping 100% loss + TCP timeout,
#   padahal tablet bisa reach router 192.168.1.1). Tunnel USB lewat
#   `adb reverse` membuat `127.0.0.1:8010` di tablet ⇒ forwarded ke PC.
#
# ⚠️ Tunnel HILANG kalau: kabel dicabut/discolok, adb server di-restart, atau
#   tablet di-reboot. Jalankan ulang script ini.
#
# Pakai:
#   bash device-apps/tools/tablet-connect.sh          # connect + tunnel + verify
#   bash device-apps/tools/tablet-connect.sh --status # cek saja
set -uo pipefail

STATUS_ONLY=0
[ "${1:-}" = "--status" ] && STATUS_ONLY=1

SCRATCH="/home/hype_amd/.hermes/profiles/ticketing/cache/scratch"
mkdir -p "$SCRATCH"

# ── 1. Cari adb.exe Windows ─────────────────────────────────────────────
ADB=""
for cand in \
  "/mnt/c/bstools/platform-tools/adb.exe" \
  "/mnt/c/Program Files (x86)/Minimal ADB and Fastboot/adb.exe" \
  "/mnt/c/Users/$USER/AppData/Local/Android/Sdk/platform-tools/adb.exe"
do
  [ -f "$cand" ] && { ADB="$cand"; break; }
done
[ -n "$ADB" ] || { echo "❌ adb.exe tidak ditemukan di Windows"; exit 1; }
echo "adb   : $ADB"

# ── 2. Cari port server adb yang MEMANGmemegang device ─────────────────────
# ⭐ 5037 sering TERPAKAI proses lain di Windows ⇒ error "cannot bind ...
#    (10048)". Jadi kita coba beberapa port.
# ⭐ PENTING: kalau ada server adb yang SUDAH jalan di suatu port dan device
#    terlihat di sana ⇒ pakai port itu (jangan start server baru, nanti
#    device jadi tidak terlihat karena daemon lain yang memegang koneksi).
ADB_PORT=""
FALLBACK_PORT=""
for port in 5038 5037 5039 5040 5041; do
  out="$(timeout 10 "$ADB" -P "$port" devices 2>&1 | tr -d '\r')"
  if printf '%s' "$out" | grep -q "cannot bind"; then
    continue                      # port dipakai proses lain
  fi
  status="$(printf '%s' "$out" | awk 'NR>1 && $2!="" {print $2; exit}')"
  if [ -n "$status" ]; then
    ADB_PORT="$port"
    break                         # device terlihat di port ini
  fi
  [ -n "$FALLBACK_PORT" ] || FALLBACK_PORT="$port"
done
[ -n "$ADB_PORT" ] || ADB_PORT="$FALLBACK_PORT"
[ -n "$ADB_PORT" ] || { echo "❌ tidak ada port server adb yang bisa dipakai (5037-5041)"; exit 1; }
echo "port  : $ADB_PORT"

adb_run() { "$ADB" -P "$ADB_PORT" "$@"; }   # ⚠️ jangan pakai variabel string ("$ADBS ..."), space-nya bikin jadi 1 argumen

# ── 3. Device harus status `device` (bukan offline/unauthorized) ────────
get_status() {
  adb_run devices 2>/dev/null | tr -d '\r' \
    | awk 'NR>1 && $2!="" {print $2; exit}'
}
STATUS="$(get_status)"
echo "device: ${STATUS:-<tidak terlihat>}"

if [ "$STATUS" != "device" ]; then
  echo ""
  echo "⚠️  Device belum siap untuk dipakai."
  if [ "$STATUS" = "offline" ]; then
    echo "   'offline' = adbd di tablet tidak merespons ⇒ CABUT-COLOK kabel USB,"
    echo "   atau matikan/nyalakan 'USB debugging' di Developer Options tablet."
  elif [ -z "$STATUS" ]; then
    echo "   Tablet tidak terdeteksi sama sekali ⇒:"
    echo "   1) cek kabel USB (harus kabel DATA, bukan charge-only)"
    echo "   2) Developer Options → USB debugging → ON"
    echo "   3) cabut-colok kabel"
  else
    echo "   Status device = $STATUS ⇒ buka dialog 'Allow USB debugging' di tablet."
  fi
  echo ""
  echo "💡 Tips: kalau tetap 'offline', restart server adb:"
  echo "   adb_run kill-server"
  exit 1
fi

# ── 4. Tunnel reverse ───────────────────────────────────────────────────
if [ "$STATUS_ONLY" = "1" ]; then
  echo "reverse:"; adb_run reverse --list 2>/dev/null | tr -d '\r' | sed 's/^/  /'
  exit 0
fi

echo ""
echo "=== pasang tunnel adb reverse tcp:8010 tcp:8010 ==="
adb_run reverse tcp:8010 tcp:8010 2>/dev/null | tr -d '\r'
adb_run reverse --list 2>/dev/null | tr -d '\r' | sed 's/^/  /'

# ── 5. Verifikasi dari tablet ───────────────────────────────────────────
echo ""
echo "=== verifikasi dari tablet → http://127.0.0.1:8010/ ==="
CODE="$(adb_run shell "curl -s -o /dev/null -w '%{http_code}' -X POST http://127.0.0.1:8010/dolan/v1/gate/sync -H 'Content-Type: application/json' -d '{}'" 2>/dev/null | tr -d '\r' | tail -1)"
if [ "$CODE" = "401" ]; then
  echo "  ✅ HTTP 401 — API hidup & device.auth aktif ⇒ BASE URL tablet: http://127.0.0.1:8010/"
else
  echo "  ⚠️  dapat: '${CODE:-<kosong>}' — pastikan server Laravel jalan:"
  echo "     cd backend && /home/hype_amd/.local/bin/php artisan serve --host=0.0.0.0 --port=8010"
fi

echo ""
echo "=== ringkasan untuk Aji ==="
cat <<'EOF'
  Tablet        : T2mini · Android 7.1.1 (SDK 25) · armeabi-v7a
  APK terpasang : id.mdd.ticketing.loket        (release, HTTPS-only)
                  id.mdd.ticketing.loket.debug  (debug, boleh HTTP LAN)
  Untuk pilot   : PAKAI YANG DEBUG (server pilot masih HTTP)
  Base URL      : http://127.0.0.1:8010/   (WAJIB diakhiri /)
  7 field       : jalankan  bash device-apps/tools/loket-setup-values.sh
  Efek          : release TIDAK bisa konek ke HTTP (Android blokir cleartext)
EOF
