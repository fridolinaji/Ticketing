#!/usr/bin/env bash
# ⭐ Verifikasi T3.5 on-device: app mengirim profil persona saat registrasi.
#
#rottling Yang dibuktikan:
#   1) native bisa READ-BACK reg_db / card_type / card_expirity dari kartu fisik
#      (probe PERSONA_DIAG_PROBE — read-only, tidak menulis kartu)
#   2) nilainya cocok dengan yang tersimpan di server (`cards.reg_db` dll)
#
# Pakai:
#   bash device-apps/tools/verify_persona_ondevice.sh
set -euo pipefail

ADB="${ADB:-/mnt/c/bstools/platform-tools/adb.exe}"
SERIAL="${SERIAL:-192.168.1.22:5555}"
PKG="id.mdd.ticketing.loket.debug"
ACTION="id.mdd.ticketing.cardreadervendor.PERSONA_DIAG_PROBE"

log() { printf '\n=== %s ===\n' "$1"; }

log "1. Probe persona (read-only) — butuh kartu di reader"
"$ADB" -s "$SERIAL" logcat -c 2>/dev/null || true
"$ADB" -s "$SERIAL" shell "am force-stop $PKG" >/dev/null 2>&1
sleep 2
"$ADB" -s "$SERIAL" shell \
  "am broadcast --include-stopped-packages -a $ACTION -p $PKG" >/dev/null 2>&1
sleep 15

log "2. Hasil probe"
OUT="$("$ADB" -s "$SERIAL" logcat -d 2>&1 | tr -d '\r' | grep -iE 'VendorPersonaDiag|regDb|cardType|expiry' | tail -25)"
if [ -z "$OUT" ]; then
  echo "  ⚠️  tidak ada output probe — cek: kartu terpasang di reader?"
  echo "     (kalau reader tidak terdeteksi, Micro-USB HARUS dicabut)"
  exit 2
fi
printf '%s\n' "$OUT"

log "3. Bandingkan dengan server (cards)"
BACKEND="${BACKEND:-http://127.0.0.1:8137}"
UID_HEX="${UID_HEX:-54082C39}"
php "$(dirname "${BASH_SOURCE[0]}")/../../backend/artisan" tinker --execute="
\$c = new class extends Illuminate\Database\Eloquent\Model { protected \$table='cards'; };
\$r = \$c::where('card_uid','$UID_HEX')->first();
if (!\$r) { echo \"  (kartu \$UID_HEX tidak ada di server)\n\"; exit; }
printf(\"  server: reg_db=%s card_type=%s card_expirity=%s\n\", \$r->reg_db, \$r->card_type, \$r->card_expirity);
" 2>&1 | tail -3

log "Selesai"
