#!/usr/bin/env bash
# =============================================================================
# 01-check-server.sh — Cek prasyarat server lokal klien
# =============================================================================
# Jalankan SEBAGIAN BESAR sebagai root:
#   sudo bash scripts/01-check-server.sh
#
# TUJUAN: ditemukan masalah prasyarat SEBELUM install, bukan di tengah jalan.
# Exit code: 0 = semua wajib terpenuhi, 1 = ada yang wajib kurang.
# =============================================================================
set -uo pipefail

RED=$'\033[0;31m'; GRN=$'\033[0;32m'; YLW=$'\033[0;33m'; CYN=$'\033[0;36m'; RST=$'\033[0m'
FAIL=0; WARN=0

ok()   { echo "  ${GRN}✅${RST} $1"; }
warn() { echo "  ${YLW}⚠️ ${RST} $1"; WARN=$((WARN+1)); }
bad()  { echo "  ${RED}❌${RST} $1"; FAIL=$((FAIL+1)); }
info() { echo "  ${CYN}ℹ️ ${RST} $1"; }
head_() { echo; echo "${CYN}=== $1 ===${RST}"; }

echo "════════════════════════════════════════════════════════════"
echo "  Ticketing Wahana — Cek Prasyarat Server"
echo "  $(date '+%Y-%m-%d %H:%M:%S %Z')"
echo "════════════════════════════════════════════════════════════"

# ── 1. Sistem operasi ───────────────────────────────────────────────────────
head_ "1. Sistem Operasi"
if [ -r /etc/os-release ]; then
  . /etc/os-release
  echo "  OS      : $PRETTY_NAME"
  echo "  Kernel  : $(uname -r)"
  echo "  Arsitektur: $(uname -m)"
  case "$ID" in
    ubuntu|debian) info "Distro terdeteksi (paket apt) — panduan di docs/ suited untuk Debian/Ubuntu" ;;
    rhel|centos|rocky|almalinux) warn "Distro RPM — perintah install di docs/ perlu disesuaikan (dnf, bukan apt)" ;;
    *) warn "OS '$ID' tidak umum — pastikan PHP 8.2+ & PostgreSQL terinstall manual" ;;
  esac
else
  bad "Tidak bisa membaca /etc/os-release"
fi

# ── 2. PHP ──────────────────────────────────────────────────────────────────
head_ "2. PHP (minimal 8.2 — butuh ext: pdo_pgsql, mbstring, openssl, curl, xml, dom, zip, bcmath, gd, intl)"
if command -v php >/dev/null 2>&1; then
  PHPV=$(php -r 'echo PHP_VERSION;')
  echo "  PHP binary: $(command -v php)  versi $PHPV"
  if php -r 'exit(PHP_VERSION_ID >= 80200 ? 0 : 1);'; then
    ok "Versi PHP $PHPV memenuhi (>= 8.2)"
  else
    bad "PHP $PHPV terlalu lama — butuh >= 8.2 (Laravel 13)"
  fi
  echo "  Extension:"
  for EXT in pdo_pgsql pgsql mbstring openssl curl xml dom zip bcmath gd intl fileinfo tokenizer; do
    if php -m | grep -qix "$EXT"; then
      ok "ext-$EXT"
    else
      bad "ext-$EXT HILANG (wajib)"
    fi
  done
  # ⭐ extension wajib yang sering luput
  if php -m | grep -qix "pdo_mysql"; then
    info "ext-pdo_mysql ada (tidak wajib — DB pakai PostgreSQL)"
  fi
else
  bad "PHP tidak terinstall"
fi

# ── 3. Composer ─────────────────────────────────────────────────────────────
head_ "3. Composer"
if command -v composer >/dev/null 2>&1; then
  ok "Composer $(composer --version 2>/dev/null | head -1 | sed 's/Composer version //')"
else
  bad "Composer tidak ada — wajib untuk install vendor/ (panduan: docs/ bagian install composer)"
fi

# ── 4. PostgreSQL ───────────────────────────────────────────────────────────
head_ "4. PostgreSQL (server + client)"
if command -v psql >/dev/null 2>&1; then
  ok "psql: $(psql --version)"
