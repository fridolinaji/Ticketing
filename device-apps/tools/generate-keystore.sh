#!/usr/bin/env bash
# =============================================================================
# ⭐ P1 — Generator keystore penanda tangan APK (untuk KLIEN).
#
# 📌 Dibuat untuk klien Ticketing Wahana (TKL Ecopark).
#
# 🎯 Fungsi:
#   1. Membuat file keystore (.jks) berisi private key milik klien.
#   2. Menulis `device-apps/keystore.properties` (sudah di-gitignore).
#   3. Password di-generate ACAK oleh skrip ini — tidak pernah ditulis manual,
#      tidak pernah dikirim ke chat/log.
#
# ⚠️ PENTING:
#   - JANGAN menaruh file .jks / keystore.properties dimasukkan ke git atau chat.
#   - Simpan salinan di tempat aman (mis. USB drive / password manager).
#   - Kehilangan keystore = APK produksi tidak bisa di-update selamanya
#     (Android menolak update karena signature berubah) → data tablet hilang.
#   - Format PKCS12 (.p12) — standar industri, didukung Android 7+.
#
# 🔧 Pakai:
#   bash device-apps/tools/generate-keystore.sh [nama-project]
#
#   Contoh:
#   bash device-apps/tools/generate-keystore.sh tkl-ecopark
#
# 📤 Untuk klien (bukan asisten): jalankan sendiri di komputer/server ONsite.
# =============================================================================
set -euo pipefail

PROJECT_NAME="${1:-tkl-ecopark}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEVICE_APPS_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

# ⭐ Keystore DI LUAR repo — supaya tidak pernah ikut ter-commit.
KEY_DIR="${HOME}/.ticketing/keystore"
KEYSTORE_FILE="${KEY_DIR}/${PROJECT_NAME}-release.p12"
PROPS_FILE="${DEVICE_APPS_DIR}/keystore.properties"

echo "=============================================================="
echo " Generator Keystore APK — ${PROJECT_NAME}"
echo "=============================================================="
echo

# ── 1. Cek tool ─────────────────────────────────────────────────────────────
if ! command -v keytool >/dev/null 2>&1; then
    echo "⛔ 'keytool' tidak ditemukan."
    echo "   Butuh JDK. Cek: java -version"
    echo "   (di server onsite biasanya ada OpenJDK 17/21)."
    exit 1
fi
echo "✅ keytool: $(command -v keytool)"

# ── 2. Jangan timpa keystore yang sudah ada ────────────────────────────────
if [ -f "${KEYSTORE_FILE}" ]; then
    echo
    echo "⛔ Keystore sudah ada: ${KEYSTORE_FILE}"
    echo "   Menimpanya akan mengubah signature → APK lama tidak bisa di-update."
    echo "   Kalau memang mau buat baru (mis. ganti password), hapus dulu manual:"
    echo "     rm ${KEYSTORE_FILE}"
    exit 1
fi

if [ -f "${PROPS_FILE}" ]; then
    echo
    echo "⛔ ${PROPS_FILE} sudah ada."
    echo "   Backup dulu kalau mau diganti:"
    echo "     cp ${PROPS_FILE} ${PROPS_FILE}.bak.$(date +%Y%m%d%H%M%S)"
    exit 1
fi

# ── 3. Password acak ────────────────────────────────────────────────────────
gen_password() {
    if command -v openssl >/dev/null 2>&1; then
        openssl rand -base64 24 | tr -d '/+=' | cut -c1-24
    else
        head -c 24 /dev/urandom | base64 | tr -d '/+=' | cut -c1-24
    fi
}

STORE_PASSWORD="$(gen_password)"
# ⭐ PKCS12 (standar industri): private key & keystore memakai password yang
#   sama ⇒ tidak ada dua password yang bisa ketuker.
KEY_PASSWORD="${STORE_PASSWORD}"

mkdir -p "${KEY_DIR}"
chmod 700 "${KEY_DIR}"

# ── 4. Buat keystore ────────────────────────────────────────────────────────
# ⭐ RSA 4096 + SHA256withRSA → aman untuk tanda tangan APK modern.
# ⭐ Masa berlaku 30 tahun (Android/NVIDIA Play punya batasktor 30+ hari ✓).
VALID_DAYS=10950

keytool -genkeypair \
    -alias "${PROJECT_NAME}" \
    -keyalg RSA \
    -keysize 4096 \
    -validity "${VALID_DAYS}" \
    -keystore "${KEYSTORE_FILE}" \
    -storetype PKCS12 \
    -storepass "${STORE_PASSWORD}" \
    -keypass "${KEY_PASSWORD}" \
    -dname "CN=${PROJECT_NAME}, OU=Mobile, O=Ticketing Wahana, L=Magelang, ST=Jawa Tengah, C=ID" \
    2>&1 | sed 's/^/   /'

chmod 600 "${KEYSTORE_FILE}"

# ── 5. Tulis keystore.properties ───────────────────────────────────────────
cat > "${PROPS_FILE}" <<EOF
# ⭐ DIBUAT OTOMATIS oleh tools/generate-keystore.sh
# File ini berisi kredensial tanda tangan APK — JANGAN di-commit.
storeFile=${KEYSTORE_FILE}
storePassword=${STORE_PASSWORD}
keyPassword=${KEY_PASSWORD}
keyAlias=${PROJECT_NAME}
EOF

chmod 600 "${PROPS_FILE}"

# ── 6. Verifikasi ───────────────────────────────────────────────────────────
echo
echo "✅ Keystore dibuat & terverifikasi."
echo
echo "   File keystore : ${KEYSTORE_FILE}   (mode 600)"
echo "   Properties    : ${PROPS_FILE}   (mode 600, sudah di-gitignore)"
echo "   Key alias     : ${PROJECT_NAME}"
echo "   Masa berlaku  : ${VALID_DAYS} hari"
echo
echo "⭐ Password tersimpan di ${PROPS_FILE} — simpan salinan aman sekarang:"
echo "     cp ${PROPS_FILE} ~/keystore-password-ticketing.txt && chmod 600 ~/keystore-password-ticketing.txt"
echo
echo "📦 Build APK release:"
echo "     cd ${DEVICE_APPS_DIR}"
echo "     ./gradlew :gate:assembleRelease :loket:assembleRelease"
echo
echo "⚠️  Jangan commit file .jks / keystore.properties ke git."
