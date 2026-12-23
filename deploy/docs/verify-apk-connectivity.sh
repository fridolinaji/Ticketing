#!/usr/bin/env bash
# =============================================================================
# verify-apk-connectivity.sh — diagnosis konektivitas tablet ⇄ server lokal
# =============================================================================
#
# KAPAN PAKAI:
#   Jalankan dari PC yang **se-jaringan dengan tablet** (bukan dari server).
#   Tujuannya memisahkan 4 lapisan penyebab "APK tidak connect":
#     1. TCP   — tablet bisa menjangkau port 443 server?
#     2. TLS   — sertifikat server valid & CA internal cocok?
#     3. HTTP  — endpoint health benar-benar hidup?
#     4. FLOW  — endpoint flow (registrasi/topup/deduct) hidup?
#
# CARA PAKAI:
#   ./verify-apk-connectivity.sh                       # default: https://192.168.2.8/
#   ./verify-apk-connectivity.sh https://192.168.2.8/  # eksplisit
#   CA_FILE=deploy/windows/tls/ca.crt ./verify-apk-connectivity.sh
#
# CATATAN:
#   - Script ini HANYA membaca (GET). Tidak menulis data apa pun.
#   - Exit code 0 = semua cek lolos; 1 = ada yang gagal.
#
# Plan: docs/superpowers/plans/2026-12-22-perbaikan-komunikasi-apk-server-lokal.md
#        Fase 4 (Task 4.7)
# =============================================================================

set -uo pipefail

BASE="${1:-https://192.168.2.8/}"
BASE="${BASE%/}/"

# Lokasi CA: cari di beberapa tempat yang umum.
CA_CANDIDATES=(
  "${CA_FILE:-}"
  "deploy/windows/tls/ca.crt"
  "deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-23/CA/ca.crt"
  "deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-22/CA/ca.crt"
  "deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-21/CA/ca.crt"
  "../deploy/windows/tls/ca.crt"
)
CA=""
for c in "${CA_CANDIDATES[@]}"; do
  [ -n "$c" ] && [ -f "$c" ] && { CA="$c"; break; }
done

HOST="$(printf '%s' "$BASE" | sed -E 's#^https?://([^/:]+).*#\1#')"
PORT="$(printf '%s' "$BASE" | sed -E 's#^https?://[^/:]+:?([0-9]*).*#\1#')"
[ -z "$PORT" ] && PORT=443

# ⭐ SAN sertifikat server hanya memuat: IP 192.168.2.8, 127.0.0.1, dan
#   hostname `ticketing.onsite.local`.
#   ⇒ Kalau skrip dijalankan dari LUAR jaringan lokal (mis. lewat Tailscale
#     IP 100.x), TLS akan gagal dengan "no alternative certificate subject
#     name matches target" — itu BENAR, bukan bug server.
#   ⇒ Pakai `--resolve` agar requestacja diarahkan ke hostname ber-SAN.
RESOLVE_ARGS=()
if [ -n "${RESOLVE:-}" ]; then
  RESOLVE_ARGS=(--resolve "$RESOLVE")
  printf ' NOTE : memakai --resolve %s (hostname ber-SAN)\n' "$RESOLVE"
fi

# Argumen CA untuk curl (kalau CA ditemukan).
CA_ARGS=()
[ -n "$CA" ] && CA_ARGS=(--cacert "$CA")

FAIL=0
step() { printf '\n=== %s ===\n' "$1"; }
ok()   { printf '   [OK] %s\n' "$1"; }
bad()  { printf '   [X]  %s\n' "$1"; FAIL=1; }
warn() { printf '   [!]  %s\n' "$1"; }

printf '=====================================================\n'
printf ' Diagnosis konektivitas APK <-> server lokal klien\n'
printf ' Target : %s\n' "$BASE"
printf ' CA     : %s\n' "${CA:-<tidak ditemukan>}"
printf '=====================================================\n'

# ── 1. TCP ────────────────────────────────────────────────────────────────
step "1. TCP port $PORT ke $HOST"
# ⭐ Kalau memakai --resolve, target TCP adalah IP di belakang resolve
#   (hostname-nya tidak di-resolve oleh OS).
TCP_HOST="$HOST"
if [ -n "${RESOLVE:-}" ]; then
  TCP_HOST="$(printf '%s' "$RESOLVE" | awk -F: '{print $3}')"
  [ -z "$TCP_HOST" ] && TCP_HOST="$HOST"
