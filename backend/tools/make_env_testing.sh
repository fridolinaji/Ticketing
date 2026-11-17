#!/usr/bin/env bash
# =============================================================================
# Generator .env.testing — LENGKAP, tiru .env, hanya DB_NAME yang diganti
# =============================================================================
# ⭐ MENGAPA PERLU:
#   Laravel memuat SATU file env (bukan merge). Kalau `.env.testing` dibuat
#   manual dengan sedikit key, semua key lain HILANG (APP_KEY, dll) →
#   app 500 "No application encryption key".
#   ⭐ Ditambah: Laravel pakai `Dotenv::create` (= MUTABLE) → nilai dari
#   `.env` SELALU menimpa env var shell. Jadi override via `export` TIDAK
#   bisa dipakai untuk artisan CLI.
#   ⭐ SOLUSI: `.env.testing` = salinan LENGKAP `.env`, hanya
#     `DB_DATABASE` → `ticketing_test`, `APP_ENV` → `testing`.
#
# Usage: bash tools/make_env_testing.sh
# Output: backend/.env.testing  (sudah masuk .gitignore)
# =============================================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

if [[ ! -f .env ]]; then echo "❌ .env tidak ada"; exit 1; fi

python3 - <<'PY'
import pathlib, re, sys

root = pathlib.Path('.').resolve()
env = (root / '.env').read_text(encoding='utf-8')
lines = env.split('\n')
out = []
seen_db = False
for line in lines:
    m = re.match(r'^DB_DATABASE=(.*)$', line)
    if m:
        out.append('DB_DATABASE=ticketing_test')
        seen_db = True
        continue
    m = re.match(r'^APP_ENV=(.*)$', line)
    if m:
        out.append('APP_ENV=testing')
        continue
    m = re.match(r'^DB_CONNECTION=(.*)$', line)
    if m:
        out.append('DB_CONNECTION=pgsql')
        continue
    out.append(line)

header = """# =============================================================
# .env.testing — DIJENERATE tools/make_env_testing.sh
# =============================================================
# ⭐ Salinan LENGKAP .env dengan 2 perubahan:
#     APP_ENV    -> testing
#     DB_DATABASE-> ticketing_test
# ⭐ JANGAN diedit manual — regenerate ulang lewat script.
# ⭐ Sudah masuk .gitignore (tidak ikut ter-commit).
# =============================================================

"""
if not seen_db:
    print("❌ DB_DATABASE tidak ditemukan di .env", file=sys.stderr)
    sys.exit(1)

(root / '.env.testing').write_text(header + '\n'.join(out), encoding='utf-8')
print("✅ .env.testing dibuat (lengkap, DB=ticketing_test)")
PY

# Pastikan .env.testing tidak ikut ter-commit.
if ! grep -q '^\.env\.testing$' .gitignore; then
  printf '\n# Testing env (dijenerate, jangan di-commit)\n.env.testing\n' >> .gitignore
  echo "✅ .env.testing ditambahkan ke .gitignore"
fi

# ⭐ File env lokal memuat secret (DB_PASSWORD, APP_KEY, dll) → mode 600.
chmod 600 .env.testing
echo "✅ .env.testing mode 600"
