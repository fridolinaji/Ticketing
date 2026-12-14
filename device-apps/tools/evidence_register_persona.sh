#!/usr/bin/env bash
# ⭐ Bukti kontrak T3.5: payload registrasi persona → kolom DB terisi.
#
# Mengirim payload PERSIS seperti yang dikirim app LOKET (field persona dari
# read-back kartu fisik) ke endpoint registrasi sungguhan, lalu memverifikasi
# kolom `cards` terisi.
#
# ⚠️ Memakai UID uji (FE-EVIDENCE-...) supaya kartu fisik 54082C39 tidak
#    tersentuh. Baris uji DIHAPUS di akhir (bersih).
set -euo pipefail

BACKEND="/home/hype_amd/workspace/ticketing-wahana/backend"
BASE="${BASE:-http://127.0.0.1:8137}"
UID_TEST="FE7EVIDENCE01"

TOKEN="$(sed -n 's/^SEED_DEVICE_TOKEN=//p' "$BACKEND/.env" | head -1 | tr -d '\r')"
TOKEN="${TOKEN%\"}"; TOKEN="${TOKEN#\"}"

echo "=== 1. Kirim payload registrasi (field persona) ==="
BODY="{\"debugToken\":\"$TOKEN\",\"tid\":\"pos-taman-kyai-langgeng-1-0051\",\"card_uid\":\"$UID_TEST\",\"card_number\":\"$UID_TEST\",\"reg_db\":\"1797235178000000\",\"card_type\":3,\"card_expirity\":\"2027-12-14\"}"
RESP="$(curl -s -m 20 -X POST "$BASE/api/v1/card/register" \
  -H 'Content-Type: application/json' \
  -H 'Accept: application/json' \
  -d "$BODY")"
echo "  response: $RESP"

echo
echo "=== 2. Verifikasi kolom di DB ==="
cd "$BACKEND"
php artisan tinker --execute="
\$c = new class extends Illuminate\Database\Eloquent\Model { protected \$table='cards'; };
\$r = \$c::where('card_uid','$UID_TEST')->first();
if (!\$r) { echo '  ❌ BARIS TIDAK ADA\n'; exit; }
printf(\"  reg_db=%s | card_type=%s | card_expirity=%s | status=%s\n\",
  \$r->reg_db, \$r->card_type, \$r->card_expirity, \$r->status);
" 2>&1 | tail -3

echo
echo "=== 3. Bersihkan baris uji ==="
php artisan tinker --execute="
\$c = new class extends Illuminate\Database\Eloquent\Model { protected \$table='cards'; };
\$n = \$c::where('card_uid','$UID_TEST')->delete();
echo \"  baris uji dihapus: \$n\n\";
\$sisa = \$c::where('card_uid','$UID_TEST')->count();
echo \"  sisa baris uji: \$sisa\n\";
\$total = \$c::count();
echo \"  total kartu di DB: \$total\n\";
" 2>&1 | tail -4
