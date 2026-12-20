#!/usr/bin/env bash
# =============================================================================
# 06-verify-deployment.sh — Verifikasi end-to-end hasil deploy
# =============================================================================
# Jalankan:
#   sudo bash scripts/06-verify-deployment.sh
#
# ⭐ Exit code 0 = semua WAJIB lolos. Non-zero = ada yang belum benar.
# ⭐ Skrip ini READ-ONLY — tidak mengubah apa pun di server.
# =============================================================================
set -uo pipefail

RED=$'\033[0;31m'; GRN=$'\033[0;32m'; YLW=$'\033[0;33m'; CYN=$'\033[0;36m'; RST=$'\033[0m'
FAIL=0; WARN=0
ok()   { echo "  ${GRN}✅${RST} $1"; }
warn() { echo "  ${YLW}⚠️ ${RST} $1"; WARN=$((WARN+1)); }
bad()  { echo "  ${RED}❌${RST} $1"; FAIL=$((FAIL+1)); }
info() { echo "  ${CYN}ℹ️ ${RST} $1"; }
head_() { echo; echo "${CYN}=== $1 ===${RST}"; }

APP_PATH="${APP_PATH:-/var/www/ticketing-wahana}"
TLS_DIR="${TLS_DIR:-/etc/ssl/ticketing}"
SERVER_HOST="${SERVER_HOST:-$(ip -4 addr show scope global 2>/dev/null | grep -oE 'inet [0-9.]+' | awk '{print $2}' | head -1)}"

echo "════════════════════════════════════════════════════════════"
echo "  Verifikasi Deployment — $SERVER_HOST"
echo "  $(date '+%Y-%m-%d %H:%M:%S %Z')"
echo "════════════════════════════════════════════════════════════"

# ── 1. Service hidup ───────────────────────────────────────────────────────
head_ "1. Service systemd"
for SVC in ticketing-wahana-worker ticketing-crypto; do
  if systemctl list-unit-files "${SVC}.service" >/dev/null 2>&1 && \
     systemctl cat "${SVC}.service" >/dev/null 2>&1; then
    ST=$(systemctl is-active "$SVC.service" 2>/dev/null)
    if [ "$ST" = "active" ]; then ok "$SVC: active"; else bad "$SVC: $ST"; fi
  else
    info "$SVC: tidak ada (opsional)"
  fi
done

# ── 2. Web server ──────────────────────────────────────────────────────────
head_ "2. Web Server"
if command -v nginx >/dev/null 2>&1; then
  if systemctl is-active --quiet nginx; then ok "nginx: active"; else bad "nginx: tidak active"; fi
  if nginx -t >/dev/null 2>&1; then ok "konfigurasi nginx valid"; else bad "konfigurasi nginx INVALID"; fi
fi
if systemctl is-active --quiet apache2 2>/dev/null; then ok "apache2: active"; fi

# ── 3. Certificate ─────────────────────────────────────────────────────────
head_ "3. TLS Certificate"
for F in ca.crt server.crt server.key ticketing-ca.crt; do
  if [ -f "$TLS_DIR/$F" ]; then
    case "$F" in
      *.key) PERM=$(stat -c '%a' "$TLS_DIR/$F")
             if [ "$PERM" = "600" ]; then ok "$F ada (mode $PERM ✅)"; else bad "$F mode $PERM — harus 600"; fi ;;
      *)     ok "$F ada" ;;
    esac
  else
    bad "$F tidak ada di $TLS_DIR"
  fi