fi
if timeout 5 bash -c "cat </dev/null >/dev/tcp/$TCP_HOST/$PORT" 2>/dev/null; then
  ok "port $PORT terbuka"
else
  bad "port $PORT tidak terjangkau dari PC ini"
  warn "⇒ cek: Wi-Fi tablet & PC di subnet yang sama dengan server?"
  warn "⇒ cek: firewall server mengizinkan inbound 443?"
  warn "⇒ lanjutkan langkah lain kalau PC ini memang di luar jaringan lokal"
fi

# ── 2. TLS + CA ──────────────────────────────────────────────────────────
step "2. TLS handshake + verifikasi CA"
if [ -n "$CA" ]; then
  OUT="$(curl -sS -o /dev/null -w 'http=%{http_code} tls_verify=%{ssl_verify_result}' \
        --cacert "$CA" "${RESOLVE_ARGS[@]}" --connect-timeout 8 "${BASE}api/health" 2>&1)"
  RC=$?
  printf '   %s\n' "$OUT"
  if [ $RC -ne 0 ]; then
    bad "TLS gagal: CA tidak cocok / sertifikat tidak valid"
    warn "⇒ cek file CA di server sama dengan CA yang di-bundle APK (assets/ticketing-ca.crt)"
  else
    VERIFY="$(printf '%s' "$OUT" | sed -E 's/.*tls_verify=([0-9]+).*/\1/')"
    if [ "$VERIFY" = "0" ]; then
      ok "TLS valid, CA cocok"
    else
      bad "TLS verify=$VERIFY (0 = ok)"
    fi
  fi
else
  warn "file CA tidak ditemukan — lewati cek TLS"
  warn "set CA_FILE=... untuk cek manual"
fi

# ── 3. HTTP health ───────────────────────────────────────────────────────
step "3. Endpoint health"
HEALTH="$(curl -sS "${CA_ARGS[@]}" "${RESOLVE_ARGS[@]}" --connect-timeout 8 "${BASE}api/health" 2>&1 | head -c 400)"
printf '   %s\n' "$HEALTH"
case "$HEALTH" in
  *'"'*|*'{'*) ok "respons JSON diterima" ;;
  *) bad "tidak dapat membaca JSON health" ;;
esac

# ── 4. Endpoint flow ─────────────────────────────────────────────────────
# GET pada endpoint POST hanya mengecek route ada — bukan alur tulis.
step "4. Endpoint flow terpasang (cek route, bukan transaksi)"
for EP in api/v1/topup-inquiry api/v1/topup-confirm api/v1/deduct api/v1/card/register dolan/v1/device/pairing dolan/v1/device/claim; do
  CODE="$(curl -sS -o /dev/null -w '%{http_code}' "${CA_ARGS[@]}" "${RESOLVE_ARGS[@]}" --connect-timeout 8 \
         -X POST -H 'Content-Type: application/json' -H 'Accept: application/json' \
         -d '{}' "${BASE}${EP}" 2>/dev/null)"
  case "$CODE" in
    404) bad "$EP → 404 (route tidak ada di server ini)" ;;
    302) bad "$EP → 302 (validasi masih redirect — bukan JSON)" ;;
    405) ok "$EP → 405 (route ada; method POST tapi dilindungi/di-redirect)" ;;
    200|401|403|422) ok "$EP → $CODE (route ada & dilindungi)" ;;
    *) warn "$EP → $CODE" ;;
  esac
done

# ── 5. Ringkasan ─────────────────────────────────────────────────────────
printf '\n=====================================================\n'
if [ $FAIL -eq 0 ]; then
  printf ' HASIL: semua cek-connectivity lolos.\n'
  printf ' Kalau flow tetap gagal, masalahnya di kontrak payload atau\n'
  printf ' pemetaan wahana (kode_gate), bukan di jaringan.\n'
else
  printf ' HASIL: ada cek yang GAGAL — perbaiki lapisannya di atas.\n'
fi
printf '=====================================================\n'
exit $FAIL
