#!/usr/bin/env bash
# =============================================================================
# build-release-apk.sh — Build APK release + verifikasi + salin ke "APK Baru"
# =============================================================================
# Jalankan dari device-apps/:
#   bash ../deploy/scripts/build-release-apk.sh
#
# ⭐ Verifikasi yang dilakukan:
#   - signature v2 valid
#   - networkSecurityConfig terpasang (trust system + user)
#   - cleartextTrafficPermitted = false (HTTPS-only, hard rule #10)
#   - package ID tanpa ".debug" (build release, bukan debug)
# =============================================================================
set -euo pipefail

RED=$'\033[0;31m'; GRN=$'\033[0;32m'; YLW=$'\033[0;33m'; CYN=$'\033[0;36m'; RST=$'\033[0m'
ok()   { echo "  ${GRN}✅${RST} $1"; }
info() { echo "  ${CYN}ℹ️ ${RST} $1"; }
die()  { echo "  ${RED}❌${RST} $1"; exit 1; }
head_() { echo; echo "${CYN}=== $1 ===${RST}"; }

export ANDROID_HOME="${ANDROID_HOME:-/home/hype_amd/android-sdk}"
export JAVA_HOME="${JAVA_HOME:-/home/hype_amd/jdk17}"
export PATH="$JAVA_HOME/bin:$PATH"

GRADLE="${GRADLE:-/home/hype_amd/gradle-8.13/bin/gradle}"
AAPT="$(ls "$ANDROID_HOME"/build-tools/*/aapt2 2>/dev/null | tail -1)"
APKSIGNER="$(ls "$ANDROID_HOME"/build-tools/*/apksigner 2>/dev/null | tail -1)"
DEST="${APK_DEST:-/mnt/d/Nugraha Group/Project Ticketing/APK Baru}"

[ -x "$GRADLE" ] || die "gradle tidak ditemukan: $GRADLE"
[ -n "$AAPT" ] || die "aapt2 tidak ditemukan"
[ -n "$APKSIGNER" ] || die "apksigner tidak ditemukan"

# ⭐ Resolusi path ABSOLUT: $0 bisa dipanggil relatif (mis.
#   `bash ../deploy/scripts/build-release-apk.sh`) ⇒ dirname/../.. tidak
#   tentu repo root. Ambil path absolut lebih dulu.
SCRIPT_PATH="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_PATH/../.." && pwd)"
# ⭐ Gradle project ada di device-apps/ (bukan repo root).
DEVICE_APPS="$REPO_ROOT/device-apps"
cd "$DEVICE_APPS" || die "gagal cd ke $DEVICE_APPS"
echo "  repo root : $REPO_ROOT"
echo "  build dir : $DEVICE_APPS"

echo "════════════════════════════════════════════════════════════"
echo "  Build APK Release — Ticketing Wahana"
echo "════════════════════════════════════════════════════════════"

# ── 1. Build ────────────────────────────────────────────────────────────────
head_ "1. Build"
"$GRADLE" :loket:assembleRelease :gate:assembleRelease --console=plain --offline 2>&1 | tail -6 | sed 's/^/   /'
ok "assembleRelease selesai"

# ── 2. Verifikasi tiap APK ─────────────────────────────────────────────────
for APP in loket gate; do
  APK="device-apps/$APP/build/outputs/apk/release/$APP-release.apk"
  [ -f "$APK" ] || die "APK tidak ditemukan: $APK"

  echo
  head_ "2.$([ "$APP" = "loket" ] && echo 1 || echo 2) $APP-release.apk"

  # a) signature
  if "$APKSIGNER" verify "$APK" >/dev/null 2>&1; then
    DN=$("$APKSIGNER" verify --print-certs "$APK" 2>/dev/null | grep -m1 "certificate DN" | sed 's/.*certificate DN: //')
    ok "signature valid — $DN"
  else
    die "signature TIDAK valid"
  fi

  # b) package ID (harus tanpa .debug)
  PKG=$("$AAPT" dump badging "$APK" 2>/dev/null | grep -m1 "package:" | awk '{print $2}' | tr -d "'")
  if [[ "$PKG" == *.debug ]]; then
    die "package ID '$PKG' contain .debug — ini build debug, bukan release!"
  fi
  ok "package ID = $PKG (release)"

  # c) networkSecurityConfig terpasang
  NSC=$("$AAPT" dump xmltree --file AndroidManifest.xml "$APK" 2>/dev/null | grep -c "networkSecurityConfig")
  if [ "$NSC" -ge 1 ]; then
    ok "networkSecurityConfig terpasang"
  else
    die "networkSecurityConfig TIDAK terpasang — CA internal klien tak akan dipercaya"
  fi

  # d) cleartext harus MATI + trust user CA
  RES=$("$AAPT" dump resources "$APK" 2>/dev/null | grep -oE "res/xml/[a-zA-Z0-9_]*\.xml" | head -1)
  NSCFILE=$(for f in $($AAPT dump resources "$APK" 2>/dev/null | grep -oE "res/[a-zA-Z0-9_/]*\.xml" | sort -u); do
    if unzip -p "$APK" "$f" 2>/dev/null | strings | grep -q "network-security-config"; then echo "$f"; break; fi
  done)
  if [ -n "$NSCFILE" ]; then
    CFG=$("$AAPT" dump xmltree --file "$NSCFILE" "$APK" 2>/dev/null)
    echo "$CFG" | grep -q 'cleartextTrafficPermitted.*=.*"false"' \
      && ok "cleartextTrafficPermitted=false (HTTPS-only)" \
      || { echo "$CFG" | grep -q "cleartextTrafficPermitted" && die "cleartext PERNAH diizinkan"; }
    echo "$CFG" | grep -qE 'A: src.*"user"' \
      && ok "trust-anchors: user (CA internal klien dipercaya)" \
      || die "trust-anchors tidak memuat CA user — self-signed akan GAGAL"
    echo "$CFG" | grep -qE 'A: src.*"system"' \
      && ok "trust-anchors: system (tetap pakai CA bawaan)"
  else
    die "file network_security_config tidak ditemukan di APK"
  fi

  # e) checksum
  SHA=$(sha256sum "$APK" | cut -d' ' -f1)
  info "sha256 = $SHA"
done

# ── 3. Salin ke "APK Baru" ──────────────────────────────────────────────────
head_ "3. Salin ke APK Baru"
if [ -d "$DEST" ]; then
  for APP in loket gate; do
    cp -f "device-apps/$APP/build/outputs/apk/release/$APP-release.apk" "$DEST/$APP-release.apk"
    ok "$APP-release.apk → $DEST"
  done
  sha256sum "$DEST"/loket-release.apk "$DEST"/gate-release.apk | sed 's/^/   /'
else
  warn "Folder tujuan tidak ada: $DEST (dilewati)"
fi

echo
echo "════════════════════════════════════════════════════════════"
echo "  ${GRN}✅ APK release siap${RST}"
echo "  ${GRN}   signature valid · HTTPS-only · CA user diizinkan${RST}"
echo "════════════════════════════════════════════════════════════"
