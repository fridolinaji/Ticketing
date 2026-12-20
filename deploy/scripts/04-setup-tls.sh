#!/usr/bin/env bash
# =============================================================================
# 04-setup-tls.sh — Generate CA internal + certificate server (self-signed)
# =============================================================================
# Jalankan sebagai root:
#   sudo bash scripts/04-setup-tls.sh
#
# ⭐ YANG DIHASILKAN:
#   /etc/ssl/ticketing/ca.crt              → CA publik (DIBERIKAN ke tablet)
#   /etc/ssl/ticketing/server.crt           → certificate server
#   /etc/ssl/ticketing/server.key           → private key server (mode 600)
#   /etc/ssl/ticketing/ca.key               → private key CA (mode 600, JANGAN distributes)
#
# ⭐ MENGAPA CA (bukan self-signed langsung):
#   Android 7+ (API 24) TIDAK mempercayai CA yang di-install user kecuali
#   app opts-in lewat network_security_config. Certificate "CA" yang
#   distributed ke tablet = file .crt publik saja. Private key CA TIDAK
#   pernah keluar dari server.
#
# ⭐ SAN (Subject Alternative Name) wajib berisi IP server — Android &
#   browser mengecek SAN, bukan CN.
# =============================================================================
set -euo pipefail

RED=$'\033[0;31m'; GRN=$'\033[0;32m'; YLW=$'\033[0:33m'; YLW=$'\033[0;33m'; CYN=$'\033[0;36m'; RST=$'\033[0m'
ok()   { echo "  ${GRN}✅${RST} $1"; }
info() { echo "  ${CYN}ℹ️ ${RST} $1"; }
warn() { echo "  ${YLW}⚠️ ${RST} $1"; }
die()  { echo "  ${RED}❌${RST} $1"; exit 1; }
head_() { echo; echo "${CYN}=== $1 ===${RST}"; }

TLS_DIR="${TLS_DIR:-/etc/ssl/ticketing}"
DAYS="${DAYS:-3650}"          # 10 tahun — sertifikat onsite sering tak pernah dirotasi
KEY_BITS="${KEY_BITS:-2048}"

echo "════════════════════════════════════════════════════════════"
echo "  Setup TLS — self-signed CA + certificate server"
echo "════════════════════════════════════════════════════════════"

# ── 1. Tentukan IP & hostname server ───────────────────────────────────────
head_ "1. Identitas Server"
SERVER_HOST="${SERVER_HOST:-}"
if [ -z "$SERVER_HOST" ]; then
  SERVER_HOST=$(ip -4 addr show scope global 2>/dev/null | grep -oE 'inet [0-9.]+' | awk '{print $2}' | head -1)
fi
[ -z "$SERVER_HOST" ] && SERVER_HOST=$(hostname -I 2>/dev/null | awk '{print $1}')
[ -z "$SERVER_HOST" ] && die "Tidak bisa menentukan IP server — set SERVER_HOST=... sebelum jalankan"

HOSTNAME_SRV="$(hostname -f 2>/dev/null || hostname)"
echo "  IP       : $SERVER_HOST"
echo "  Hostname : $HOSTNAME_SRV"

SAN="IP:${SERVER_HOST},DNS:${HOSTNAME_SRV},DNS:localhost,IP:127.0.0.1"
# allow additional SAN via env (mis. IP kedua / domain internal)
if [ -n "${EXTRA_SAN:-}" ]; then
  SAN="${SAN},${EXTRA_SAN}"
  info "SAN tambahan: $EXTRA_SAN"
fi
echo "  SAN      : $SAN"

# ── 2. Buat direktori ──────────────────────────────────────────────────────
head_ "2. Direktori"
mkdir -p "$TLS_DIR"
chmod 755 "$TLS_DIR"
ok "$TLS_DIR"

# ── 3. Generate CA ──────────────────────────────────────────────────────────
head_ "3. Certificate Authority"
if [ -f "$TLS_DIR/ca.key" ] && [ -f "$TLS_DIR/ca.crt" ]; then
  ok "CA sudah ada (tidak di-regenerate — sertifikat lama tetap valid)"
  info "Kalau mau CA BARU: hapus $TLS_DIR/ca.* lalu jalankan ulang (perlu install CA baru ke tablet)"
else
  # ⭐ Key CA: RSA 4096 — dipakai lama, jaringan lokal, verifikasi client
  info "Membuat CA (RSA 4096, valid $DAYS hari)"
  openssl genrsa -out "$TLS_DIR/ca.key" 4096 2>/dev/null
  chmod 600 "$TLS_DIR/ca.key"

  cat > "$TLS_DIR/ca.cnf" <<EOF
[req]
default_bits       = 4096
prompt             = no
default_md         = sha256
distinguished_name = dn
x509_extensions    = v3_ca

[dn]
C  = ID
ST = Jakarta
L  = Jakarta
O  = Ticketing Wahana
OU = Onsite CA
CN = Ticketing Wahana Onsite Root CA

