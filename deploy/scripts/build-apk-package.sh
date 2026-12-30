#!/usr/bin/env bash
# =============================================================================
# build-apk-package.sh — rakit paket instalasi APK Gate & Loket
# =============================================================================
# Paket berisi: 2 APK rilis + CA + panduan (pemula & teknis) + tool server
#                + README + SHA256SUMS
#
# CARA PAKAI:
#   ./build-apk-package.sh <versi-apk> <nama-paket>
# Contoh:
#   ./build-apk-package.sh 0.3.1 Ticketing-Wahana-APK-2026-12-23-v0.3.1
#
# Prasyarat: APK rilis sudah di-build (device-apps/*/build/outputs/apk/release)
# =============================================================================
set -euo pipefail

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
VER="${1:?versi APK wajib, contoh 0.3.1}"
NAME="${2:?nama paket wajib}"

SRC_APK="$REPO/device-apps"
DOCS="$REPO/deploy/docs"
OUT_ROOT="$REPO/deploy/dist/staging-apk-client"
PKG="$OUT_ROOT/$NAME"

echo "==> Paket: $NAME (APK $VER)"

rm -rf "$PKG"
mkdir -p "$PKG/APK" "$PKG/CA" "$PKG/Dokumen" "$PKG/Tool-Server" "$PKG/Tool-Gate"

# --- 1. APK rilis ---
for app in gate loket; do
  src="$SRC_APK/$app/build/outputs/apk/release/$app-release.apk"
  if [ ! -f "$src" ]; then
    echo "!! APK belum ada: $src" >&2
    echo "   Jalankan: cd device-apps && gradle :$app:assembleRelease" >&2
    exit 1
  fi
  cp "$src" "$PKG/APK/$app-release.apk"
  echo "   + APK/$app-release.apk ($(stat -c%s "$PKG/APK/$app-release.apk") B)"
done

# --- 2. CA server ---
cp "$REPO/deploy/windows/tls/ca.crt" "$PKG/CA/ca.crt"
echo "   + CA/ca.crt"

# --- 3. Dokumen ---
# Panduan untuk kasir/petugas gerbang (non-IT) = dokumen utama
cp "$DOCS/Panduan-Instalasi-APK-Sederhana.md" "$PKG/Dokumen/Panduan-Instalasi-APK.md"
cp "$DOCS/Panduan-Instalasi-APK-Sederhana.html" "$PKG/Dokumen/Panduan-Instalasi-APK.html"
# Panduan admin panel (untuk admin sistem, non-IT)
cp "$DOCS/Panduan-Admin-Setup-Terminal-Wahana.md" "$PKG/Dokumen/Panduan-Admin-Panel.md"
cp "$DOCS/Panduan-Admin-Setup-Terminal-Wahana.html" "$PKG/Dokumen/Panduan-Admin-Panel.html"
# Referensi teknis (untuk teknisi)
cp "$DOCS/Panduan-Setup-Device-Loket-Gate.md" "$PKG/Dokumen/Panduan-Teknis-Referensi.md"
echo "   + Dokumen/ (5 file)"

# --- 4. Tool server ---
cp "$REPO/deploy/windows/provision-device.php" "$PKG/Tool-Server/provision-device.php"
cp "$DOCS/verify-apk-connectivity.sh" "$PKG/Tool-Server/verify-apk-connectivity.sh"
echo "   + Tool-Server/"

# --- 4b. Tool Gate (diagnostik & perbaikan via ADB) ---
# ⭐⭐⭐ 30 Des 2026 — Gate asli Decard P18Q punya port USB tertutup ⇒
#   tool ini bekerja lewat **ADB over TCP (5555)**, bukan kabel USB.
for t in gate-remote-fix.bat gate-barrier-test.sh enable-adb-tcp.sh gate-verify-ondevice.sh; do
  src="$REPO/device-apps/tools/$t"
  if [ -f "$src" ]; then
    cp "$src" "$PKG/Tool-Gate/$t"
    echo "   + Tool-Gate/$t"
  else
    echo "   ! Tool-Gate/$t tidak ada (dilewati)"
  fi
done

# --- 5. README ---
README_SRC="$DOCS/README-paket-$VER.txt"
[ -f "$README_SRC" ] || README_SRC="$DOCS/README-paket-0.3.1.txt"
cp "$README_SRC" "$PKG/README.txt"
echo "   + README.txt"

# --- 6. SHA256SUMS (relative path, tanpa-prefix) ---
cd "$PKG"
find . -type f ! -name SHA256SUMS -printf '%P\n' | sort | xargs -d '\n' sha256sum > SHA256SUMS
echo "   + SHA256SUMS ($(wc -l < SHA256SUMS) entri)"

# --- 7. Verifikasi checksum ---
sha256sum -c SHA256SUMS > /dev/null
echo "==> SHA256SUMS: $(grep -c ': OK$' <(sha256sum -c SHA256SUMS 2>&1))/$(wc -l < SHA256SUMS) OK"

echo "==> Selesai: $PKG"
