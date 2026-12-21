#!/usr/bin/env bash
# =============================================================================
# 00-build-windows-package.sh - Build paket deploy NATIVE WINDOWS Server 2012 R2
# =============================================================================
# Output : deploy/dist/ticketing-wahana-windows-<YYYYMMDD>.zip
# Isi    : installer .ps1 (ASCII + BOM), config, TLS publik, aset installer
#          offline (PHP, PostgreSQL, VC++, UCRT, URL Rewrite, Composer),
#          app.zip (Laravel siap deploy), panduan setup, SHA256SUMS.
#
# Aturan keras: paket TIDAK BOLEH memuat .env asli, private key, PFX, kode
# aktivasi lisensi, shared key, atau token. Semua dicek oleh audit_leak().
# =============================================================================
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
WIN="$ROOT/deploy/windows"
DIST="$ROOT/deploy/dist"
STAMP="$(date +%Y%m%d)"
NAME="ticketing-wahana-windows-${STAMP}"
ZIP="$DIST/${NAME}.zip"

log()  { printf '  %s\n' "$*"; }
bad()  { printf '  [X] %s\n' "$*" >&2; exit 1; }
ok()   { printf '  [OK] %s\n' "$*"; }

# --- 0. lock: satu build saja boleh jalan pada satu waktu ---
LOCK="$DIST/.build-windows.lock"
exec 9>"$LOCK"
if ! flock -n 9; then
  bad "build lain sedang berjalan (lock: $LOCK). Tunggu selesai lalu ulangi."
fi

# Staging UNIK per-run. Dua build paralel dengan path staging yang sama
# saling menimpa -> "cp: cannot create regular file .../windows/: Not a directory"
# dan paket bisa berisi campuran isi dua build.
STAGE="$(mktemp -d "$DIST/.staging-windows-XXXXXX")"
cleanup() { rm -rf "$STAGE"; }
trap cleanup EXIT

echo "=== Build paket Windows (${NAME}) ==="
echo "  staging: $STAGE"

# --- 1. bersihkan staging ---
mkdir -p "$STAGE/$NAME/windows"