done
if [ -f "$TLS_DIR/server.crt" ]; then
  if openssl verify -CAfile "$TLS_DIR/ca.crt" "$TLS_DIR/server.crt" >/dev/null 2>&1; then
    ok "signature server.crt ditandatangani ca.crt"
  else
    bad "signature server.crt TIDAK cocok dengan ca.crt"
  fi
  EXPIRY=$(openssl x509 -in "$TLS_DIR/server.crt" -noout -enddate 2>/dev/null | cut -d= -f2)
  info "server.crt berlaku sampai: ${EXPIRY:-?}"
  if openssl x509 -in "$TLS_DIR/server.crt" -noout -checkend 0 >/dev/null 2>&1; then
    ok "server.crt belum kedaluwarsa"
  else
    bad "server.crt SUDAH KEDALUWARSA — regenerate"
  fi
fi

# ── 4. HTTP(S) ─────────────────────────────────────────────────────────────
head_ "4. HTTP Endpoint"
# Health check (exempt dari redirect HTTPS)
HC=$(curl -s -o /dev/null -w '%{http_code}' --max-time 8 "http://127.0.0.1/up" 2>/dev/null)
if [ "$HC" = "200" ]; then ok "GET /up -> 200 (health check)"; else bad "GET /up -> $HC (harusnya 200)"; fi

# HTTP harus redirect ke HTTPS
RD=$(curl -s -o /dev/null -w '%{http_code}' --max-time 8 "http://127.0.0.1/" 2>/dev/null)
if [ "$RD" = "301" ] || [ "$RD" = "302" ]; then ok "GET / (http) -> $RD (redirect ke HTTPS ✅)"; else warn "GET / (http) -> $RD (harusnya 301)"; fi

# HTTPS dengan CA internal
HTTPS_CODE=$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 \
  --cacert "$TLS_DIR/ca.crt" "https://127.0.0.1/" 2>/dev/null)
if [ "$HTTPS_CODE" = "200" ] || [ "$HTTPS_CODE" = "302" ]; then
  ok "GET / (https + CA internal) -> $HTTPS_CODE"
else
  bad "GET / (https + CA internal) -> $HTTPS_CODE (periksa certificate / vhost)"
fi

# HTTPS via IP server (SAN check — inilah yang dipakai tablet!)
if [ -n "$SERVER_HOST" ]; then
  IP_CODE=$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 \
    --cacert "$TLS_DIR/ca.crt" "https://${SERVER_HOST}/" 2>/dev/null)
  if [ "$IP_CODE" = "200" ] || [ "$IP_CODE" = "302" ]; then
    ok "GET https://${SERVER_HOST}/ -> $IP_CODE (SAN IP valid ✅)"
  else
    bad "GET https://${SERVER_HOST}/ -> $IP_CODE"
    info "Kalau gagal: pastikan SAN certificate memuat 'IP:${SERVER_HOST}'"
    info "  Periksa: openssl x509 -in $TLS_DIR/server.crt -noout -ext subjectAltName"
  fi
fi

# ── 5. API device ──────────────────────────────────────────────────────────
head_ "5. API Device (tanpa token — harus 401)"
API_CODE=$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 \
  --cacert "$TLS_DIR/ca.crt" -X POST "https://127.0.0.1/dolan/v1/gate/sync" \
  -H 'Content-Type: application/json' -d '{}' 2>/dev/null)
if [ "$API_CODE" = "401" ]; then
  ok "POST /dolan/v1/gate/sync -> 401 (auth aktif ✅)"
else
  bad "POST /dolan/v1/gate/sync -> $API_CODE (harusnya 401)"
  info "Kalau 200: GATE_REQUIRE_DEVICE_TOKEN mungkin false → production WAJIB true"
fi

