#!/usr/bin/env bash
# ⭐⭐⭐ Helper setup APK LOKET (layar provisioning 7 field).
#
# Fungsi: MENAMPILKAN nilai yang perlu diketik operator di tablet Loket.
#   - Device Token   → dibaca dari backend/.env (SEED_DEVICE_TOKEN)
#   - Shared Key     → di-export dari server via `gate:device-key export`
#   - field lain     → ditanyakan / diambil dari DB
#
# ⚠️ OUTPUT INI MENGANDUNG SECRET. Jangan di-share, jangan di-screenshot,
#    jangan di-paste ke chat/dokumen. Jalankan langsung di terminal Aji,
#    lalu tempel langsung ke tablet.
#
# ⚠️ Token TIDAK bisa dibaca dari DB (disimpan bcrypt) ⇒ sumbernya hanya
#    backend/.env atau pairing (khusus Gate).
#
# Pakai:
#   bash device-apps/tools/loket-setup-values.sh              # tampilkan semua
#   bash device-apps/tools/loket-setup-values.sh --no-secret  # tanpa secret
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
BACKEND="$ROOT/backend"
ENVFILE="$BACKEND/.env"
SHOW_SECRET=1
for arg in "$@"; do
  case "$arg" in
    --no-secret) SHOW_SECRET=0 ;;
    -h|--help) sed -n '2,20p' "${BASH_SOURCE[0]}"; exit 0 ;;
  esac
done

log() { printf '\n=== %s ===\n' "$1"; }
fail() { printf '\n❌ %s\n' "$1" >&2; exit 1; }

[ -f "$ENVFILE" ] || fail "backend/.env tidak ditemukan: $ENVFILE"
cd "$BACKEND"

# ── 1. Device token dari .env (TIDAK dari DB — bcrypt tak bisa dibalik) ──
read_token() {
  python3 - "$ENVFILE" <<'PY'
import re, sys
for line in open(sys.argv[1], encoding='utf-8'):
    if line.startswith('SEED_DEVICE_TOKEN='):
        v = line.split('=', 1)[1].strip().strip('"').strip("'")
        print(v)
        break
PY
}
TOKEN="$(read_token)"
[ -n "$TOKEN" ] || fail "SEED_DEVICE_TOKEN kosong/tidak ada di backend/.env"

# ── 2. Data terminal & kredensial dari DB ────────────────────────────────
read_db() {
  php artisan tinker --execute="
\$m = \App\Models\Merchant::query()->orderBy('id')->first();
echo 'MID='.(\$m ? \$m->code : '-').PHP_EOL;
\$t = \App\Models\Terminal::query()->orderBy('id')->first();
echo 'TID='.(\$t ? \$t->terminal_code : '-').PHP_EOL;
\$c = \App\Models\DeviceCredential::query()->orderBy('id')->first();
echo 'SN='.(\$c && \$c->sn ? \$c->sn : '-').PHP_EOL;
" 2>/dev/null
}
DBINFO="$(read_db)"
MID="$(printf '%s\n' "$DBINFO" | sed -n 's/^MID=//p')"
TID="$(printf '%s\n' "$DBINFO" | sed -n 's/^TID=//p')"
SN="$(printf '%s\n' "$DBINFO" | sed -n 's/^SN=//p')"
[ -n "$TID" ] && [ "$TID" != "-" ] || fail "tidak ada terminal di DB"

# ── 3. Shared key dari server ────────────────────────────────────────────
SHARED_HEX=""
FINGERPRINT=""
if [ "$SHOW_SECRET" = "1" ]; then
  EXPORT_OUT="$(php artisan gate:device-key export --sn="$SN" 2>&1 || true)"
  SHARED_HEX="$(printf '%s\n' "$EXPORT_OUT" | grep -oE '\b[0-9A-Fa-f]{48}\b' | head -1)"
  FINGERPRINT="$(printf '%s\n' "$EXPORT_OUT" | sed -n 's/^Fingerprint *: *//p' | tr -d ' ')"
  [ -n "$SHARED_HEX" ] || fail "export shared key gagal untuk SN=$SN (device belum ter-provisioning?)"
fi

