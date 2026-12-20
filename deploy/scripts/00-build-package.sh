#!/usr/bin/env bash
# =============================================================================
# 00-build-package.sh — Susun paket deploy final (dijalankan di PC dev)
# =============================================================================
# Jalankan dari repo root:
#   bash deploy/scripts/00-build-package.sh
#
# ⭐ Output: deploy/dist/deploy-ticketing-wahana-<tanggal>.tar.gz
# ⭐ Isi paket: source server + APK release + TLS templates + scripts + docs
#
# ⭐ YANG TIDAK PERNAH MASUK PAKET (dicek otomatis di akhir):
#   .env, vendor/, node_modules/, private key, token, screenshot, dump
# =============================================================================
set -euo pipefail

RED=$'\033[0;31m'; GRN=$'\033[0;32m'; YLW=$'\033[0;33m'; CYN=$'\033[0;36m'; RST=$'\033[0m'
ok()   { echo "  ${GRN}✅${RST} $1"; }
info() { echo "  ${CYN}ℹ️ ${RST} $1"; }
warn() { echo "  ${YLW}⚠️ ${RST} $1"; }
bad()  { echo "  ${RED}❌${RST} $1"; }
die()  { echo "  ${RED}❌${RST} $1"; exit 1; }
head_() { echo; echo "${CYN}=== $1 ===${RST}"; }

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
DEPLOY_DIR="$REPO_ROOT/deploy"
DIST="$DEPLOY_DIR/dist"
STAGE="$DIST/staging"
PKG_NAME="deploy-ticketing-wahana"
DATE_TAG="$(date +%Y%m%d)"

echo "════════════════════════════════════════════════════════════"
echo "  Build Paket Deploy — $PKG_NAME-$DATE_TAG"
echo "  Repo: $REPO_ROOT"
echo "════════════════════════════════════════════════════════════"

# ── 1. Bersihkan staging ────────────────────────────────────────────────────
head_ "1. Bersihkan Staging"
rm -rf "$STAGE"
mkdir -p "$STAGE/$PKG_NAME"
ok "staging siap"

# ── 2. Copy source backend ─────────────────────────────────────────────────
head_ "2. Source Backend"
mkdir -p "$STAGE/$PKG_NAME/server/backend"
if command -v rsync >/dev/null 2>&1; then
  rsync -a \
    --exclude='.env' --exclude='.env.local' --exclude='.env.production' \
    --exclude='.env.testing' --exclude='.env.backup' --exclude='.env.*.local' \
    --exclude='vendor/' --exclude='node_modules/' \
    --exclude='storage/logs/*' --exclude='storage/framework/cache/data/*' \
    --exclude='storage/framework/sessions/*' --exclude='storage/framework/views/*' \
    --exclude='.git' --exclude='.idea' --exclude='*.log' \
    --exclude='tests/' --exclude='phpunit.xml' --exclude='phpunit.xml.dist' \
    --exclude='.phpunit.result.cache' --exclude='.php-cs-fixer.cache' \
    "$REPO_ROOT/backend/" "$STAGE/$PKG_NAME/server/backend/"
else
  cp -a "$REPO_ROOT/backend/." "$STAGE/$PKG_NAME/server/backend/"
  rm -rf "$STAGE/$PKG_NAME/server/backend/vendor" \
         "$STAGE/$PKG_NAME/server/backend/node_modules" \
         "$STAGE/$PKG_NAME/server/backend/.env" \
         "$STAGE/$PKG_NAME/server/backend/tests" \
         "$STAGE/$PKG_NAME/server/backend/phpunit.xml" \
         "$STAGE/$PKG_NAME/server/backend/phpunit.xml.dist"
fi
ok "backend disalin (tanpa vendor/, .env, node_modules/)"

# ⭐ GUARD: .env.example WAJIB ada di paket — tanpa ini setup app tidak bisa jalan.
if [ ! -f "$STAGE/$PKG_NAME/server/backend/.env.example" ]; then
  die ".env.example TIDAK ada di paket — filter rsync terlalu agresif. Perbaiki exclude list."