# ── 6. Konfigurasi aplikasi ───────────────────────────────────────────────
head_ "6. Konfigurasi Aplikasi"
ENVF="$APP_PATH/backend/.env"
if [ -f "$ENVF" ]; then
  ok ".env ada"
  check_env() {
    local KEY="$1" EXPECT="$2"
    local VAL
    VAL=$(grep -E "^${KEY}=" "$ENVF" | head -1 | cut -d= -f2- | tr -d '"' | tr -d "'")
    if [ -z "$VAL" ]; then
      bad "$KEY kosong — production guard akan MENGAKHIRKAN app"
    elif [ "$VAL" != "$EXPECT" ]; then
      bad "$KEY = '$VAL' (harusnya '$EXPECT')"
    else
      ok "$KEY = $EXPECT"
    fi
  }
  check_env APP_ENV production
  check_env APP_DEBUG false
  check_env SESSION_SECURE_COOKIE true
  check_env SESSION_HTTP_ONLY true
  check_env GATE_REQUIRE_DEVICE_TOKEN true
  check_env TLS_ENABLED true
  check_env APP_TIMEZONE Asia/Jakarta

  if grep -qE '^APP_KEY=.+' "$ENVF"; then ok "APP_KEY terisi"; else bad "APP_KEY kosong"; fi
  if grep -qE '^INTERNAL_SERVICE_TOKEN=.+' "$ENVF"; then ok "INTERNAL_SERVICE_TOKEN terisi"; else bad "INTERNAL_SERVICE_TOKEN kosong"; fi

  DBV=$(grep -E '^DB_CONNECTION=' "$ENVF" | head -1 | cut -d= -f2-)
  if [ "$DBV" = "pgsql" ]; then ok "DB_CONNECTION = pgsql"; else warn "DB_CONNECTION = $DBV"; fi
else
  bad ".env tidak ada di $ENVF"
fi

# ── 7. Migrasi & data ─────────────────────────────────────────────────────
head_ "7. Database"
if [ -f "$APP_PATH/backend/artisan" ]; then
  PENDING=$(cd "$APP_PATH/backend" && php artisan migrate:status 2>/dev/null | grep -c "Pending" || echo 0)
  if [ "$PENDING" = "0" ]; then ok "tidak ada migration pending"; else bad "$PENDING migration pending"; fi

  TCOUNT=$(cd "$APP_PATH/backend" && php artisan tinker --execute='echo \DB::table("cards")->count();' 2>/dev/null | tr -dc '0-9')
  if [ -n "$TCOUNT" ]; then info "kartu terdaftar: $TCOUNT"; fi
else
  warn "artisan tidak ditemukan di $APP_PATH/backend"
fi

# ── 7. Lisensi (F8.3) — proteksi pembayaran ───────────────────────────────
head_ "7. Lisensi (proteksi pembayaran)"
TRUSTED_PATH="${LICENSE_TRUSTED_KEYS_PATH:-/etc/ticketing/license/trusted-keys.json}"

if [ ! -f "$TRUSTED_PATH" ]; then
  bad "Trusted key file tidak ada: $TRUSTED_PATH"
  info "Tanpa public key penerbit, kode aktivasi TIDAK AKAN bisa di-redeem."
  info "Pasang dari paket deploy: sudo cp tls/license/trusted-keys.json $TRUSTED_PATH"
else
  PERM=$(stat -c '%a' "$TRUSTED_PATH")
  if grep -q "BEGIN PRIVATE KEY\|BEGIN RSA PRIVATE" "$TRUSTED_PATH"; then
    bad "⛔ Trusted key file berisi PRIVATE KEY — file ini harus public key saja!"
  else
    ok "Trusted key file ada (mode $PERM)"
    KEYCOUNT=$(grep -c '"key_id"' "$TRUSTED_PATH" 2>/dev/null || echo 0)
    info "public key terdaftar: $KEYCOUNT"
  fi
fi

# Env harus menunjuk ke file tsb
if grep -qE "^LICENSE_TRUSTED_KEYS_PATH=" "$ENVF" 2>/dev/null; then
  ENV_PATH=$(grep -E "^LICENSE_TRUSTED_KEYS_PATH=" "$ENVF" | head -1 | cut -d= -f2- | tr -d '"')
  if [ "$ENV_PATH" = "$TRUSTED_PATH" ]; then
    ok "LICENSE_TRUSTED_KEYS_PATH menunjuk ke file yang benar"
  else
    warn "LICENSE_TRUSTED_KEYS_PATH = $ENV_PATH (file dicek: $TRUSTED_PATH)"
  fi
