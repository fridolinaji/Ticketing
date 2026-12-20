# =============================================================================
# Ticketing Wahana — Paket Deploy ke Server Lokal Klien
# =============================================================================
#
# ⭐ QUICK START: docs/RINGKASAN-CEPAT.md
#
# ⭐ Isi paket ini:
#   server/     → source Laravel (backend) + crypto-service, TANPA vendor/
#   apk/        → APK release (Loket + Gate) — HTTPS only, signed
#   tls/        → template nginx/Apache + panduan CA
#   scripts/    → skrip instalasi & verifikasi (bisa dijalankan ulang)
#   docs/       → panduan setup lengkap (server + tablet + ringkasan)
#
# ⭐ URUTAN PENYETELAN:
#   1. scripts/01-check-server.sh       → cek prasyarat server
#   2. scripts/02-setup-database.sh     → buat DB + user + jalankan migrate
#   3. scripts/03-setup-app.sh          → install app (composer + .env + optimize)
#   4. scripts/04-setup-tls.sh          → buat self-signed CA + certificate
#   5. scripts/05-setup-webserver.sh    → nginx/Apache + PHP-FPM + systemd
#   6. scripts/06-verify-deployment.sh  → verifikasi end-to-end
#   7. scripts/07-license-activate.sh   → redeem kode lisensi dari vendor
#   8. docs/Panduan-Setup-Tablet.md     → install APK + pairing + CA di tablet
#
# ⭐ CATATAN PENTING:
#   - Paket ini TIDAK berisi .env (harus diisi manual di server).
#   - Paket ini TIDAK berisi vendor/ (dibangun di server via composer).
#   - Paket ini TIDAK berisi secret/private key apa pun.
#   - APK RELEASE = HTTPS only. CA internal klien WAJIB diinstall di tablet
#     (lihat docs/Panduan-Setup-Tablet.md §2).
#
# ⭐ LISENSI (F8.3) — proteksi pembayaran:
#   - `tls/license/trusted-keys.json` = PUBLIC key penerbit (aman, ikut paket).
#   - PRIVATE key penerbit TIDAK ada di paket — hanya di mesin vendor.
#   - Tanpa redeem kode dari vendor, top-up & transaksi DITOLAK (403).
#   - Panduan lengkap: docs/Panduan-Lisensi.md
# =============================================================================

# ── Identitas instalasi (diisi saat setup) ───────────────────────────────────
# Host/IP server lokal klien (dipakai untuk URL, cert SAN, dan pairing)
SERVER_HOST=192.168.1.10

# Nama aplikasi & path install di server
APP_NAME="Ticketing Wahana"
APP_PATH=/var/www/ticketing-wahana

# ── Database ─────────────────────────────────────────────────────────────────
DB_NAME=ticketing
DB_USER=ticketing
DB_PASS=
DB_HOST=127.0.0.1
DB_PORT=5432

# ── Token & secret (WAJIB diisi, jangan dikosongkan) ──────────────────────────
# Token device (dipakai APK untuk header X-Device-Token)
GATE_REQUIRE_DEVICE_TOKEN=true
# Token service internal (crypto-service → server ticketing)
INTERNAL_SERVICE_TOKEN=
# Token bridge (bridge native di tablet)
BRIDGE_TOKEN=

# ── TLS ──────────────────────────────────────────────────────────────────────
TLS_ENABLED=true
TLS_FORCE_HTTPS=true