# --- 2. salin installer + config + TLS publik + panduan ---
for f in "$WIN"/*.ps1; do
  [ -e "$f" ] || continue
  cp "$f" "$STAGE/$NAME/windows/"
done
mkdir -p "$STAGE/$NAME/windows/config" "$STAGE/$NAME/windows/tls" "$STAGE/$NAME/docs"
cp "$WIN/config/"* "$STAGE/$NAME/windows/config/" 2>/dev/null || true
cp "$WIN/tls/"*.crt "$STAGE/$NAME/windows/tls/" 2>/dev/null || true
cp "$ROOT/deploy/docs/Panduan-Setup-Server-Windows.md" "$STAGE/$NAME/docs/" 2>/dev/null || true

# --- 3. aset installer offline ---
mkdir -p "$STAGE/$NAME/windows/assets"
if [ -d "$WIN/assets" ]; then
  cp -r "$WIN/assets/." "$STAGE/$NAME/windows/assets/"
fi

# --- 4. rebuild app.zip dari backend (paling fresh) ---
echo "  -- build app.zip dari backend --"
APP_SRC="$ROOT/backend"
# APP_TMP juga unik per-run (path tetap = tabrakan saat build paralel)
APP_TMP="$(mktemp -d "$DIST/.app-build-XXXXXX")"
for item in app bootstrap config database lang public resources routes storage tests vendor \
            .env.example artisan composer.json composer.lock phpunit.xml; do
  [ -e "$APP_SRC/$item" ] || continue
  case "$item" in
    storage)
      mkdir -p "$APP_TMP/storage"
      for sub in app framework views; do
        [ -d "$APP_SRC/storage/$sub" ] || continue
        mkdir -p "$APP_TMP/storage/$sub"
        find "$APP_SRC/storage/$sub" -type f -not -name ".gitignore" -exec cp --parents {} "$APP_TMP/storage/" \; 2>/dev/null || true
      done
      mkdir -p "$APP_TMP/storage/logs" "$APP_TMP/storage/framework/cache" "$APP_TMP/storage/framework/sessions" "$APP_TMP/storage/framework/views"
      ;;
    tests)
      # test TIDAK ikut ke paket produksi
      ;;
    *)
      cp -r "$APP_SRC/$item" "$APP_TMP/" 2>/dev/null || true
      ;;
  esac
done
# buang artefak transient
rm -rf "$APP_TMP/storage/logs/"* "$APP_TMP/storage/framework/cache/data/"* \
       "$APP_TMP/storage/framework/sessions/"* "$APP_TMP/storage/framework/views/"* 2>/dev/null || true
find "$APP_TMP" -name ".env" -delete 2>/dev/null || true
find "$APP_TMP" -name "*.log" -delete 2>/dev/null || true
find "$APP_TMP" -name "node_modules" -type d -prune -exec rm -rf {} + 2>/dev/null || true
find "$APP_TMP" -path "*/vendor/bin/*" -prune -exec rm -rf {} + 2>/dev/null || true
mkdir -p "$STAGE/$NAME/windows/assets"
( cd "$APP_TMP" && zip -qr "$STAGE/$NAME/windows/assets/app.zip" . -x "*.git*" )
APP_ENTRIES=$(unzip -Z1 "$STAGE/$NAME/windows/assets/app.zip" | wc -l | tr -d ' ')
ok "app.zip = ${APP_ENTRIES} entri"
rm -rf "$APP_TMP"

# --- 5. audit kebocoran ---
echo "  -- audit kebocoran --"
LEAK=0
if [ -n "$(find "$STAGE" -name '.env' -not -name '.env.example' 2>/dev/null)" ]; then
  bad "paket memuat file .env"; LEAK=1
fi
if grep -rlI -- "BEGIN PRIVATE KEY\|BEGIN RSA PRIVATE KEY\|BEGIN ENCRYPTED PRIVATE KEY" "$STAGE" >/dev/null 2>&1; then
  bad "paket memuat private key"; LEAK=1
fi
if find "$STAGE" \( -name "*.pfx" -o -name "*.p12" -o -name "*.key" -o -name "*.csr" \) 2>/dev/null | grep -q .; then
  bad "paket memuat berkas private key"; LEAK=1
fi
# Kode aktivasi real berformat LIC1.<payload>.<signature> (base64url).
# 'license:redeem' pada dokumentasi/installer BUKAN kebocoran.
if grep -rlIE "LIC1\.[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]{20,}" "$STAGE" >/dev/null 2>&1; then
  bad "paket memuat kode aktivasi lisensi"; LEAK=1
fi
if grep -rlIE "BRIDGE_TOKEN=[0-9a-f]{32,}|APP_KEY=base64:[A-Za-z0-9+/]{40,}" "$STAGE" >/dev/null 2>&1; then
  bad "paket memuat token/APP_KEY asli"; LEAK=1
fi
[ "$LEAK" -eq 0 ] && ok "audit bersih: tidak ada .env / private key / PFX / kode lisensi / token"

# --- 6. checksum ---
echo "  -- checksum --"
( cd "$STAGE/$NAME" && find . -type f ! -name 'SHA256SUMS' -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS )
SUMS_N=$(wc -l < "$STAGE/$NAME/SHA256SUMS" | tr -d ' ')
ok "SHA256SUMS = ${SUMS_N} entri"

# --- 7. zip paket ---
rm -f "$ZIP"
( cd "$STAGE" && zip -qr "$ZIP" "$NAME" )
SIZE_MB=$(du -m "$ZIP" | cut -f1)
ok "paket: $ZIP (${SIZE_MB} MB)"

# --- 8. verifikasi checksum paket ---
( cd "$STAGE/$NAME" && sha256sum -c SHA256SUMS --quiet ) || bad "verifikasi checksum internal gagal"
ok "verifikasi checksum internal: 0 mismatch"

echo ""
echo "  Lokasi paket : $ZIP"
echo "  Dari Windows  : \\\\wsl\$\\home\\hype_amd\\workspace\\ticketing-wahana\\deploy\\dist\\${NAME}.zip"
