#!/bin/bash
# ⭐ Uji endpoint registrasi kartu device (Sesi C Tahap 2A).
#
# ⚠️ Token device TIDAK PERNAH dicetak ke stdout/log — hanya panjangnya.
# ⚠️ UID uji pakai prefiks TEST- ⇒ kartu uji dibersihkan di akhir.
set -uo pipefail
cd /home/hype_amd/workspace/ticketing-wahana/backend

# ⭐ Token device ASLI diambil dari DataStore tablet (mode 600).
TOKEN_FILE="/home/hype_amd/.hermes/profiles/ticketing/cache/scratch/dev_device_token.txt"
if [ ! -f "$TOKEN_FILE" ]; then
  echo "⛔ token file tidak ada: $TOKEN_FILE"
  echo "   jalankan: device-apps/tools/fetch-device-token.sh"
  exit 1
fi
TOK=$(cat "$TOKEN_FILE" | tr -d '\r\n')
echo "token terbaca (panjang=${#TOK}, nilai tidak dicetak)"

BASE="http://127.0.0.1:8137"
UID_TEST="TEST-AUTH-001"

echo
echo "=== 1) TANPA token → harus 401 ==="
curl -s -o /tmp/reg_noauth.json -w "  HTTP %{http_code}\n" \
  -X POST "$BASE/api/v1/card/register" \
  -H 'Content-Type: application/json' \
  -d "{\"tid\":\"GATE01\",\"card_uid\":\"$UID_TEST\"}"
echo -n "  body: "; head -c 160 /tmp/reg_noauth.json; echo

echo
echo "=== 2) DENGAN token + tid=GATE01 → harus 200 & response.code=0 ==="
curl -s -o /tmp/reg_auth.json -w "  HTTP %{http_code}\n" \
  -X POST "$BASE/api/v1/card/register" \
  -H 'Content-Type: application/json' \
  -H "X-Device-Token: $TOK" \
  -d "{\"tid\":\"GATE01\",\"card_uid\":\"$UID_TEST\"}"
echo -n "  body: "; head -c 260 /tmp/reg_auth.json; echo

echo
echo "=== 3) DENGAN token + tid=TERMINAL_LAIN → harus 401 (device tidak boleh pakai terminal lain) ==="
curl -s -o /tmp/reg_other.json -w "  HTTP %{http_code}\n" \
  -X POST "$BASE/api/v1/card/register" \
  -H 'Content-Type: application/json' \
  -H "X-Device-Token: $TOK" \
  -d "{\"tid\":\"GATE99\",\"card_uid\":\"$UID_TEST-OTHER\"}"
echo -n "  body: "; head -c 160 /tmp/reg_other.json; echo

echo
echo "=== 4) DENGAN token, TANPA tid → terminal dari kredensial token ==="
curl -s -o /tmp/reg_notid.json -w "  HTTP %{http_code}\n" \
  -X POST "$BASE/api/v1/card/register" \
  -H 'Content-Type: application/json' \
  -H "X-Device-Token: $TOK" \
  -d "{\"card_uid\":\"$UID_TEST-NOTID\"}"
echo -n "  body: "; head -c 200 /tmp/reg_notid.json; echo

echo
echo "=== 5) CROSS-TENANT: payload mid/bid merchant lain → kartu tetap di merchant terminal ==="
curl -s -o /tmp/reg_x.json -w "  HTTP %{http_code}\n" \
  -X POST "$BASE/api/v1/card/register" -H 'Content-Type: application/json' \
  -H "X-Device-Token: $TOK" \
  -d "{\"tid\":\"GATE01\",\"mid\":999,\"bid\":999,\"card_uid\":\"TEST-AUTH-X\"}"
echo -n "  "; head -c 190 /tmp/reg_x.json; echo

echo
echo "=== 6) kartu uji dibuat? (merchant harus = merchant terminal) ==="
php artisan tinker --execute="
foreach (['TEST-AUTH-001','TEST-AUTH-X','TEST-AUTH-NOTID'] as \$u) {
  \$c = \App\Models\Card::where('card_uid', \$u)->first();
  echo '  '.\$u.' → '.(\$c ? 'merchant_id='.\$c->merchant_id.' status='.\$c->status.' balance='.\$c->balance_cached : 'TIDAK ADA').PHP_EOL;
}
\$t = \App\Models\Terminal::where('terminal_code','GATE01')->first();
echo '  merchant terminal GATE01 = '.(\$t ? \$t->merchant_id : '?').PHP_EOL;
" 2>&1 | tail -5

echo
echo "=== 7) validasi kartu uji terdaftar (card-validation) ==="
curl -s -o /tmp/reg_val.json -w "  HTTP %{http_code}\n" \
  -X POST "$BASE/api/v1/card-validation" -H 'Content-Type: application/json' \
  -H "X-Device-Token: $TOK" \
  -d "{\"tid\":\"GATE01\",\"card_number\":\"$UID_TEST\",\"card_uid\":\"$UID_TEST\"}"
echo -n "  "; head -c 220 /tmp/reg_val.json; echo

echo
echo "=== 8) BERSIHKAN kartu uji ==="
php artisan tinker --execute="
\$n = \App\Models\Card::where('card_uid','like','TEST-AUTH-%')->delete();
echo '  kartu uji dihapus: '.\$n.PHP_EOL;
" 2>&1 | tail -2
