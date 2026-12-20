#!/usr/bin/env bash
# =============================================================================
# 07-license-activate.sh — Redeem kode aktivasi lisensi di server klien
# =============================================================================
# Jalankan sebagai root:
#   sudo bash scripts/07-license-activate.sh
#
# ⭐ Interaktif: prompted kode aktivasi dari vendor.
#   Alternatif non-interaktif (otomasi):
#     sudo bash scripts/07-license-activate.sh --code='LIC1.xxx.yyy'
#
# ⭐ Kode aktivasi diterbitkan oleh VENDOR (kita) lewat
#   tools/license-vendor/issue-license.sh. Tanpa kode yang valid,
#   top-up & transaksi di server ini akan DITOLAK (HTTP 403).
# =============================================================================
set -euo pipefail

RED=$'\033[0;31m'; GRN=$'\033[0;32m'; YLW=$'\033[0;33m'; CYN=$'\033[0;36m'; RST=$'\033[0m'
ok()   { echo "  ${GRN}✅${RST} $1"; }
info() { echo "  ${CYN}ℹ️ ${RST} $1"; }
warn() { echo "  ${YLW}⚠️ ${RST} $1"; }
die()  { echo "  ${RED}❌${RST} $1"; exit 1; }
head_() { echo; echo "${CYN}=== $1 ===${RST}"; }

APP_PATH="${APP_PATH:-/var/www/ticketing-wahana}"
PHP_BIN="${PHP_BIN:-$(command -v php || echo /usr/bin/php)}"
CODE=""

for A in "$@"; do
  case "$A" in
    --code=*) CODE="${A#*=}" ;;
    *) die "Argumen tidak dikenal: $A" ;;
  esac
done

echo "════════════════════════════════════════════════════════════"
echo "  Aktivasi Lisensi"
echo "════════════════════════════════════════════════════════════"

[ -f "$APP_PATH/backend/artisan" ] || die "Aplikasi belum terinstall di $APP_PATH/backend"

# ── 1. Trusted key file harus ada ──────────────────────────────────────────
head_ "1. Trusted Key (public key penerbit)"
TRUSTED_PATH="${LICENSE_TRUSTED_KEYS_PATH:-/etc/ticketing/license/trusted-keys.json}"
if [ -f "$TRUSTED_PATH" ]; then
  PERM=$(stat -c '%a' "$TRUSTED_PATH")
  if grep -q "BEGIN PUBLIC KEY" "$TRUSTED_PATH"; then
    ok "Trusted key file ada: $TRUSTED_PATH (mode $PERM)"
  elif grep -q "BEGIN PRIVATE KEY\|BEGIN RSA PRIVATE" "$TRUSTED_PATH"; then
    die "⛔ File trusted key berisi PRIVATE KEY! Hapus private key dari paket deploy SEKARANG."
  else
    die "File trusted key tidak punya public key yang valid: $TRUSTED_PATH"
  fi
else
  die "Trusted key file tidak ditemukan: $TRUSTED_PATH
  ⭐ Public key penerbit harus dipasang (dari paket deploy: tls/license/trusted-keys.json):
      sudo mkdir -p \$(dirname $TRUSTED_PATH)
      sudo cp /path/ke/tls/license/trusted-keys.json $TRUSTED_PATH
      sudo chmod 644 $TRUSTED_PATH
      sudo sed -i 's|^LICENSE_TRUSTED_KEYS_PATH=.*|LICENSE_TRUSTED_KEYS_PATH=$TRUSTED_PATH|' $APP_PATH/backend/.env
  ⭐ Tanpa public key, kode aktivasi apa pun akan DITOLAK."
fi

# ── 2. Input kode ─────────────────────────────────────────────────────────
head_ "2. Kode Aktivasi"
if [ -z "$CODE" ]; then
  if [ -t 0 ]; then
    read -r -p "  Masukkan kode aktivasi dari vendor: " CODE
  else
    die "Kode tidak diberikan. Pakai: sudo bash scripts/07-license-activate.sh --code='LIC1...'"
  fi
fi
CODE="${CODE#"${CODE%%[![:space:]]*}"}"   # trim kiri
CODE="${CODE%"${CODE##*[![:space:]]}"}"   # trim kanan

if [[ "$CODE" != LIC1.* ]]; then
  die "Format kode tidak dikenal (harus diawali 'LIC1.')"
fi
info "Kode diterima (panjang ${#CODE})"

# ── 3. Redeem via command aplikasi ──────────────────────────────────────────
# ⭐ Pakai `license:redeem` (command resmi aplikasi) — sama persis dengan
#   tombol "Redeem kode" di panel admin, tapi tanpa butuh session admin web
#   (penting untuk setup awal server).
head_ "3. Redeem"
cd "$APP_PATH/backend"

if ! "$PHP_BIN" artisan list 2>/dev/null | grep -q "license:redeem"; then
  die "Command 'license:redeem' tidak ada — paket deploy versi lama. Update source server dulu."
fi

if ! OUTPUT=$("$PHP_BIN" artisan license:redeem "$CODE" 2>&1); then
  echo "$OUTPUT" | sed 's/^/   /'
  die "Redeem GAGAL.
  ⭐ Pastikan kode belum dipakai & belum kedaluwarsa (TTL 15 menit saat dikirim).
  ⭐ Kode yang ditolak tercatat di `license_events` (event_type=activation_rejected)."
fi

echo "$OUTPUT" | grep -E "Lisensi berhasil|Merchant|Periode|Berlaku|Status" | sed 's/^/   /'

# ── 4. Verifikasi ──────────────────────────────────────────────────────────
head_ "4. Verifikasi"
"$PHP_BIN" artisan optimize:clear >/dev/null 2>&1
"$PHP_BIN" artisan config:cache >/dev/null 2>&1
ok "Cache di-refresh (config:cache)"

if "$PHP_BIN" artisan route:list 2>/dev/null | grep -q "api/v1/topup-confirm"; then
  ok "Route topup-confirm terdaftar"
fi

echo
echo "════════════════════════════════════════════════════════════"
echo "  ${GRN}✅ Lisensi aktif${RST}"
echo "  Perpanjang:vendor terbitkan kode baru → redeem lagi di script ini."
echo "  Jalankan ulang: sudo bash scripts/06-verify-deployment.sh"
echo "════════════════════════════════════════════════════════════"