else
  bad "psql tidak ada — install postgresql-client"
fi
if command -v pg_isready >/dev/null 2>&1; then
  if pg_isready -q 2>/dev/null; then
    ok "Server PostgreSQL berjalan & siap menerima koneksi"
  else
    bad "PostgreSQL server tidak berjalan — systemctl start postgresql"
  fi
else
  warn "pg_isready tidak ada (server mungkin belum terinstall)"
fi

# ── 5. Web server & PHP-FPM ─────────────────────────────────────────────────
head_ "5. Web Server + PHP-FPM"
if command -v nginx >/dev/null 2>&1; then
  ok "nginx $(nginx -v 2>&1 | sed 's|nginx version: ||')"
else
  info "nginx tidak ada (boleh — pakai Apache)"
fi
if command -v apache2 >/dev/null 2>&1; then
  ok "Apache2 $(apache2 -v 2>/dev/null | head -1 | sed 's|Server version: ||')"
else
  info "apache2 tidak ada (boleh — pakai nginx)"
fi
if ls /etc/php/*/fpm 2>/dev/null | grep -q .; then
  ok "PHP-FPM terinstall: $(ls -d /etc/php/*/fpm | head -1)"
else
  bad "PHP-FPM tidak ada — WAJIB (nginx/Apache butuh PHP-FPM, bukan mod_php)"
fi

# ── 6. TLS tools ────────────────────────────────────────────────────────────
head_ "6. TLS (openssl)"
if command -v openssl >/dev/null 2>&1; then
  ok "openssl $(openssl version | awk '{print $2}')"
else
  bad "openssl tidak ada — wajib untuk generate self-signed certificate"
fi

# ── 7. Utilitas sistem ──────────────────────────────────────────────────────
head_ "7. Utilitas Sistem"
for U in curl unzip git rsync systemctl tar; do
  if command -v "$U" >/dev/null 2>&1; then ok "$U"; else warn "$U tidak ada"; fi
done

# ── 8. Resource ─────────────────────────────────────────────────────────────
head_ "8. Resource"
if [ -r /proc/meminfo ]; then
  MEM=$(awk '/MemTotal/{printf "%.1f", $2/1048576}' /proc/meminfo)
  ok "RAM ${MEM} GB (rekomendasi >= 4 GB untuk PHP-FPM + PostgreSQL)"
fi
if [ -r /proc/uptime ]; then
  UPT=$(awk '{printf "%.1f", $1/3600}' /proc/uptime)
  info "Uptime ${UPT} jam"
fi
df -h / 2>/dev/null | tail -1 | awk '{print "  Disk /: " $2 " total, " $4 " tersedia (" $5 ")"}'

# ── 9. Jaringan lokal ───────────────────────────────────────────────────────
head_ "9. Jaringan (untuk tablet & pairing)"
if command -v ip >/dev/null 2>&1; then
  echo "  IP address server:"
  ip -4 addr show scope global 2>/dev/null | grep -E "inet " | awk '{print "    " $2 "  (" $NF ")"}'
  GW=$(ip route 2>/dev/null | awk '/default/{print $3; exit}')
  [ -n "$GW" ] && info "Gateway: $GW" && ok "Gateway reachable" || warn "Tidak ada default route"
fi

# ── RINGKASAN ───────────────────────────────────────────────────────────────
echo
echo "════════════════════════════════════════════════════════════"
if [ "$FAIL" -eq 0 ]; then
  echo "  ${GRN}✅ PRASYARAT TERPENUHI${RST}  (peringatan: $WARN)"
  echo "  Lanjut ke: scripts/02-setup-database.sh"
  echo "════════════════════════════════════════════════════════════"
  exit 0
else
  echo "  ${RED}❌ ADA $FAIL PRASYARAT YANG BELUM TERPENUHI${RST}  (peringatan: $WARN)"
  echo "  Perbaiki dulu, lalu ulangi. Detail tiap item di atas."
  echo "  Lihat docs/Panduan-Setup-Server.md untuk cara Install tiap item."
  echo "════════════════════════════════════════════════════════════"
  exit 1
fi
