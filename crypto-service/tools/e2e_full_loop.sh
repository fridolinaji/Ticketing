#!/usr/bin/env bash
# ⭐⭐⭐ E2E LOOP PENUH: APK (simulasi) -> CRYPTO SERVICE -> SERVER TICKETING -> DB
#
# Yang dibuktikan:
#   1. APKLmembungkus payload jadi `{"_": "<base64 AES>"}` (wire existing)
#   2. crypto-service mendekripsi, meneruskan ke server ticketing
#   3. server ticketing memproses (mutasi saldo) & membalas JSON
#   4. crypto-service MENGENKRIPSI respons
#   5. APK (simulasi) mendekripsi respons -> dapat data kartu
#   6. ⭐ SALDO DI DATABASE benar-benar berubah (bukan cuma mock)
#
# ⭐ Data test memakai database `ticketing_test` — TIDAK menyentuh data asli.
# ⭐ Test data dibersihkan di akhir (hard rule: bersihkan data test).
#
# Jalankan: ./tools/e2e_full_loop.sh
set -euo pipefail

CRYPTO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BACKEND="$(cd "$CRYPTO_DIR/../backend" && pwd)"
WORK="$(mktemp -d)"

PORT_TICKETING=18911
PORT_CRYPTO=18912
TOKEN_INTERNAL="token-e2e-internal"

pass=0
fail=0
check() {
  if [ "$2" = "$3" ]; then
    echo "  OK   $1"; pass=$((pass + 1))
  else
    echo "  FAIL $1"; echo "       expected: $2"; echo "       actual  : $3"; fail=$((fail + 1))
  fi
}