else
  bad "LICENSE_TRUSTED_KEYS_PATH belum diset di .env"
fi

# Status lisensi aktif?
if [ -f "$APP_PATH/backend/artisan" ]; then
  LIC_OUT=$(cd "$APP_PATH/backend" && "$PHP_BIN" artisan license:redeem --help >/dev/null 2>&1 && echo "cmd-ok" || echo "cmd-missing")
  if [ "$LIC_OUT" = "cmd-ok" ]; then
    ok "command license:redeem tersedia"
  else
    warn "command license:redeem tidak ada — paket deploy versi lama"
  fi

  # Row lisensi + grant bertanda tangan
  if command -v psql >/dev/null 2>&1 && [ -f "$ENVF" ]; then
    DBN=$(grep -E '^DB_DATABASE=' "$ENVF" | cut -d= -f2- | tr -d '"')
    DBP=$(grep -E '^DB_PASSWORD=' "$ENVF" | cut -d= -f2- | tr -d '"')
    DBU=$(grep -E '^DB_USERNAME=' "$ENVF" | cut -d= -f2- | tr -d '"')
    DBH=$(grep -E '^DB_HOST=' "$ENVF" | cut -d= -f2- | tr -d '"')
    LICROW=$(PGPASSWORD="$DBP" psql -h "${DBH:-127.0.0.1}" -U "$DBU" -d "$DBN" -tAc \
      "SELECT count(*) FILTER (WHERE grant_code IS NOT NULL) || '|' || count(*) FROM licenses" 2>/dev/null || echo "")
    if [ -n "$LICROW" ]; then
      GRANTED=$(echo "$LICROW" | cut -d'|' -f1)
      TOTAL=$(echo "$LICROW" | cut -d'|' -f2)
      if [ "$GRANTED" -gt 0 ] 2>/dev/null; then
        ok "Lisensi dengan grant bertanda tangan: $GRANTED (total lisensi: $TOTAL)"
      else
        bad "Belum ada lisensi dengan grant bertanda tangan — top-up & transaksi akan DITOLAK (403)"
        info "Aktifkan: sudo bash scripts/07-license-activate.sh --code='LIC1...'"
      fi
    fi
  fi
fi

# ── 8. Timezone ────────────────────────────────────────────────────────────
head_ "8. Timezone (WIB)"
if [ -f "$APP_PATH/backend/artisan" ]; then
  TZC=$(cd "$APP_PATH/backend" && php artisan tinker --execute='echo date_default_timezone_get();' 2>/dev/null | tr -d '\r\n ')
  if [ "$TZC" = "Asia/Jakarta" ]; then ok "PHP timezone = $TZC"; else bad "PHP timezone = ${TZC:-?} (harus Asia/Jakarta)"; fi
fi

# ── RINGKASAN ───────────────────────────────────────────────────────────────
echo
echo "════════════════════════════════════════════════════════════"
if [ "$FAIL" -eq 0 ]; then
  echo "  ${GRN}✅ DEPLOY VERIFIKASI LENGKAP${RST}  (peringatan: $WARN)"
  echo
  echo "  Langkah berikutnya:"
  echo "   1. Salin $TLS_DIR/ticketing-ca.crt ke tablet"
  echo "   2. Install APK release dari folder apk/ di paket ini"
  echo "   3. Pairing device — lihat docs/Panduan-Setup-Tablet.md"
else
  echo "  ${RED}❌ $FAIL PEMERIKSAAN GAGAL${RST}  (peringatan: $WARN)"
  echo "  Perbaiki item di atas, lalu ulangi skrip ini."
fi
echo "════════════════════════════════════════════════════════════"
[ "$FAIL" -eq 0 ] && exit 0 || exit 1
