#!/usr/bin/env bash
# ⭐⭐ Uji E2E HTTP crypto-service (server sungguhan + curl).
#
# Yang dibuktikan:
#   1. `POST /library/v1/*` dengan body `{"data":"<base64>"}` diterima
#   2. Payload didekripsi -> diteruskan ke upstream sebagai JSON plaintext
#   3. Respons upstream dikembalikan TERENKRIPSI (ciphertext Base64 mentah)
#   4. ciphertext respons bisa didekripsi kembali -> sama dengan respons upstream
#   5. `/health` hidup
#   6. Payload rusak / endpoint tak dikenal ditolak dengan kode yang benar
#
# Jalankan: ./tools/e2e_http_test.sh
set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK="$(mktemp -d)"
trap 'kill ${UP_PID:-} ${CRYPTO_PID:-} 2>/dev/null || true; rm -rf "$WORK"' EXIT

KEYS="$WORK/keys.json"
PORT_UP=18901
PORT_CRYPTO=18902
BASE="http://127.0.0.1:$PORT_CRYPTO"

pass=0
fail=0
check() { # check <label> <expected> <actual>
  if [ "$2" = "$3" ]; then
    echo "  OK   $1"
    pass=$((pass + 1))
  else
    echo "  FAIL $1"
    echo "       expected: $2"
    echo "       actual  : $3"
    fail=$((fail + 1))
  fi
}

echo "== 1. Provision material kunci (mode 600) =="
php "$DIR/tools/provision_keys.php" \
  --site=ECOPARK \
  --mkey=303132333435363738394142303132333435363738394142303132333435363738394142303132333435363738394142 \
  --out="$KEYS" >/dev/null
PERMS=$(stat -c%a "$KEYS")
check "berkas kunci mode 600" "600" "$PERMS"

echo "== 2. Jalankan mock upstream (server ticketing internal) =="
cat > "$WORK/upstream.php" <<'PHP'
<?php
header('Content-Type: application/json');
$in = json_decode(file_get_contents('php://input') ?: '{}', true);
echo json_encode([
    'ok' => true,
    'echo_card' => $in['card_number'] ?? null,
    'echo_amount' => $in['amount'] ?? null,
    'path' => $_SERVER['REQUEST_URI'] ?? '',
]);
PHP
php -S "127.0.0.1:$PORT_UP" "$WORK/upstream.php" >"$WORK/upstream.log" 2>&1 &
UP_PID=$!
sleep 1

echo "== 3. Jalankan crypto-service =="
CRYPTO_KEY_FILE="$KEYS" \
CRYPTO_UPSTREAM_BASE_URL="http://127.0.0.1:$PORT_UP" \
CRYPTO_UPSTREAM_TOKEN="token-test" \
php -S "127.0.0.1:$PORT_CRYPTO" "$DIR/public/index.php" >"$WORK/crypto.log" 2>&1 &
CRYPTO_PID=$!
sleep 1.5

echo "== 4. Health check =="
code=$(curl -s -o "$WORK/health.txt" -w '%{http_code}' "$BASE/health")
check "GET /health -> 200" "200" "$code"
check "body health" "OK" "$(cat "$WORK/health.txt")"

echo "== 5. Request terenkripsi -> upstream -> respons terenkripsi =="
# Payload dibuat persis seperti APK: encryptRequest() lalu Base64
PAYLOAD='{"card_number":"6281000000000001","amount":"50000"}'
CIPHER=$(php "$DIR/tools/encrypt_payload.php" "$KEYS" "$PAYLOAD")
# ⭐ Wire ASLI APK existing = field "_" (@SerializedName("_") pada SecureApiRequest)
BODY=$(printf '{"_":"%s"}' "$CIPHER")

code=$(curl -s -o "$WORK/resp.txt" -w '%{http_code}' \
  -H 'Content-Type: application/json' -X POST --data "$BODY" \
  "$BASE/library/v1/card-info")

check "POST /library/v1/card-info -> 200" "200" "$code"

# Respons harus ciphertext (bukan JSON plaintext)
if grep -q '"echo_card"' "$WORK/resp.txt"; then
  echo "  FAIL respons TIDAK terenkripsi (plaintext bocor)"
  fail=$((fail + 1))
else
  echo "  OK   respons terenkripsi (tidak ada plaintext)"
  pass=$((pass + 1))
fi

# Ciphertext harus bisa didekripsi -> isi sama dengan respons upstream
DEC=$(php "$DIR/tools/decrypt_payload.php" "$KEYS" "$(cat "$WORK/resp.txt")")
check "respons didekripsi: card_number diteruskan" "6281000000000001" \
  "$(echo "$DEC" | php -r 'echo json_decode(stream_get_contents(STDIN),true)["echo_card"] ?? "?";')"
check "respons didekripsi: amount diteruskan" "50000" \
  "$(echo "$DEC" | php -r 'echo json_decode(stream_get_contents(STDIN),true)["echo_amount"] ?? "?";')"
check "upstream menerima path internal" "/internal/library/v1/card-info" \
  "$(echo "$DEC" | php -r 'echo json_decode(stream_get_contents(STDIN),true)["path"] ?? "?";')"

echo "== 6. Kasus negatif =="
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST --data '{"bukan":"data"}' "$BASE/library/v1/card-info")
check "body tanpa field _ -> 400" "400" "$code"

# alias "data" harus tetap diterima
ALIAS=$(php "$DIR/tools/encrypt_payload.php" "$KEYS" '{"card_number":"6281000000000001"}')
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST \
  -H 'Content-Type: application/json' -X POST --data "$(printf '{"data":"%s"}' "$ALIAS")" \
  "$BASE/library/v1/card-info")
check "alias field data -> 200" "200" "$code"

code=$(curl -s -o /dev/null -w '%{http_code}' -X POST --data '{}' "$BASE/library/v1/entah")
check "endpoint tak dikenal -> 404" "404" "$code"

code=$(curl -s -o /dev/null -w '%{http_code}' -X POST --data '{"data":"!!!"}' "$BASE/library/v1/card-info")
check "payload rusak -> 400" "400" "$code"

code=$(curl -s -o /dev/null -w '%{http_code}' -X GET "$BASE/library/v1/card-info")
check "GET ditolak -> 405" "405" "$code"

echo
echo "== RINGKASAN: $pass lulus, $fail gagal =="
[ "$fail" -eq 0 ]