[v3_ca]
basicConstraints       = critical, CA:TRUE, pathlen:1
keyUsage               = critical, keyCertSign, cRLSign
subjectKeyIdentifier   = hash
EOF

  openssl req -x509 -new -nodes -key "$TLS_DIR/ca.key" -sha256 -days "$DAYS" \
    -out "$TLS_DIR/ca.crt" -config "$TLS_DIR/ca.cnf" 2>/dev/null
  chmod 644 "$TLS_DIR/ca.crt"
  ok "CA dibuat: $TLS_DIR/ca.crt"
fi

# ── 4. Generate certificate server ──────────────────────────────────────────
head_ "4. Certificate Server"
if [ -f "$TLS_DIR/server.crt" ] && [ -f "$TLS_DIR/server.key" ]; then
  ok "Certificate server sudah ada (tidak di-regenerate)"
else
  info "Membuat certificate server (RSA $KEY_BITS, SAN: $SAN)"
  openssl genrsa -out "$TLS_DIR/server.key" "$KEY_BITS" 2>/dev/null
  chmod 600 "$TLS_DIR/server.key"

  cat > "$TLS_DIR/server.cnf" <<EOF
[req]
default_bits       = $KEY_BITS
prompt             = no
default_md         = sha256
distinguished_name = dn
req_extensions     = v3_req

[dn]
C  = ID
ST = Jakarta
L  = Jakarta
O  = Ticketing Wahana
OU = Ticketing Server
CN = $SERVER_HOST

[v3_req]
basicConstraints = CA:FALSE
keyUsage         = critical, digitalSignature, keyEncipherment
extendedKeyUsage = serverAuth
subjectAltName   = $SAN
EOF

  openssl req -new -nodes -key "$TLS_DIR/server.key" \
    -out "$TLS_DIR/server.csr" -config "$TLS_DIR/server.cnf" 2>/dev/null

  # Sign dengan CA (perlu CA key)
  cat > "$TLS_DIR/server-ext.cnf" <<EOF
[v3_server]
basicConstraints = CA:FALSE
keyUsage         = critical, digitalSignature, keyEncipherment
extendedKeyUsage = serverAuth
subjectAltName   = $SAN
subjectKeyIdentifier = hash
authorityKeyIdentifier = keyid,issuer
EOF

  openssl x509 -req -in "$TLS_DIR/server.csr" -CA "$TLS_DIR/ca.crt" -CAkey "$TLS_DIR/ca.key" \
    -CAcreateserial -out "$TLS_DIR/server.crt" -days "$DAYS" -sha256 \
    -extfile "$TLS_DIR/server-ext.cnf" -extensions v3_server 2>/dev/null

  # Rantai: leaf + CA (nginx butuh chain kalau intermediate)
  cat "$TLS_DIR/server.crt" "$TLS_DIR/ca.crt" > "$TLS_DIR/server-chain.crt"
  rm -f "$TLS_DIR/server.csr" "$TLS_DIR/server.cnf" "$TLS_DIR/server-ext.cnf" "$TLS_DIR/ca.cnf"
  chmod 644 "$TLS_DIR/server.crt" "$TLS_DIR/server-chain.crt"
  ok "Certificate server dibuat: $TLS_DIR/server.crt"
fi

# ── 5. Verifikasi ───────────────────────────────────────────────────────────
head_ "5. Verifikasi"
echo "  Certificate server:"
openssl x509 -in "$TLS_DIR/server.crt" -noout -subject -issuer -dates 2>/dev/null | sed 's/^/    /'
echo "  SAN:"
openssl x509 -in "$TLS_DIR/server.crt" -noout -ext subjectAltName 2>/dev/null | tail -2 | sed 's/^/    /'

# Cek certificate ditandatangani CA
if openssl verify -CAfile "$TLS_DIR/ca.crt" "$TLS_DIR/server.crt" >/dev/null 2>&1; then
  ok "Verifikasi signature: LOLOS (server.crt ditandatangani ca.crt)"
else
  die "Verifikasi signature GAGAL — certificate server tidak cocok dengan CA"
fi

# ── 6. File untuk distribusi ke tablet ─────────────────────────────────────
head_ "6. File untuk Tablet"
cp -f "$TLS_DIR/ca.crt" "$TLS_DIR/ticketing-ca.crt"
chmod 644 "$TLS_DIR/ticketing-ca.crt"
ok "CA publik untuk tablet: $TLS_DIR/ticketing-ca.crt"
info "⭐ Salin file ini ke tablet (USB/email/SD card) — ini file yang di-install"
info "  sebagai 'CA certificate' di Settings > Security."
info "  Private key CA ($TLS_DIR/ca.key) TIDAK boleh keluar dari server."

echo
echo "════════════════════════════════════════════════════════════"
echo "  ${GRN}✅ Setup TLS selesai${RST}"
echo "  CA publik (untuk tablet): $TLS_DIR/ticketing-ca.crt"
echo "  Certificate server      : $TLS_DIR/server.crt"
echo "  Lanjut: scripts/05-setup-webserver.sh"
echo "════════════════════════════════════════════════════════════"
