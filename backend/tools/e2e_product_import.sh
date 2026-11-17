#!/usr/bin/env bash
# =============================================================================
# E2E HTTP — Import Master Produk (F4.1)
# =============================================================================
# Menjalankan verifikasi NYATA via HTTP:
#   1. seed DB test (admin + merchant + permission)
#   2. login admin (session cookie)
#   3. GET  /admin/products/import-template  -> header CSV
#   4. POST /admin/products/import (multipart CSV, dry_run=1) -> tidak menulis
#   5. POST /admin/products/import (multipart CSV)             -> menulis
#   6. cek hasil di DB (product + prices + sector)
#   7. cek baris buruk TIDAK merusak baris lain (poison test)
#   8. cleanup data test
#
# 使用: bash tools/e2e_product_import.sh
# =============================================================================
set -uo pipefail

# ⭐⭐ ISOLASI DB — WAJIB lewat `.env.testing` LENGKAP, BUKAN `export`.
#   ⭐ Alasan: Laravel pakai `Dotenv::create` (= MUTABLE) → nilai `.env`
#     SELALU menimpa env var shell. `export DB_DATABASE=...` diabaikan.
#   ⭐ `.env.testing` = salinan lengkap .env (APP_KEY dll ikut), hanya
#     DB_DATABASE -> ticketing_test. Dijenerate tools/make_env_testing.sh.
bash tools/make_env_testing.sh >/dev/null 2>&1 || { echo "  ❌ gagal membuat .env.testing"; exit 1; }

# ⭐ Port acak (21000-29999) supaya tidak bentrok dengan server lain yang
#   mungkin masih hidup dari run sebelumnya.
if [[ -z "${PORT:-}" ]]; then
  PORT="$(shuf -i 21000-29999 -n 1)"
fi
BASE="http://127.0.0.1:${PORT}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

PASS=0; FAIL=0
ok()   { echo "  ✅ $1"; PASS=$((PASS+1)); }
bad()  { echo "  ❌ $1"; FAIL=$((FAIL+1)); }
step() { echo ""; echo "── $1"; }

# ⭐ Query DB langsung via psql (lebih cepat & akurat daripada tinker).
psql_q() { # $1 = nama db, $2 = SQL
  PGPASSWORD="$(grep -E '^DB_PASSWORD=' .env | head -1 | cut -d= -f2- | tr -d '"'"'"'[:space:]')" \
  psql -h 127.0.0.1 -p 5433 \
    -U "$(grep -E '^DB_USERNAME=' .env | head -1 | cut -d= -f2- | tr -d '"'"'"'[:space:]')" \
    -d "$1" -tAc "$2" 2>/dev/null | tr -d '[:space:]'
}

TMP="$(mktemp -d)"
COOKIE="$TMP/cookies.txt"
CSV_OK="$TMP/ok.csv"
CSV_POISON="$TMP/poison.csv"

cleanup() {
  if [[ -n "${SERVER_PID:-}" ]]; then kill "$SERVER_PID" 2>/dev/null || true; fi
  rm -rf "$TMP"
}
trap cleanup EXIT

# ── 1. seed DB test ────────────────────────────────────────────────────────
step "Seed database test"
# ⭐⭐ GUARD — perintah destruktif WAJIB aimed ke DB test.
#   Kalau .env.testing hilang / env tidak terbaca, JANGAN lanjut.
DBNAME="$(php artisan tinker --env=testing --execute='echo DB::connection()->getDatabaseName();' 2>/dev/null | tr -d '[:space:]' | tail -1)"
if [[ "$DBNAME" != "ticketing_test" ]]; then
  echo "  ❌ GUARD: DB aktif = '${DBNAME:-<tidak terbaca>}' (harus ticketing_test) — perintah dibatalkan"
  exit 1
fi
ok "guard OK — DB aktif = $DBNAME"

