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
# ⭐ PENTING: jangan pipe output producer panjang ke `grep -m1`/`head -1`.
#   Producer menutup pipe duluan => SIGPIPE (exit 141) => `set -e` +
#   `pipefail` membunuh skrip. Ambil output ke variabel dulu, baru grep.
for APP in loket gate; do
  APK="$APP/build/outputs/apk/release/$APP-release.apk"
  [ -f "$APK" ] || die "APK tidak ditemukan: $APK"

  echo
  head_ "2.$([ "$APP" = "loket" ] && echo 1 || echo 2) $APP-release.apk"

  # a) signature
  if "$APKSIGNER" verify "$APK" >/dev/null 2>&1; then
    CERTS=$("$APKSIGNER" verify --print-certs "$APK" 2>/dev/null)
    DN=$(printf '%s\n' "$CERTS" | grep "certificate DN" | head -1 | sed 's/.*certificate DN: //')
    ok "signature valid — $DN"
  else
    die "signature TIDAK valid"
  fi

  # b) package ID (harus tanpa .debug)
  BADGING=$("$AAPT" dump badging "$APK" 2>/dev/null)
  PKG=$(printf '%s\n' "$BADGING" | grep "package:" | head -1 | awk '{print $2}' | tr -d "'" | sed 's/^name=//')
  if [[ "$PKG" == *.debug ]]; then
    die "package ID '$PKG' contain .debug — ini build debug, bukan release!"
  fi
  ok "package ID = $PKG (release)"

  # c) networkSecurityConfig terpasang di manifest
  MANIFEST=$("$AAPT" dump xmltree --file AndroidManifest.xml "$APK" 2>/dev/null)
  if printf '%s\n' "$MANIFEST" | grep -q "networkSecurityConfig"; then
    ok "networkSecurityConfig terpasang"
  else
    die "networkSecurityConfig TIDAK terpasang — CA internal klien tak akan dipercaya"
  fi

  # d) cleartext harus MATI + trust user CA
  RESOUT=$("$AAPT" dump resources "$APK" 2>/dev/null)
  NSCFILE=""
  while IFS= read -r f; do
    [ -n "$f" ] || continue
    if unzip -p "$APK" "$f" 2>/dev/null | strings | grep -q "network-security-config"; then
      NSCFILE="$f"; break
    fi
  done < <(printf '%s\n' "$RESOUT" | grep -oE "res/[a-zA-Z0-9_/.-]*\.xml" | sort -u)

  if [ -n "$NSCFILE" ]; then
    ok "file config = $NSCFILE"
    CFG=$("$AAPT" dump xmltree --file "$NSCFILE" "$APK" 2>/dev/null)

    # ⭐ aapt2 xmltree mencetak `A: cleartextTrafficPermitted=false` TANPA kutip
    if printf '%s\n' "$CFG" | grep -qE 'cleartextTrafficPermitted=(false|"false")'; then
      ok "cleartextTrafficPermitted=false (HTTPS-only)"
    elif printf '%s\n' "$CFG" | grep -q "cleartextTrafficPermitted"; then
      die "cleartext PERNAH diizinkan"
    else
      die "cleartextTrafficPermitted tidak ditemukan di $NSCFILE"
    fi

    if printf '%s\n' "$CFG" | grep -qE 'A: src.*"user"'; then
      ok "trust-anchors: user (CA internal klien dipercaya)"
    else
      die "trust-anchors tidak memuat CA user — self-signed akan GAGAL"
    fi

    if printf '%s\n' "$CFG" | grep -qE 'A: src.*"system"'; then
      ok "trust-anchors: system (tetap pakai CA bawaan)"
    else
      die "trust-anchors system hilang"
    fi
  else
    die "file network_security_config tidak ditemukan di APK"
  fi

  # e) checksum
  SHA=$(sha256sum "$APK" | cut -d" " -f1)
  info "sha256 = $SHA"
done