cleanup() {
  kill ${TICKETING_PID:-} ${CRYPTO_PID:-} 2>/dev/null || true
  # ⭐ Bersihkan data test (card + transaksi) di ticketing_test
  (cd "$BACKEND" && DB_DATABASE=ticketing_test php artisan tinker --execute='
    \App\Models\Card::withTrashed()->where("card_uid","E2E-CARD-UID")->get()->each(fn($c) => $c->forceDelete());
    echo "cleanup done\n";' >/dev/null 2>&1) || true
  rm -rf "$WORK"
}
trap cleanup EXIT

echo "== 0. Siapkan DB test + kartu E2E =="
(cd "$BACKEND" && DB_DATABASE=ticketing_test php artisan migrate --force >/dev/null 2>&1)
# ⭐ Seed master data pada DB test (merchant/terminal) — TIDAK database produksi.
(cd "$BACKEND" && DB_DATABASE=ticketing_test php artisan db:seed --class=ReferenceDataSeeder --force >/dev/null 2>&1)
(cd "$BACKEND" && DB_DATABASE=ticketing_test php artisan tinker --execute='
  $m = \App\Models\Merchant::where("code","ECOPARK")->firstOrFail();
  $t = \App\Models\Terminal::where("terminal_code","GATE01")->firstOrFail();
  \App\Models\Card::withTrashed()->where("card_uid","E2E-CARD-UID")->get()->each(fn($c) => $c->forceDelete());
  \App\Models\Card::create([
    "merchant_id" => $m->id, "card_uid" => "E2E-CARD-UID",
    "card_number" => "6281000000007777", "card_type" => 1, "bank_type" => 1,
    "status" => "active", "is_block" => false, "balance_cached" => 0,
  ]);
  echo "card siap\n";' 2>&1 | tail -1)

KEYS="$WORK/keys.json"
php "$CRYPTO_DIR/tools/provision_keys.php" --site=E2E \
  --mkey=303132333435363738394142303132333435363738394142303132333435363738394142303132333435363738394142 \
  --out="$KEYS" >/dev/null
echo "  kunci E2E diprovision (mode $(stat -c%a "$KEYS"))"

echo "== 1. Jalankan server ticketing (port $PORT_TICKETING) =="
(cd "$BACKEND" && DB_DATABASE=ticketing_test INTERNAL_SERVICE_TOKEN="$TOKEN_INTERNAL" \
  php artisan serve --host=127.0.0.1 --port=$PORT_TICKETING >"$WORK/ticketing.log" 2>&1) &
TICKETING_PID=$!
sleep 4

echo "== 2. Jalankan crypto-service (port $PORT_CRYPTO) =="
CRYPTO_KEY_FILE="$KEYS" \
CRYPTO_UPSTREAM_BASE_URL="http://127.0.0.1:$PORT_TICKETING" \
CRYPTO_UPSTREAM_TOKEN="$TOKEN_INTERNAL" \
php -S "127.0.0.1:$PORT_CRYPTO" "$CRYPTO_DIR/public/index.php" >"$WORK/crypto.log" 2>&1 &
CRYPTO_PID=$!
sleep 1.5

echo "== 3. topup-balance lewat loop penuh =="
PAYLOAD='{"card_number":"6281000000007777","amount":"75000","mid":"ECOPARK","reff_no":"E2E-1"}'
CIPHER=$(php "$CRYPTO_DIR/tools/encrypt_payload.php" "$KEYS" "$PAYLOAD")
BODY=$(printf '{"_":"%s"}' "$CIPHER")

code=$(curl -s -o "$WORK/resp.txt" -w '%{http_code}' \
  -H 'Content-Type: application/json' -X POST --data "$BODY" \
  "http://127.0.0.1:$PORT_CRYPTO/library/v1/topup-balance")
check "POST /library/v1/topup-balance -> 200" "200" "$code"

DEC=$(php "$CRYPTO_DIR/tools/decrypt_payload.php" "$KEYS" "$(cat "$WORK/resp.txt")")
echo "  respons (plaintext): ${DEC:0:160}"

BAL=$(echo "$DEC" | php -r '$d=json_decode(stream_get_contents(STDIN),true); echo $d["ticket"]["balance"] ?? "?";')
check "balance di respons = 75000" "75000" "$BAL"

CODE=$(echo "$DEC" | php -r '$d=json_decode(stream_get_contents(STDIN),true); echo $d["code"] ?? "?";')
check "code = 0 (NO_ERROR)" "0" "$CODE"

echo "== 4. ⭐ SALDO DI DATABASE benar berubah =="
DBBAL=$(cd "$BACKEND" && DB_DATABASE=ticketing_test php artisan tinker --execute='
  echo \App\Models\Card::where("card_uid","E2E-CARD-UID")->first()?->currentBalance() ?? "?";' 2>&1 | tail -1 | tr -dc "0-9")
check "saldo di DB = 75000" "75000" "$DBBAL"

echo "== 5. card-info lewat loop penuh =="
CIPHER2=$(php "$CRYPTO_DIR/tools/encrypt_payload.php" "$KEYS" '{"card_uid":"E2E-CARD-UID"}')
BODY2=$(printf '{"_":"%s"}' "$CIPHER2")
curl -s -o "$WORK/resp2.txt" -H 'Content-Type: application/json' -X POST --data "$BODY2" \
  "http://127.0.0.1:$PORT_CRYPTO/library/v1/card-info"
DEC2=$(php "$CRYPTO_DIR/tools/decrypt_payload.php" "$KEYS" "$(cat "$WORK/resp2.txt")")
CARDUID=$(echo "$DEC2" | php -r '$d=json_decode(stream_get_contents(STDIN),true); echo $d["ticket"]["cardUid"] ?? "?";')
check "cardUid kembali benar" "E2E-CARD-UID" "$CARDUID"

echo "== 6. Token internal salah harus ditolak =="
BAD=$(cd "$BACKEND" && DB_DATABASE=ticketing_test php artisan tinker --execute='
  echo 1;' >/dev/null 2>&1; echo)
code=$(curl -s -o /dev/null -w '%{http_code}' -H 'X-Internal-Token: salah' \
  -H 'Content-Type: application/json' -X POST --data '{"card_uid":"E2E-CARD-UID"}' \
  "http://127.0.0.1:$PORT_TICKETING/internal/library/v1/card-info")
check "server ticketing tolak token salah -> 401" "401" "$code"

echo
echo "== RINGKASAN: $pass lulus, $fail gagal =="
[ "$fail" -eq 0 ]