php artisan migrate:fresh --env=testing --force >/dev/null 2>&1
php artisan db:seed --env=testing --class=ReferenceDataSeeder --force >/dev/null 2>&1
# Password admin: dari .env (env var) atau file privat hasil seed.
# ⭐ Tidak pernah di-hardcode di script ini.
ADMIN_PW="$(grep -E '^SEED_ADMIN_PASSWORD=' .env 2>/dev/null | head -1 | cut -d= -f2- | tr -d '"'\''[:space:]')"
if [[ -z "$ADMIN_PW" ]]; then
  ADMIN_PW="$(cat storage/app/private/seed-admin-password.txt 2>/dev/null)"
fi
if [[ -z "$ADMIN_PW" ]]; then echo "  ❌ password admin seed tidak ditemukan (.env / file privat)"; exit 1; fi
ok "seed + admin user siap"

# ── 2. server ──────────────────────────────────────────────────────────────
step "Jalankan server (port $PORT)"
# ⭐ Router resmi Laravel (Laravel 11+ tidak lagi menaruh server.php di root).
ROUTER_ABS="$ROOT/vendor/laravel/framework/src/Illuminate/Foundation/resources/server.php"
if [[ ! -f "$ROUTER_ABS" ]]; then echo "  ❌ router Laravel tidak ditemukan: $ROUTER_ABS"; exit 1; fi

# ⭐ `artisan serve` TIDAK dipakai: ia me-respawn `php -S` dengan $_ENV hasil
#   load .env (APP_ENV lokal => DB development!). `php -S` polos tidak load
#   .env sama sekali, jadi APP_ENV dari shell (testing) yang dipakai.
# ⭐ Router Laravel memakai `getcwd()` sebagai public path ⇒ WAJIB cwd=public/.
#   (Kalau cwd=backend, router cari ./index.php yang tidak ada → fatal 500.)
( cd "$ROOT/public" && APP_ENV=testing exec php -S "127.0.0.1:$PORT" -t . "$ROUTER_ABS" ) >"$TMP/serve.log" 2>&1 &
SERVER_PID=$!
sleep 1

# ⭐⭐ GUARD PORT — wajib. Kalau port sudah dipakai proses LAIN, `php -S`
#   gagal bind (diam-diam) dan curl akan menyambung ke server lama —
#   yang mungkin memakai DB development. Cek PID kita yang benar-benar
#   memegang port; kalau bukan, BUNUH dan GAGAL (jangan lanjut diam-diam).
LISTEN_PID="$(ss -lptnH "sport = :$PORT" 2>/dev/null | grep -oP 'pid=\K[0-9]+' | head -1)"
if [[ "$LISTEN_PID" != "$SERVER_PID" ]]; then
  echo "  ❌ port $PORT bukan milik PID $SERVER_PID (listener=$LISTEN_PID)"
  echo "     — proses lain memegang port; E2E akan menyambung ke server yang salah."
  [[ -n "$LISTEN_PID" ]] && kill "$LISTEN_PID" 2>/dev/null
  exit 1
fi
ok "port $PORT dipegang PID $SERVER_PID (server sendiri)"
for _ in $(seq 1 40); do
  if curl -s -o /dev/null "$BASE/login"; then break; fi
  sleep 0.5
done
if ! curl -s -o /dev/null "$BASE/login"; then
  echo "  ❌ server tidak start"; tail -20 "$TMP/serve.log"; exit 1
fi
ok "server hidup"