fi
ok ".env.example ada ($(stat -c%s "$STAGE/$PKG_NAME/server/backend/.env.example") byte)"

# ⭐ GUARD: .env asli TIDAK boleh ada di paket.
if [ -f "$STAGE/$PKG_NAME/server/backend/.env" ]; then
  die ".env asli bocor ke paket — hentikan build."
fi

# ── 3. Copy crypto-service ─────────────────────────────────────────────────
head_ "3. Crypto Service"
mkdir -p "$STAGE/$PKG_NAME/server/crypto-service"
if command -v rsync >/dev/null 2>&1; then
  rsync -a --exclude='vendor/' --exclude='.env' --exclude='keys.json' \
        --exclude='node_modules/' --exclude='*.log' --exclude='.git' \
        "$REPO_ROOT/crypto-service/" "$STAGE/$PKG_NAME/server/crypto-service/"
else
  cp -a "$REPO_ROOT/crypto-service/." "$STAGE/$PKG_NAME/server/crypto-service/"
  rm -rf "$STAGE/$PKG_NAME/server/crypto-service/vendor" \
         "$STAGE/$PKG_NAME/server/crypto-service/.env" \
         "$STAGE/$PKG_NAME/server/crypto-service/keys.json"
fi
ok "crypto-service disalin"

# ── 4. Build asset frontend (Vite) ─────────────────────────────────────────
head_ "4. Build Asset Frontend (Vite)"
cd "$REPO_ROOT/backend"
if command -v npm >/dev/null 2>&1; then
  if [ ! -d node_modules ]; then
    info "npm install (sekali saja)"
    npm ci --no-audit --no-fund 2>&1 | tail -3 | sed 's/^/    /' || npm install --no-audit --no-fund 2>&1 | tail -3 | sed 's/^/    /'
  fi
  if npm run build 2>&1 | tail -8 | sed 's/^/    /'; then
    rm -rf "$STAGE/$PKG_NAME/server/backend/public/build"
    cp -a "$REPO_ROOT/backend/public/build" "$STAGE/$PKG_NAME/server/backend/public/build"
    ok "public/build disalin ($(du -sh "$REPO_ROOT/backend/public/build" | cut -f1))"
  else
    warn "vite build gagal — pakai build lama"
    if [ -d "$REPO_ROOT/backend/public/build" ]; then
      cp -a "$REPO_ROOT/backend/public/build" "$STAGE/$PKG_NAME/server/backend/public/build"
      ok "public/build lama disalin sebagai fallback"
    else
      die "Tidak ada hasil build Vite sama sekali"
    fi
  fi
else
  warn "npm tidak ada — memakai build yang ada"
  [ -d "$REPO_ROOT/backend/public/build" ] || die "npm tidak ada DAN tidak ada public/build"
  cp -a "$REPO_ROOT/backend/public/build" "$STAGE/$PKG_NAME/server/backend/public/build"
fi

# ── 5. Copy APK release ────────────────────────────────────────────────────
head_ "5. APK Release"
mkdir -p "$STAGE/$PKG_NAME/apk"
APK_FOUND=0
for APP in loket gate; do
  SRC="$REPO_ROOT/device-apps/$APP/build/outputs/apk/release/$APP-release.apk"
  if [ -f "$SRC" ]; then
    cp "$SRC" "$STAGE/$PKG_NAME/apk/$APP-release.apk"
    SZ=$(du -h "$SRC" | cut -f1)
    SHA=$(sha256sum "$SRC" | cut -c1-16)
    ok "$APP-release.apk ($SZ, sha256:$SHA…)"
    APK_FOUND=$((APK_FOUND+1))
  else
    warn "$APP-release.apk belum ada — build dulu: cd device-apps && ./gradlew assembleRelease"
  fi
done
[ "$APK_FOUND" -gt 0 ] || warn "TIDAK ADA APK di paket — client harus build sendiri (lihat docs)"

