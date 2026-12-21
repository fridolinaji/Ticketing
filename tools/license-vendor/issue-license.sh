#!/usr/bin/env bash
# =============================================================================
# issue-license.sh — Terbitkan kode aktivasi lisensi (SISI VENDOR / KITA)
# =============================================================================
# ⭐ Runs on OUR machine. Output = kode aktivasi untuk dikirim ke klien.
# ⭐ Klien redeem kode ini di panel admin server lokalnya (/admin/license).
#
# Usage:
#   bash tools/license-vendor/issue-license.sh --merchant=1 --months=1 [--key-id=k202601]
#
# Options:
#   --merchant=<id>   ID merchant pemilik lisensi (WAJIB)
#   --months=<n>      Durasi dalam bulan (default 1, maks 120)
#   --key-id=<id>     key_id penerbit (default: dari $LICENSE_ISSUER_KEY_ID)
#   --out=<file>      Simpan kode ke file (default: print ke stdout)
#
# Env:
#   LICENSE_ISSUER_DIR              default /home/hype_amd/secrets/ticketing-license-issuer
#   LICENSE_ISSUER_PRIVATE_KEY_PATH  private key penerbit (WAJIB ada)
#   LICENSE_ISSUER_KEY_ID            key_id penerbit
#   APP_ROOT                         root repo (default:(script dir)/../..)
# =============================================================================
set -euo pipefail

RED=$'\033[0;31m'; GRN=$'\033[0;32m'; YLW=$'\033[0;33m'; CYN=$'\033[0;36m'; RST=$'\033[0m'
ok()   { echo "  ${GRN}✅${RST} $1"; }
info() { echo "  ${CYN}ℹ️ ${RST} $1"; }
die()  { echo "  ${RED}❌${RST} $1"; exit 1; }

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP_ROOT="${APP_ROOT:-$(cd "$SCRIPT_DIR/../.." && pwd)}"
ISSUER_DIR="${LICENSE_ISSUER_DIR:-/home/hype_amd/secrets/ticketing-license-issuer}"

MERCHANT=""; MONTHS="1"; KEY_ID="${LICENSE_ISSUER_KEY_ID:-}"; OUT=""
for A in "$@"; do
  case "$A" in
    --merchant=*) MERCHANT="${A#*=}" ;;
    --months=*)   MONTHS="${A#*=}" ;;
    --key-id=*)   KEY_ID="${A#*=}" ;;
    --out=*)      OUT="${A#*=}" ;;
    *) die "Argumen tidak dikenal: $A" ;;
  esac
done

echo "════════════════════════════════════════════════════════════"
echo "  Terbitkan Lisensi — merchant=$MERCHANT, periode=$MONTHS bulan"
echo "════════════════════════════════════════════════════════════"

[ -n "$MERCHANT" ] || die "--merchant wajib diisi"

# ── 1. Private key penerbit ─────────────────────────────────────────────────
if [ -z "${LICENSE_ISSUER_PRIVATE_KEY_PATH:-}" ]; then
  # Coba tebak dari key_id
  if [ -n "$KEY_ID" ] && [ -f "$ISSUER_DIR/issuer-private-$KEY_ID.pem" ]; then
    LICENSE_ISSUER_PRIVATE_KEY_PATH="$ISSUER_DIR/issuer-private-$KEY_ID.pem"
  else
    die "LICENSE_ISSUER_PRIVATE_KEY_PATH belum di-set.
  Export dulu:
    export LICENSE_ISSUER_KEY_ID=k202601
    export LICENSE_ISSUER_PRIVATE_KEY_PATH=$ISSUER_DIR/issuer-private-k202601.pem"
  fi
fi
[ -f "$LICENSE_ISSUER_PRIVATE_KEY_PATH" ] || die "Private key tidak ditemukan: $LICENSE_ISSUER_PRIVATE_KEY_PATH"
PERM=$(stat -c '%a' "$LICENSE_ISSUER_PRIVATE_KEY_PATH")
if [ "$PERM" != "600" ] && [ "$PERM" != "400" ]; then
  die "⛔ Private key mode $PERM — harus 600. Perbaiki: chmod 600 $LICENSE_ISSUER_PRIVATE_KEY_PATH"