# ── 3. login ───────────────────────────────────────────────────────────────
step "Login admin"
# ⭐ CSRF: ambil token dari form login (Laravel accepts X-CSRF-TOKEN header).
TOKEN="$(curl -s -c "$COOKIE" "$BASE/login" | grep -o 'name="_token" value="[^"]*"' | head -1 | sed 's/.*value="//; s/"//')"
LOGIN_CODE="$(curl -s -o /dev/null -w '%{http_code}' -b "$COOKIE" -c "$COOKIE" \
  -X POST "$BASE/login" \
  -H "X-CSRF-TOKEN: $TOKEN" \
  --data-urlencode "username=admin" --data-urlencode "password=$ADMIN_PW" \
  --data-urlencode "_token=$TOKEN")"
if [[ "$LOGIN_CODE" == "302" || "$LOGIN_CODE" == "200" ]]; then
  ok "login HTTP $LOGIN_CODE"
else
  bad "login HTTP $LOGIN_CODE"; exit 1
fi

# ⭐ Token CSRF berikutnya: header X-XSRF-TOKEN dari cookie jar.
#   ⭐ PENTING: nilai cookie di header Set-Cookie ter-URL-encode, tapi
#     browser mengirimnya ter-DECODE. curl tidak otomatis decode,
#     jadi HARUS rawurldecode sebelum dikirim — kalau tidak,
#     Laravel gagal decrypt token → 419 "Page Expired".
xsrf() {
  php -r 'echo rawurldecode($argv[1]);' "$(awk '$6=="XSRF-TOKEN" {print $7}' "$COOKIE" | tail -1)"
}
CSRFX="$(xsrf)"
if [[ -z "$CSRFX" ]]; then echo "  ❌ cookie XSRF-TOKEN tidak ditemukan"; exit 1; fi

# ── 4. template ────────────────────────────────────────────────────────────
step "GET import-template"
TPL="$(curl -s -b "$COOKIE" "$BASE/admin/products/import-template")"
TPL_CONTENT="$(php -r '$j=json_decode(stream_get_contents(STDIN),true); echo $j["data"]["content"] ?? "";' <<< "$TPL")"
if echo "$TPL_CONTENT" | head -1 | grep -q "code,name,category"; then
  ok "template CSV berisi header kanonik"
else
  bad "template CSV header tak terduga: $(echo "$TPL_CONTENT" | head -1)"
fi

# ── 5. CSV fixture ─────────────────────────────────────────────────────────
cat > "$CSV_OK" <<'CSV'
code,name,category,product_type,price,price_weekday,price_weekend,price_high_season,price_special,rental_deposit,duration_minutes,kode_gate,quota_number,sector_name,active
E2E-WAHANA-A,Wahana E2E A,Wahana,wahana,25000,30000,35000,40000,,0,10,91,50,Sektor 91,1
E2E-WAHANA-B,Wahana E2E B,Wahana,wahana,20000,22000,,, ,0,10,92,50,Sektor 92,1
CSV

# ── 6. dry-run ─────────────────────────────────────────────────────────────
step "POST import (dry_run=1) — tidak boleh menulis"
BEFORE="$(psql_q ticketing_test "select count(*) from products;")"
CSRFX="$(xsrf)"
DRY="$(curl -s -b "$COOKIE" -X POST "$BASE/admin/products/import?dry_run=1" \
  -H "X-XSRF-TOKEN: $CSRFX" -F "file=@$CSV_OK")"
AFTER="$(psql_q ticketing_test "select count(*) from products;")"
if [[ "$BEFORE" == "$AFTER" ]]; then ok "dry-run tidak menulis ($BEFORE -> $AFTER)"; else bad "dry-run menulis! $BEFORE -> $AFTER"; fi
if echo "$DRY" | grep -q '"created":2'; then ok "dry-run melaporkan created=2"; else bad "dry-run created tak terduga: $(echo "$DRY" | head -c 300)"; fi

# ── 7. import nyata ────────────────────────────────────────────────────────
step "POST import (nyata)"
CSRFX="$(xsrf)"
RESP="$(curl -s -b "$COOKIE" -X POST "$BASE/admin/products/import" \
  -H "X-XSRF-TOKEN: $CSRFX" -F "file=@$CSV_OK")"
if echo "$RESP" | grep -q '"created":2'; then ok "import nyata created=2"; else bad "import nyata: $(echo "$RESP" | head -c 300)"; fi

COUNT="$(psql_q ticketing_test "select count(*) from products where code like 'E2E-%';")"
if [[ "$COUNT" == "2" ]]; then ok "DB punya 2 produk E2E"; else bad "DB produk E2E = $COUNT (harus 2)"; fi

PRICE="$(psql_q ticketing_test "select pp.price from product_prices pp join products p on p.id=pp.product_id where p.code='E2E-WAHANA-A' and pp.price_type='weekend';")"
if [[ "$PRICE" == "35000" ]]; then ok "harga weekend/weekday tersimpan benar (35000)"; else bad "harga weekend = $PRICE (harus 35000)"; fi

SECTOR="$(psql_q ticketing_test "select quota_number from product_sectors where kode_gate=91;")"
if [[ "$SECTOR" == "50" ]]; then ok "product_sectors tersimpan (quota 50)"; else bad "quota_number = $SECTOR (harus 50)"; fi

# ── 8. poison test: 1 baris buruk tidak merusak baris lain ────────────────
step "Poison test — 1 baris CHECK-bad tidak menggagalkan baris lain"
cat > "$CSV_POISON" <<'CSV'
code,name,category,product_type,price,price_weekday,price_weekend,price_high_season,price_special,rental_deposit,duration_minutes,kode_gate,quota_number,sector_name,active
E2E-BAD-1,Baris Buruk,Wahana,wahana,10000,12000,,,,,0,10,93,50,Sektor 93,1
E2E-GOOD-2,Baris Bagus,Wahana,wahana,15000,15000,,,,,0,10,94,50,Sektor 94,1
CSV
CSRFX="$(xsrf)"
POI="$(curl -s -b "$COOKIE" -X POST "$BASE/admin/products/import" \
  -H "X-XSRF-TOKEN: $CSRFX" -F "file=@$CSV_POISON")"
if echo "$POI" | grep -q '"created":2'; then ok "baris buruk TIDAK merusak baris lain (created=2)"; else bad "poison test: $(echo "$POI" | head -c 300)"; fi

# ── 8b. GUARD KERAS — baris E2E TIDAK BOLEH ada di DB development ─────────
step "Guard — pastikan DB development bersih"
# ⭐ Hard rule: "NO DUMMY DATA DI DATA ASLI". Kalau import mendarat di DB
#   development, ini harus GAGAL keras, bukan lolos diam-diam.
DEV_ROWS="$(psql_q "ticketing" "select count(*) from products where code like 'E2E-%';")"
if [[ "$DEV_ROWS" == "0" ]]; then
  ok "DB development bersih (0 baris E2E)"
else
  bad "ADA $DEV_ROWS baris E2E di DB DEVELOPMENT — bersihkan paksa!"
  psql_q "ticketing" "delete from product_sectors where kode_gate in (91,92,93,94);
    delete from product_prices where product_id in (select id from products where code like 'E2E-%');
    delete from products where code like 'E2E-%';" >/dev/null
  DEV_ROWS2="$(psql_q "ticketing" "select count(*) from products where code like 'E2E-%';")"
  [[ "$DEV_ROWS2" == "0" ]] && ok "DB development sudah dibersihkan" || bad "GAGAL bersihkan DB development"
fi

# ── 9. cleanup ─────────────────────────────────────────────────────────────
step "Cleanup data test"
for db in ticketing_test ticketing; do
  psql_q "$db" "delete from product_sectors where kode_gate in (91,92,93,94);
    delete from product_prices where product_id in (select id from products where code like 'E2E-%');
    delete from products where code like 'E2E-%';" >/dev/null
done
SISA_TEST="$(psql_q ticketing_test "select count(*) from products where code like 'E2E-%';")"
SISA_DEV="$(psql_q ticketing "select count(*) from products where code like 'E2E-%';")"
if [[ "$SISA_TEST" == "0" && "$SISA_DEV" == "0" ]]; then ok "0 sisa produk E2E (test & development)"; else bad "sisa data E2E (test=$SISA_TEST dev=$SISA_DEV)"; fi

echo ""
echo "════════════════════════════════════"
echo "  LULUS: $PASS   GAGAL: $FAIL"
echo "════════════════════════════════════"
[[ "$FAIL" == "0" ]] || exit 1