# ── 6. Copy TLS templates, scripts, docs ───────────────────────────────────
head_ "6. Template TLS, Script, Docs"
cp -a "$DEPLOY_DIR/tls" "$STAGE/$PKG_NAME/tls"
cp -a "$DEPLOY_DIR/scripts" "$STAGE/$PKG_NAME/scripts"
mkdir -p "$STAGE/$PKG_NAME/docs"
cp -a "$DEPLOY_DIR/docs/." "$STAGE/$PKG_NAME/docs/"
# Dokumen CA checklist yang sudah ada di repo
[ -f "$REPO_ROOT/docs/deploy/CA-Distribution-Checklist.md" ] && \
  cp "$REPO_ROOT/docs/deploy/CA-Distribution-Checklist.md" "$STAGE/$PKG_NAME/docs/"
ok "tls/ + scripts/ + docs/ disalin"

# README + VERSION
cp "$DEPLOY_DIR/README.md" "$STAGE/$PKG_NAME/README.md"
cat > "$STAGE/$PKG_NAME/VERSION.txt" <<EOF
Paket     : $PKG_NAME
Tanggal   : $DATE_TAG
Commit    : $(cd "$REPO_ROOT" && git rev-parse --short HEAD 2>/dev/null || echo "?")
Branch    : $(cd "$REPO_ROOT" && git rev-parse --abbrev-ref HEAD 2>/dev/null || echo "?")
PHP       : >= 8.2
Laravel   : 13
Database  : PostgreSQL
Timezone  : Asia/Jakarta
EOF
ok "README.md + VERSION.txt"

# ── 7. Bersihkan storage & permission ─────────────────────────────────────
head_ "7. Bersihkan & Permission"
find "$STAGE/$PKG_NAME/server/backend/storage" -type d -exec chmod 775 {} \; 2>/dev/null || true
find "$STAGE/$PKG_NAME/server/backend/storage" -type f -delete 2>/dev/null || true
find "$STAGE/$PKG_NAME/server/backend/bootstrap/cache" -type f ! -name '.gitignore' -delete 2>/dev/null || true
chmod +x "$STAGE/$PKG_NAME/scripts/"*.sh
ok "storage & bootstrap/cache dikosongkan"

# ── 8. AUDIT KEAMANAN paket ────────────────────────────────────────────────
head_ "8. Audit Keamanan Paket"
LEAK=0

# 8a. .env / kredensial
FOUND_ENV=$(find "$STAGE/$PKG_NAME" -name '.env' -o -name '.env.*' ! -name '.env.example' 2>/dev/null | grep -v '\.env\.example$' || true)
if [ -n "$FOUND_ENV" ]; then
  bad "File .env bocor di paket:"; echo "$FOUND_ENV" | sed 's/^/       /'; LEAK=1
else
  ok "Tidak ada .env bocor (hanya .env.example)"
fi

# 8b. vendor / node_modules
FOUND_VENDOR=$(find "$STAGE/$PKG_NAME" -maxdepth 4 -type d \( -name vendor -o -name node_modules \) 2>/dev/null || true)
if [ -n "$FOUND_VENDOR" ]; then
  bad "vendor/node_modules bocor:"; echo "$FOUND_VENDOR" | sed 's/^/       /'; LEAK=1
else
  ok "Tidak ada vendor/ atau node_modules/"
fi

# 8c. private key
FOUND_KEY=$(find "$STAGE/$PKG_NAME" \( -name '*.key' -o -name '*.p12' -o -name '*.jks' -o -name '*.pem' \) 2>/dev/null || true)
if [ -n "$FOUND_KEY" ]; then
  bad "Private key bocor di paket:"; echo "$FOUND_KEY" | sed 's/^/       /'; LEAK=1
else
  ok "Tidak ada private key (.key/.p12/.jks/.pem)"
fi