fi
ok "Private key: $LICENSE_ISSUER_PRIVATE_KEY_PATH (mode $PERM)"

# ── 2. PHP & app ────────────────────────────────────────────────────────────
PHP_BIN="${PHP_BIN:-$(command -v php || echo /usr/local/bin/php)}"
[ -x "$PHP_BIN" ] || die "PHP tidak ditemukan (set PHP_BIN)"
[ -f "$APP_ROOT/backend/artisan" ] || die "artisan tidak ditemukan di $APP_ROOT/backend"

# ── 3. Terbitkan lewat command resmi aplikasi ──────────────────────────────
# ⭐ Pakai `license:issue` milik aplikasi (bukan logika ulang di shell) →
#   format kode & payload dijamin identik dengan yang diverifikasi server klien.
cd "$APP_ROOT/backend"

export LICENSE_ISSUER_PRIVATE_KEY_PATH
export LICENSE_ISSUER_KEY_ID="$KEY_ID"

if [ -f .env ]; then
  # .env aplikasi bisa menimpa env var; pakai --env untuk memaksa nilai kita.
  set -a; . ./.env; set +a
  export LICENSE_ISSUER_PRIVATE_KEY_PATH
  export LICENSE_ISSUER_KEY_ID="$KEY_ID"
fi

CODE=$("$PHP_BIN" artisan license:issue --merchant="$MERCHANT" --months="$MONTHS" 2>&1) || {
  echo "$CODE" | sed 's/^/   /'
  die "Gagal menerbitkan lisensi"
}
echo "$CODE" | sed 's/^/   /'

# Command mengeluarkan kode di baris terakhir (format LIC1....)
ACTUAL=$(echo "$CODE" | grep -oE 'LIC1\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+' | tail -1)
[ -n "$ACTUAL" ] || die "Kode lisensi tidak ditemukan di output command"

echo
ok "Kode aktivasi terbit"
echo
echo "  ${CYN}────────────────────────────────────────────${RST}"
echo "  ${CYN}KODE AKTIVASI (kirim ke klien):${RST}"
echo
echo "  $ACTUAL"
echo
echo "  ${CYN}────────────────────────────────────────────${RST}"
echo "  ${YLW}merchant  : $MERCHANT${RST}"
echo "  ${YLW}periode   : $MONTHS bulan${RST}"
echo "  ${YLW}key_id   : $KEY_ID${RST}"
echo "  ${YLW}dibuat    : $(date '+%Y-%m-%d %H:%M:%S %Z')${RST}"
echo

if [ -n "$OUT" ]; then
  printf '%s\n' "$ACTUAL" > "$OUT"

  # ⭐ Simpan juga kode LENGKAP ke folder issuer (mode 600).
  #   Tampilan di stdout sengaja dipotong — kode terpotong tidak bisa
  #   dipakai klien, jadi harus ada salinan utuh yang tersimpan.
  LAST_FILE="${LICENSE_ISSUER_DIR:-/home/hype_amd/secrets/ticketing-license-issuer}/last-issued-${KEY_ID:-unknown}.txt"
  if mkdir -p "$(dirname "$LAST_FILE")" 2>/dev/null; then
    printf '%s\n' "$ACTUAL" > "$LAST_FILE"
    chmod 600 "$LAST_FILE" 2>/dev/null || true
    echo "  ${CYN}Kode lengkap tersimpan:${RST} $LAST_FILE (mode 600)"
  fi
  chmod 600 "$OUT"
  ok "Kode disimpan di: $OUT (mode 600)"
fi

cat <<EOF
  ${CYN}Langkah berikutnya:${RST}
    1. Kirim kode ke klien (WhatsApp/email) + nominal pembayaran.
    2. Klien buka panel admin server lokalnya → /admin/license → "Redeem kode".
    3. Cek status di server klien (panel admin, bagian "Status Lisensi").
EOF