# ── 4. Base URL ──────────────────────────────────────────────────────────
HOSTIP="$(hostname -I 2>/dev/null | tr ' ' '\n' | grep -E '^192\.168\.' | head -1 || true)"
[ -n "$HOSTIP" ] || HOSTIP="192.168.1.24"
# ⭐ Deteksi port API — **TIDAK asal ambil port yang listen**.
#
# ⚠️ Bug lama (18 Des 2026): fallback mengambil port listen pertama ⇒ bisa
#    menunjuk server FILE STATIS (SimpleHTTP) yang bukan API Laravel.
#    Gejalanya: verifikasi token balas HTTP 501 "Not Implemented".
#
# ⭐ Fix: probe tiap kandidat. Endpoint device-auth `/dolan/v1/gate/sync`
#    harus balas **401** (device.auth menolak) ⇒ itu pasti API Laravel.
PORT=""
for cand in 8010 8000 8080; do
  command -v ss >/dev/null 2>&1 || break
  ss -ltn 2>/dev/null | awk -v p=":$cand" '$4 ~ p"$" {found=1} END {exit !found}' || continue
  code="$(curl -s -o /dev/null -w '%{http_code}' -X POST "http://127.0.0.1:${cand}/dolan/v1/gate/sync" \
    -H 'Content-Type: application/json' -d '{}' --max-time 5 2>/dev/null || echo 000)"
  if [ "$code" = "401" ]; then
    PORT="$cand"
    break
  fi
done
[ -n "$PORT" ] || PORT=8010
BASEURL="http://${HOSTIP}:${PORT}/"

# ⭐⭐ Base URL untuk TABLET — dua opsi:
#
#   (A) `http://127.0.0.1:${PORT}/`  ← LEWAT TUNNEL USB (`adb reverse`)
#       ⭐ INI YANG BENAR untuk tablet pilot. Server Laravel jalan DI
#       DALAM WSL2 (mode NAT) ⇒ tablet di LAN TIDAK bisa menjangkau
#       ${HOSTIP}:${PORT} (dibukti 18 Des: ping 100% loss + TCP timeout,
#       padahal ke router 192.168.1.1 bisa). Tunnel USBrologicanya:
#       `127.0.0.1` di tablet ⇒ diteruskan ke PC.
#
#   (B) `http://${HOSTIP}:${PORT}/`  ← LAN langsung, HANYA kalau server
#       dijalankan di Windows (bukan WSL) atau sudah ada `netsh portproxy`
#       (butuh admin).
#
# ⭐ Helper `tablet-connect.sh` memasang tunnel (A) + memverifikasi 401.
TUNNEL_PORT="$PORT"
TUNNEL_OK=0
if command -v adb >/dev/null 2>&1 && adb reverse --list 2>/dev/null | grep -q "tcp:${PORT}"; then
  TUNNEL_OK=1
fi

log "Nilai untuk layar provisioning APK LOKET (7 field)"
cat <<EOF
Base URL server      : http://127.0.0.1:${TUNNEL_PORT}/   <= ISI INI di tablet (lewat tunnel USB)
Merchant ID (mid)    : $MID
Kode Terminal (tid)  : $TID
Nomor Seri (SN)      : $SN
Device ID            : (boleh kosong — offline queue belum ada)
EOF

if [ "$SHOW_SECRET" = "1" ]; then
  cat <<EOF

Device Token         : $TOKEN
Shared Key (hex 48)  : $SHARED_HEX

(URL LAN langsung — HANYA kalau server jalan di Windows / ada portproxy)
                       http://${HOSTIP}:${PORT}/
EOF
  [ -n "$FINGERPRINT" ] && printf '  (fingerprint server: %s — cocokkan bila perlu)\n' "$FINGERPRINT"
else
  printf '\nDevice Token         : [ disembunyikan — pakai --no-secret ]\n'
  printf 'Shared Key (hex 48)  : [ disembunyikan — pakai --no-secret ]\n'
fi

log "Verifikasi device token terhadap server"
CODE="$(curl -s -o /tmp/loket_setup_check.json -w '%{http_code}' \
  -X POST "${BASEURL}dolan/v1/gate/sync" \
  -H 'Content-Type: application/json' \
  -H "X-Device-Token: $TOKEN" \
  -d "{\"tid\":\"$TID\",\"sn\":\"$SN\"}" 2>/dev/null || echo 000)"
if [ "$CODE" = "200" ]; then
  printf '  ✅ HTTP 200 — device token diterima server\n'
else
  printf '  ⚠️  HTTP %s — cek Base URL / token / koneksi tablet↔server\n' "$CODE"
fi

cat <<'EOF'

⚠️  Tempel langsung ke tablet. Jangan foto layar, jangan salin ke chat/dokumen.
EOF