# 8d. kredensial hard-coded di source (cari NILAI literal, bukan nama variabel)
#     Pola: SEED_DEVICE_TOKEN = "abc123..." / INTERNAL_SERVICE_TOKEN='...'
#     Nama variabel saja (env('SEED_DEVICE_TOKEN')) itu AMAN & diharapkan.
FOUND_CRED=$(grep -rnIE "(SEED_DEVICE_TOKEN|INTERNAL_SERVICE_TOKEN|BRIDGE_TOKEN|GATE_DEVICE_TOKEN)[[:space:]]*[:=][[:space:]]*['\"][A-Za-z0-9_/+=-]{16,}['\"]" \
  "$STAGE/$PKG_NAME/server" 2>/dev/null | grep -v '\.env\.example' || true)
if [ -n "$FOUND_CRED" ]; then
  bad "Kemungkinan kredensial hard-coded di source:"
  echo "$FOUND_CRED" | head -10 | sed 's/^/       /'
  LEAK=1
else
  ok "Tidak ada token/secret hard-coded di source"
fi

# 8e. artefak debug / bocor (PWA icon & logo di public/ memang WAJIB ada)
FOUND_JUNK=$(find "$STAGE/$PKG_NAME" \
  \( -name '*.apk' ! -name '*-release.apk' \
  -o -name '*.log' -o -name '*.dump' -o -name '*.sql' \
  -o -name '*.png' -not -path '*/public/icons/*' -not -path '*/public/images/*' \
  -o -name '*.jpg' -not -path '*/public/icons/*' -not -path '*/public/images/*' \
  -o -name '.env' -o -name '*.p12' -o -name '*.jks' \) 2>/dev/null || true)
if [ -n "$FOUND_JUNK" ]; then
  bad "Artefak tidak seharusnya ikut terbawa:"; echo "$FOUND_JUNK" | head -10 | sed 's/^/       /'; LEAK=1
else
  ok "Tidak ada APK debug / log / dump / screenshot"
fi

[ "$LEAK" -eq 0 ] || die "⛔ AUDIT GAGAL — paket TIDAK boleh dikirim ke klien. Perbaiki di atas."

# ── 9. Checksum ─────────────────────────────────────────────────────────────
head_ "9. Checksum"
cd "$STAGE/$PKG_NAME"
find . -type f ! -name 'SHA256SUMS' -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS
ok "SHA256SUMS dibuat ($(wc -l < SHA256SUMS) file)"

# ── 10. Tar + zip ──────────────────────────────────────────────────────────
head_ "10. Arsip"
cd "$STAGE"
TARBALL="$DIST/$PKG_NAME-$DATE_TAG.tar.gz"
tar -czf "$TARBALL" "$PKG_NAME"
ok "$PKG_NAME-$DATE_TAG.tar.gz ($(du -h "$TARBALL" | cut -f1))"

ZIP="$DIST/$PKG_NAME-$DATE_TAG.zip"
if command -v zip >/dev/null 2>&1; then
  zip -qr "$ZIP" "$PKG_NAME"
  ok "$PKG_NAME-$DATE_TAG.zip ($(du -h "$ZIP" | cut -f1))"
else
  warn "zip tidak tersedia — hanya tar.gz yang dibuat"
fi

# ── 11. Ringkasan ──────────────────────────────────────────────────────────
echo
echo "════════════════════════════════════════════════════════════"
echo "  ${GRN}✅ Paket deploy siap${RST}"
echo
echo "  Berkas:"
for F in "$TARBALL" ${ZIP:+"$ZIP"}; do
  [ -f "$F" ] && echo "    $F  ($(du -h "$F" | cut -f1))"
done
echo
echo "  Isi paket:"
find "$STAGE/$PKG_NAME" -maxdepth 2 -type d | sed "s|$STAGE/$PKG_NAME|    |" | sort
echo
echo "  ${GRN}Audit keamanan: LOLOS${RST} (tidak ada .env / private key / token)"
echo "════════════════════════════════════════════════════════════"