# ── 2b. Build + verifikasi APK DEBUG (pilot LAN) ───────────────────────────
# ⭐ Debug = HANYA untuk pilot di jaringan lokal (cleartext ke IP dev).
#   Release tetap HTTPS-only. Keduanya boleh dipasang BERSAMAAN
#   (package ID berbeda: .loket vs .loket.debug).
head_ "2b. Build APK Debug (pilot LAN)"
"$GRADLE" :loket:assembleDebug :gate:assembleDebug --console=plain --offline 2>&1 | tail -4 | sed 's/^/   /'
ok "assembleDebug selesai"

for APP in loket gate; do
  DAPK="$APP/build/outputs/apk/debug/$APP-debug.apk"
  [ -f "$DAPK" ] || die "APK debug tidak ditemukan: $DAPK"
  echo
  head_ "2b.$([ "$APP" = "loket" ] && echo 1 || echo 2) $APP-debug.apk"

  DBADGING=$("$AAPT" dump badging "$DAPK" 2>/dev/null)
  DPKG=$(printf '%s\n' "$DBADGING" | grep "package:" | head -1 | awk '{print $2}' | tr -d "'" | sed 's/^name=//')
  if [[ "$DPKG" == *.debug ]]; then
    ok "package ID = $DPKG (paket terpisah dari release)"
  else
    die "package ID '$DPKG' bukan .debug — build debug tak terbedakan dari release!"
  fi

  # cleartext harus HANYA untuk IP dev, bukan wildcard
  DRESOUT=$("$AAPT" dump resources "$DAPK" 2>/dev/null)
  DNSCFILE=""
  while IFS= read -r f; do
    [ -n "$f" ] || continue
    if unzip -p "$DAPK" "$f" 2>/dev/null | strings | grep -q "network-security-config"; then
      DNSCFILE="$f"; break
    fi
  done < <(printf '%s\n' "$DRESOUT" | grep -oE "res/[a-zA-Z0-9_/.-]*\.xml" | sort -u)

  if [ -n "$DNSCFILE" ]; then
    DCFG=$("$AAPT" dump xmltree --file "$DNSCFILE" "$DAPK" 2>/dev/null)
    if printf '%s\n' "$DCFG" | grep -qE 'cleartextTrafficPermitted=false'; then
      ok "cleartextTrafficPermitted=false (default — hanya domain dev yang diizinkan)"
    elif printf '%s\n' "$DCFG" | grep -q "cleartextTrafficPermitted"; then
      ok "cleartextTrafficPermitted=true (⚠️ hanya untuk pilot LAN)"
    fi
    if printf '%s\n' "$DCFG" | grep -qE '192\.168\.|10\.0\.2\.2|127\.0\.0\.1|localhost'; then
      ok "whitelist IP dev ada di NSC debug"
    else
      info "whitelist IP dev tidak terdeteksi — cek manual bila perlu"
    fi
  else
    info "tidak ada NSC di build debug (cleartext mungkin default)"
  fi

  DSHA=$(sha256sum "$DAPK" | cut -d" " -f1)
  info "sha256 = $DSHA"
done

# ── 3. Salin ke "APK Baru" ──────────────────────────────────────────────────
head_ "3. Salin ke APK Baru"
if [ -d "$DEST" ]; then
  for APP in loket gate; do
    cp -f "$APP/build/outputs/apk/release/$APP-release.apk" "$DEST/$APP-release.apk"
    ok "$APP-release.apk → $DEST"
    if [ -f "$APP/build/outputs/apk/debug/$APP-debug.apk" ]; then
      cp -f "$APP/build/outputs/apk/debug/$APP-debug.apk" "$DEST/$APP-debug.apk"
      ok "$APP-debug.apk → $DEST"
    fi
  done
  sha256sum "$DEST"/*-release.apk "$DEST"/*-debug.apk 2>/dev/null | sed 's/^/   /'
else
  warn "Folder tujuan tidak ada: $DEST (dilewati)"
fi

echo
echo "════════════════════════════════════════════════════════════"
echo "  ${GRN}✅ APK release siap${RST}"
echo "  ${GRN}   signature valid · HTTPS-only · CA user diizinkan${RST}"
echo "════════════════════════════════════════════════════════════"
