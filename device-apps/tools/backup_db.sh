#!/usr/bin/env bash
# ⭐ Backup DB (PostgreSQL) sebelum deploy — hard rule: backup sebelum perubahan produksi.
set -euo pipefail

BACKEND="/home/hype_amd/workspace/ticketing-wahana/backend"
BK="/home/hype_amd/workspace/ticketing-wahana/vendor/mdd/backups"
mkdir -p "$BK"

PW="$(sed -n 's/^DB_PASSWORD=//p' "$BACKEND/.env" | head -1 | tr -d '\r')"

OUT="$BK/pre-deploy-2026-12-14-full.sql"

PGPASSWORD="$PW" pg_dump -h 127.0.0.1 -p 5433 -U ticketing -d ticketing > "$OUT"

echo "  exit=$?"
ls -la "$OUT"
echo "  jumlah tabel: $(grep -c 'COPY public' "$OUT")"
echo "  --- sanity: baris cards ---"
grep -A 4 'COPY public.cards' "$OUT" | head -5
